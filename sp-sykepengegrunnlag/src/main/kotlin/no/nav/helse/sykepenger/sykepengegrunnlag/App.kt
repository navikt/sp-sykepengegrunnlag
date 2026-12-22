package no.nav.helse.sykepenger.sykepengegrunnlag

import com.github.navikt.tbd_libs.access_token.TexasClient
import com.github.navikt.tbd_libs.azure.createAzureTokenClientFromEnvironment
import com.github.navikt.tbd_libs.kafka.AivenConfig
import com.github.navikt.tbd_libs.kafka.Config
import com.github.navikt.tbd_libs.kafka.ConsumerProducerFactory
import com.github.navikt.tbd_libs.personpseudoid.PersonPseudoIdProvider
import com.github.navikt.tbd_libs.personpseudoid.ValkeyPersonPseudoIdProvider
import com.github.navikt.tbd_libs.populasjonstilgang.api.PopulasjonstilgangskontrollProvider
import com.github.navikt.tbd_libs.populasjonstilgang.client.PopulasjonstilgangConfig
import com.github.navikt.tbd_libs.populasjonstilgang.client.tilgangsmaskinenClient
import com.github.navikt.tbd_libs.rapids_and_rivers_api.RapidsConnection
import com.github.navikt.tbd_libs.spedisjon.SpedisjonClient
import io.ktor.server.application.ApplicationStopped
import no.nav.helse.rapids_rivers.RapidApplication
import no.nav.helse.sykepenger.sykepengegrunnlag.api.configureRestApi
import no.nav.helse.sykepenger.sykepengegrunnlag.application.Spleis
import no.nav.helse.sykepenger.sykepengegrunnlag.application.SykepengegrunnlagBackfill
import no.nav.helse.sykepenger.sykepengegrunnlag.application.Sykepengegrunnlagsendring
import no.nav.helse.sykepenger.sykepengegrunnlag.application.Sykepengegrunnlagsfastsettelse
import no.nav.helse.sykepenger.sykepengegrunnlag.application.Sykepengegrunnlagsoppslag
import no.nav.helse.sykepenger.sykepengegrunnlag.client.inntektskomponenten.InntektskomponentenClient
import no.nav.helse.sykepenger.sykepengegrunnlag.client.rettighetskategori.RettighetskategoriClient
import no.nav.helse.sykepenger.sykepengegrunnlag.client.spedisjon.SpedisjonInntektsmeldinger
import no.nav.helse.sykepenger.sykepengegrunnlag.client.spedisjon.SpedisjonSøknader
import no.nav.helse.sykepenger.sykepengegrunnlag.client.spleis.SpleisClient
import no.nav.helse.sykepenger.sykepengegrunnlag.db.PgSykepengegrunnlagshistorikk
import no.nav.helse.sykepenger.sykepengegrunnlag.db.PgTransaksjonProvider
import no.nav.helse.sykepenger.sykepengegrunnlag.kafka.GrunnbeløpsreguleringRiver
import no.nav.helse.sykepenger.sykepengegrunnlag.kafka.KorrigertInntektsmeldingRiver
import no.nav.helse.sykepenger.sykepengegrunnlag.kafka.OverstyrArbeidsforholdRiver
import no.nav.helse.sykepenger.sykepengegrunnlag.kafka.OverstyrInntektOgRefusjonRiver
import no.nav.helse.sykepenger.sykepengegrunnlag.kafka.PersonAvstemmingRiver
import no.nav.helse.sykepenger.sykepengegrunnlag.kafka.SammenligningRiver
import no.nav.helse.sykepenger.sykepengegrunnlag.kafka.SkjønnsmessigFastsettelseRiver
import no.nav.helse.sykepenger.sykepengegrunnlag.kafka.SykepengegrunnlagResultatRiver
import no.nav.helse.sykepenger.sykepengegrunnlag.kafka.SykepengegrunnlagRiver
import no.nav.sykepenger.libs.ktor.auth.AzureAdConfig
import no.nav.sykepenger.libs.ktor.auth.TilgangsgrupperTilTilganger
import no.nav.sykepenger.libs.ktor.auth.configureJwtAuthentication
import no.nav.sykepenger.libs.leaderelection.NaisLeaderElection
import no.nav.sykepenger.libs.logging.loggInfo
import no.nav.sykepenger.libs.logging.navngittLogger
import no.nav.sykepenger.libs.outbox.OutboxPubliseringsjobb
import no.nav.sykepenger.libs.postgres.DatabaseConfig
import no.nav.sykepenger.libs.postgres.dataSource
import no.nav.sykepenger.libs.postgres.migrerSynkront
import tools.jackson.module.kotlin.jacksonObjectMapper
import javax.sql.DataSource

private val logger = navngittLogger("no.nav.helse.sykepenger.sykepengegrunnlag.App")

fun main() {
    val env = System.getenv()
    val tokenProvider = createAzureTokenClientFromEnvironment(env)
    launchApplication(
        env = env,
        kafkaConfig = AivenConfig.default,
        spedisjonClient =
            SpedisjonClient(
                objectMapper = jacksonObjectMapper(),
                tokenProvider = tokenProvider,
                baseUrl = env.getValue("SPEDISJON_BASE_URL"),
                scope = env.getValue("SPEDISJON_SCOPE"),
            ),
        rettighetskategoriClient = RettighetskategoriClient.fraMiljø(env, tokenProvider),
        inntektskomponentenClient = InntektskomponentenClient.fraMiljø(env, tokenProvider),
        personProvider = ValkeyPersonPseudoIdProvider.fraEnv("personpseudoid", env),
        tilgangskontroll = PopulasjonstilgangConfig.fraEnv(env).tilgangsmaskinenClient(TexasClient.fromEnv()),
        spleis = SpleisClient.fraMiljø(env, tokenProvider),
    )
}

internal fun launchApplication(
    env: Map<String, String>,
    kafkaConfig: Config,
    spedisjonClient: SpedisjonClient,
    rettighetskategoriClient: RettighetskategoriClient,
    inntektskomponentenClient: InntektskomponentenClient,
    personProvider: PersonPseudoIdProvider,
    tilgangskontroll: PopulasjonstilgangskontrollProvider,
    spleis: Spleis,
) {
    val databaseConfig = DatabaseConfig.fraEnv(env)
    logger.info("Migrerer database")
    migrerSynkront(databaseConfig)
    logger.info("Migrering ferdig")
    val dataSource = databaseConfig.dataSource()

    RapidApplication
        .create(
            env = env,
            consumerProducerFactory = ConsumerProducerFactory(kafkaConfig),
            builder = {
                env["HTTP_PORT"]?.toInt()?.let(::withHttpPort)
                withKtorModule {
                    configureJwtAuthentication(AzureAdConfig.fraEnv(env), lesetilgangFraEnv(env))
                    configureRestApi(PgSykepengegrunnlagshistorikk(dataSource), personProvider, tilgangskontroll)
                    monitor.subscribe(ApplicationStopped) {
                        loggInfo("Lukker datasource")
                        dataSource.close()
                    }
                }
            },
        ).apply {
            registrerRivers(
                dataSource,
                spedisjonClient,
                rettighetskategoriClient,
                inntektskomponentenClient,
                spleis,
                backfillVedPersonAvstemming = env["BACKFILL_VED_PERSON_AVSTEMMING"]?.toBooleanStrict() ?: true,
            )
            val leaderElection = NaisLeaderElection(electorSseUrl = env.getValue("ELECTOR_SSE_URL"), hostname = env.getValue("HOSTNAME"))
            register(NaisLeaderElectionStatusListener(leaderElection))
            register(OutboxPubliseringsjobb(dataSource, this, leaderElection))
        }.start()
}

private class NaisLeaderElectionStatusListener(
    private val leaderElection: NaisLeaderElection,
) : RapidsConnection.StatusListener {
    override fun onStartup(rapidsConnection: RapidsConnection) {
        leaderElection.start()
    }

    override fun onShutdownSignal(rapidsConnection: RapidsConnection) {
        leaderElection.close()
    }
}

// API-et har bare lesing, så appen har ingen skrivegruppe (TILGANG_SKRIV).
private fun lesetilgangFraEnv(env: Map<String, String>) =
    TilgangsgrupperTilTilganger(
        tilgangLesGruppeIder =
            env
                .getValue("TILGANG_LES")
                .split(",")
                .map(String::trim)
                .filter(String::isNotEmpty)
                .toSet(),
        tilgangSkrivGruppeIder = emptySet(),
    )

internal fun RapidsConnection.registrerRivers(
    dataSource: DataSource,
    spedisjonClient: SpedisjonClient,
    rettighetskategoriClient: RettighetskategoriClient,
    inntektskomponentenClient: InntektskomponentenClient,
    spleis: Spleis,
    backfillVedPersonAvstemming: Boolean = true,
) {
    val transaksjoner = PgTransaksjonProvider(dataSource)
    val backfill =
        SykepengegrunnlagBackfill(
            transaksjoner = transaksjoner,
            spleis = spleis,
            inntektsmeldinger = SpedisjonInntektsmeldinger(spedisjonClient),
            søknader = SpedisjonSøknader(spedisjonClient),
        )
    SykepengegrunnlagRiver(
        this,
        Sykepengegrunnlagsfastsettelse(
            transaksjoner = transaksjoner,
            rettighetskategorier = rettighetskategoriClient,
            inntektsmeldinger = SpedisjonInntektsmeldinger(spedisjonClient),
            søknader = SpedisjonSøknader(spedisjonClient),
            aOrdningen = inntektskomponentenClient,
        ),
    )
    SykepengegrunnlagResultatRiver(this, Sykepengegrunnlagsoppslag(transaksjoner, backfill))
    if (backfillVedPersonAvstemming) PersonAvstemmingRiver(this, backfill)
    SammenligningRiver(this, dataSource)
    val endring = Sykepengegrunnlagsendring(transaksjoner, SpedisjonInntektsmeldinger(spedisjonClient))
    SkjønnsmessigFastsettelseRiver(this, endring)
    OverstyrInntektOgRefusjonRiver(this, endring)
    OverstyrArbeidsforholdRiver(this, endring)
    GrunnbeløpsreguleringRiver(this, endring)
    KorrigertInntektsmeldingRiver(this, endring)
}
