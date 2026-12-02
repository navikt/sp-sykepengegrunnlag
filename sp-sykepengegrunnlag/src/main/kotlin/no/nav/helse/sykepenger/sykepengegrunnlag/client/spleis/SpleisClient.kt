package no.nav.helse.sykepenger.sykepengegrunnlag.client.spleis

import com.github.navikt.tbd_libs.azure.AzureTokenProvider
import com.github.navikt.tbd_libs.result_object.getOrThrow
import no.nav.helse.sykepenger.sykepengegrunnlag.application.Spleis
import no.nav.helse.sykepenger.sykepengegrunnlag.application.SykepengegrunnlagFraSpleis
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Arbeidsgiverinntekt
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Arbeidsgiverårsak
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.HendelseId
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Identitetsnummer
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.InntektsdataFraSpleis
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Inntektskilde
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Opphav
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Organisasjonsnummer
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.OverstyringId
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.OverstyrtInntekt
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.PensjonsgivendeInntektFraSpleis
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.RettighetskategoriId
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Skatteopplysning
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Skjønnsfastsatt
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.SkjønnsfastsettelseId
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Sykepengegrunnlag
import tools.jackson.module.kotlin.jacksonObjectMapper
import tools.jackson.module.kotlin.readValue
import java.math.BigDecimal
import java.math.RoundingMode
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.util.UUID

internal class SpleisClient(
    private val baseUrl: String,
    private val scope: String,
    private val tokenProvider: AzureTokenProvider,
    private val httpClient: HttpClient = HttpClient.newHttpClient(),
) : Spleis {
    override fun hentSykepengegrunnlag(fødselsnummer: Identitetsnummer): List<SykepengegrunnlagFraSpleis> {
        val token = tokenProvider.bearerToken(scope).getOrThrow().token
        val request =
            HttpRequest
                .newBuilder(URI("$baseUrl/api/sykepengegrunnlag"))
                .timeout(Duration.ofSeconds(10))
                .header("Accept", "application/json")
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer $token")
                .header("callId", UUID.randomUUID().toString())
                .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(mapOf("fødselsnummer" to fødselsnummer.verdi))))
                .build()
        val response = httpClient.send(request, HttpResponse.BodyHandlers.ofString())
        check(response.statusCode() == 200) { "spleis-api svarte HTTP ${response.statusCode()} for sykepengegrunnlag" }
        return objectMapper.readValue<SpleisSvar>(response.body()).sykepengegrunnlag.map { it.tilBackfillgrunnlag() }
    }

    companion object {
        private val objectMapper = jacksonObjectMapper()

        fun fraMiljø(
            env: Map<String, String>,
            tokenProvider: AzureTokenProvider,
        ) = SpleisClient(
            baseUrl = env.getValue("SPLEIS_API_BASE_URL"),
            scope = env.getValue("SPLEIS_API_SCOPE"),
            tokenProvider = tokenProvider,
        )
    }
}

private data class SpleisSvar(
    val sykepengegrunnlag: List<GrunnlagDto>,
)

private data class GrunnlagDto(
    val sykepengegrunnlagId: UUID,
    val skjæringstidspunkt: LocalDate,
    val opprettet: LocalDateTime,
    val opphav: String,
    val rettighetskategoriId: UUID,
    val beregningsgrunnlag: BigDecimal,
    val sykepengegrunnlag: BigDecimal,
    val seksG: BigDecimal,
    val er6GBegrenset: Boolean,
    val grunnbeløp: BigDecimal?,
    val arbeidsgivere: List<ArbeidsgiverDto>,
    val selvstendig: SelvstendigDto?,
) {
    fun tilBackfillgrunnlag(): SykepengegrunnlagFraSpleis {
        val opphav = Opphav.valueOf(opphav)
        return SykepengegrunnlagFraSpleis(
            id = Sykepengegrunnlag.Id(sykepengegrunnlagId),
            skjæringstidspunkt = skjæringstidspunkt,
            rettighetskategoriId = RettighetskategoriId(rettighetskategoriId),
            opphav = opphav,
            fastsattTidspunkt = opprettet.iOslo(),
            arbeidsgivere = arbeidsgivere.map { it.tilArbeidsgiverinntekt() },
            selvstendig = selvstendig?.tilSelvstendig(),
            grunnbeløp = grunnbeløpFraSpleis(opphav),
            seksG = seksG,
            beregningsgrunnlag = beregningsgrunnlag,
            sykepengegrunnlag = sykepengegrunnlag,
            er6GBegrenset = er6GBegrenset,
        )
    }

    // Eldre spleis-api sender bare 6G for Infotrygd.
    private fun grunnbeløpFraSpleis(opphav: Opphav): BigDecimal =
        grunnbeløp
            ?: if (opphav == Opphav.BACKFILL_INFOTRYGD) {
                seksG.divide(ANTALL_G_I_6G, 2, RoundingMode.HALF_UP)
            } else {
                error("Sykepengegrunnlaget fra Spleis mangler grunnbeløp")
            }
}

private val ANTALL_G_I_6G = 6.toBigDecimal()

private data class ArbeidsgiverDto(
    val orgnummer: String,
    val deaktivert: Boolean,
    val årsak: String?,
    val inntektskilde: String,
    val faktaavklartInntekt: InntektsdataDto,
    val omregnetÅrsinntekt: BigDecimal,
    val korrigertInntekt: InntektsdataDto?,
    val skjønnsmessigFastsatt: InntektsdataDto?,
    val skatteopplysninger: List<SkatteopplysningDto>,
) {
    fun tilArbeidsgiverinntekt() =
        Arbeidsgiverinntekt(
            orgnummer = Organisasjonsnummer.fraString(orgnummer),
            inntektskilde = Inntektskilde.valueOf(inntektskilde),
            inntektsmeldingInternDokumentId = null,
            inntektsmeldingHentet = null,
            skatteopplysninger = skatteopplysninger.map { it.tilSkatteopplysning() },
            aOrdningsoppslagId = null,
            aOrdningenHentet = null,
            omregnetÅrsinntekt = faktaavklartInntekt.beløp,
            overstyrtInntekt = korrigertInntekt?.let { OverstyrtInntekt(OverstyringId(it.hendelseId), it.beløp, it.dato, it.tidsstempel.iOslo()) },
            skjønnsfastsatt = skjønnsmessigFastsatt?.tilSkjønnsfastsatt(),
            deaktivert = deaktivert,
            faktaavklartInntekt = faktaavklartInntekt.tilInntektsdata(),
            årsak = årsak?.let(Arbeidsgiverårsak::valueOf),
            omregnetÅrsinntektFraSpleis = omregnetÅrsinntekt,
        )
}

private data class SelvstendigDto(
    val faktaavklartInntekt: InntektsdataDto,
    val pensjonsgivendeInntekter: List<PensjonsgivendeInntektDto>,
    val anvendtGrunnbeløp: BigDecimal,
    val beregningsgrunnlag: BigDecimal,
) {
    fun tilSelvstendig() =
        SykepengegrunnlagFraSpleis.Selvstendig(
            faktaavklartInntekt = faktaavklartInntekt.tilInntektsdata(),
            pensjonsgivendeInntekter = pensjonsgivendeInntekter.map { PensjonsgivendeInntektFraSpleis(it.år, it.beløp) },
            anvendtGrunnbeløp = anvendtGrunnbeløp,
            beregningsgrunnlag = beregningsgrunnlag,
        )
}

private data class PensjonsgivendeInntektDto(
    val år: Int,
    val beløp: BigDecimal,
)

private data class SkatteopplysningDto(
    val hendelseId: UUID,
    val måned: YearMonth,
    val beløp: BigDecimal,
    val type: String,
    val fordel: String,
    val beskrivelse: String,
    val tidsstempel: LocalDateTime,
) {
    fun tilSkatteopplysning() = Skatteopplysning(måned, beløp, Skatteopplysning.Inntekttype.valueOf(type), fordel, beskrivelse, HendelseId(hendelseId), tidsstempel.iOslo())
}

private data class InntektsdataDto(
    val hendelseId: UUID,
    val dato: LocalDate,
    val beløp: BigDecimal,
    val tidsstempel: LocalDateTime,
) {
    fun tilInntektsdata() = InntektsdataFraSpleis(HendelseId(hendelseId), dato, beløp, tidsstempel.iOslo())

    fun tilSkjønnsfastsatt() = Skjønnsfastsatt(SkjønnsfastsettelseId(hendelseId), beløp, dato, tidsstempel.iOslo())
}

private val OSLO = ZoneId.of("Europe/Oslo")

private fun LocalDateTime.iOslo() = atZone(OSLO).toInstant()
