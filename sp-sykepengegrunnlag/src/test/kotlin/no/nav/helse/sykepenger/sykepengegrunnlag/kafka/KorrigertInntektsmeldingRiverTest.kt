package no.nav.helse.sykepenger.sykepengegrunnlag.kafka

import com.github.navikt.tbd_libs.rapids_and_rivers.test_support.TestRapid
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import kotliquery.sessionOf
import no.nav.helse.sykepenger.sykepengegrunnlag.TestDatabase
import no.nav.helse.sykepenger.sykepengegrunnlag.client.inntektskomponenten.FakeInntektskomponenten
import no.nav.helse.sykepenger.sykepengegrunnlag.client.rettighetskategori.FakeRettighetskategori
import no.nav.helse.sykepenger.sykepengegrunnlag.client.spedisjon.FakeSpedisjon
import no.nav.helse.sykepenger.sykepengegrunnlag.client.spleis.FakeSpleis
import no.nav.helse.sykepenger.sykepengegrunnlag.db.PgSykepengegrunnlagRepository
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Arbeidsgiverinntekt
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Arbeidsgiverårsak
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Identitetsnummer
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Inntektskilde
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Inntektsmelding
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.InntektsmeldingId
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.InternDokumentId
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Opphav
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Organisasjonsnummer
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.RettighetskategoriId
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Sykepengegrunnlag
import no.nav.helse.sykepenger.sykepengegrunnlag.registrerRivers
import no.nav.sykepenger.libs.leaderelection.LeaderElection
import no.nav.sykepenger.libs.outbox.OutboxPubliseringsjobb
import no.nav.sykepenger.libs.testing.testdata.lagIdentitetsnummer
import no.nav.sykepenger.libs.testing.testdata.lagOrganisasjonsnummer
import org.intellij.lang.annotations.Language
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID

internal class KorrigertInntektsmeldingRiverTest {
    private val meterRegistry = SimpleMeterRegistry()
    private val spedisjon = FakeSpedisjon()
    private val rapid =
        TestRapid(meterRegistry).apply {
            registrerRivers(TestDatabase.dataSource, spedisjon.client, FakeRettighetskategori().client, FakeInntektskomponenten().client, FakeSpleis().client)
        }
    private val outboxjobb = OutboxPubliseringsjobb(TestDatabase.dataSource, rapid, LeaderElection { true })

    @BeforeEach
    fun setup() {
        TestDatabase.tøm()
    }

    @Test
    fun `lagrer et nytt grunnlag med inntekten fra inntektsmeldingen og sender endret_sykepengegrunnlag`() {
        val forrige = lagreGrunnlag(beregnetInntektMånedlig = "30000")
        val inntektsmeldingId = spedisjon.lagInntektsmelding(FØDSELSNUMMER, ORGNUMMER, beregnetInntekt = "32000")

        rapid.sendTestMessage(lagKorrigertInntektsmelding(inntektsmeldingId), FØDSELSNUMMER)

        val nytt = checkNotNull(finnNyeste())
        assertEquals(Opphav.KORRIGERT_INNTEKTSMELDING, nytt.opphav)
        val arbeidsgiver = nytt.arbeidsgivere.single()
        assertEquals(Inntektskilde.INNTEKTSMELDING, arbeidsgiver.inntektskilde)
        assertEquals(InternDokumentId(inntektsmeldingId), arbeidsgiver.inntektsmeldingInternDokumentId)
        assertEquals(0, BigDecimal("384000").compareTo(arbeidsgiver.omregnetÅrsinntekt))

        outboxjobb.publiserUpubliserte()
        assertEquals(1, rapid.inspektør.size)
        assertEquals(FØDSELSNUMMER, rapid.inspektør.key(0))
        val melding = rapid.inspektør.message(0)
        assertEquals("endret_sykepengegrunnlag", melding.path("@event_name").asString())
        assertEquals(FØDSELSNUMMER, melding.path("fødselsnummer").asString())
        assertEquals(SKJÆRINGSTIDSPUNKT.toString(), melding.path("skjæringstidspunkt").asString())
        assertEquals(nytt.id.uuid.toString(), melding.path("sykepengegrunnlagId").asString())
        assertEquals(forrige.id.uuid.toString(), melding.path("forrigeSykepengegrunnlagId").asString())
        assertEquals("korrigert_inntektsmelding", melding.path("opphav").asString())
        assertEquals(false, melding.path("manuellVurdering").asBoolean())
    }

    @Test
    fun `teller endringen når inntektsmeldingen ikke endrer grunnlaget`() {
        val forrige = lagreGrunnlag(beregnetInntektMånedlig = "30000")
        val inntektsmeldingId = spedisjon.lagInntektsmelding(FØDSELSNUMMER, ORGNUMMER, beregnetInntekt = "30000")

        rapid.sendTestMessage(lagKorrigertInntektsmelding(inntektsmeldingId), FØDSELSNUMMER)

        assertEquals(forrige.id, finnNyeste()?.id)
        outboxjobb.publiserUpubliserte()
        assertEquals(0, rapid.inspektør.size)
        assertEquals(1.0, meterRegistry.counter("sykepengegrunnlag_endring_uten_endring", "opphav", "korrigert_inntektsmelding").count())
    }

    @Test
    fun `teller og ignorerer endringen når det ikke finnes noe grunnlag`() {
        val inntektsmeldingId = spedisjon.lagInntektsmelding(FØDSELSNUMMER, ORGNUMMER, beregnetInntekt = "32000")

        rapid.sendTestMessage(lagKorrigertInntektsmelding(inntektsmeldingId), FØDSELSNUMMER)

        assertEquals(null, finnNyeste())
        outboxjobb.publiserUpubliserte()
        assertEquals(0, rapid.inspektør.size)
        assertEquals(1.0, meterRegistry.counter("sykepengegrunnlag_endring_uten_grunnlag", "opphav", "korrigert_inntektsmelding").count())
    }

    @Test
    fun `krasjer når inntektsmeldingen gjelder en annen arbeidsgiver enn eventen, slik at den prøves på nytt`() {
        val forrige = lagreGrunnlag(beregnetInntektMånedlig = "30000")
        val inntektsmeldingForEnAnnenArbeidsgiver = spedisjon.lagInntektsmelding(FØDSELSNUMMER, lagOrganisasjonsnummer(), beregnetInntekt = "32000")

        assertThrows<IllegalStateException> {
            rapid.sendTestMessage(lagKorrigertInntektsmelding(inntektsmeldingForEnAnnenArbeidsgiver), FØDSELSNUMMER)
        }

        assertEquals(forrige.id, finnNyeste()?.id)
        outboxjobb.publiserUpubliserte()
        assertEquals(0, rapid.inspektør.size)
    }

    private fun finnNyeste() =
        sessionOf(TestDatabase.dataSource).use { session ->
            session.transaction { PgSykepengegrunnlagRepository(it).finnNyesteOrNull(Identitetsnummer.fraString(FØDSELSNUMMER), SKJÆRINGSTIDSPUNKT) }
        }

    private fun lagreGrunnlag(beregnetInntektMånedlig: String): Sykepengegrunnlag {
        val inntektsmelding =
            Inntektsmelding(
                internDokumentId = InternDokumentId(UUID.randomUUID()),
                inntektsmeldingId = InntektsmeldingId(UUID.randomUUID()),
                orgnummer = Organisasjonsnummer.fraString(ORGNUMMER),
                beregnetInntektMånedlig = BigDecimal(beregnetInntektMånedlig),
                mottattDato = Instant.now(),
                hentet = Instant.now(),
            )
        val grunnlag =
            Sykepengegrunnlag.fastsett(
                fødselsnummer = Identitetsnummer.fraString(FØDSELSNUMMER),
                skjæringstidspunkt = SKJÆRINGSTIDSPUNKT,
                rettighetskategoriId = RettighetskategoriId(UUID.randomUUID()),
                arbeidsgivere = listOf(Arbeidsgiverinntekt.fraInntektsmelding(inntektsmelding, Arbeidsgiverårsak.SØKNAD)),
                nå = Instant.now(),
            )
        sessionOf(TestDatabase.dataSource).use { session ->
            session.transaction { PgSykepengegrunnlagRepository(it).lagre(grunnlag, listOf(inntektsmelding), aOrdningsoppslag = null) }
        }
        return grunnlag
    }

    @Language("JSON")
    private fun lagKorrigertInntektsmelding(inntektsmeldingId: UUID) =
        """
        {
          "@event_name": "korrigert_inntektsmelding",
          "@id": "${UUID.randomUUID()}",
          "@opprettet": "${LocalDateTime.now()}",
          "fødselsnummer": "$FØDSELSNUMMER",
          "skjæringstidspunkt": "$SKJÆRINGSTIDSPUNKT",
          "orgnummer": "$ORGNUMMER",
          "inntektsmeldingMeldingsreferanseId": "$inntektsmeldingId"
        }
        """

    private companion object {
        val FØDSELSNUMMER = lagIdentitetsnummer()
        val ORGNUMMER = lagOrganisasjonsnummer()
        val SKJÆRINGSTIDSPUNKT: LocalDate = LocalDate.of(2026, 1, 1)
    }
}
