package no.nav.helse.sykepenger.sykepengegrunnlag.application

import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Arbeidsgiverinntekt
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Arbeidsgiverårsak
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Identitetsnummer
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Inntektsmelding
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.InntektsmeldingId
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.InternDokumentId
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Opphav
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Organisasjonsnummer
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.RettighetskategoriId
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Sykepengegrunnlag
import no.nav.sykepenger.libs.testing.testdata.lagIdentitetsnummer
import no.nav.sykepenger.libs.testing.testdata.lagOrganisasjonsnummer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

internal class SykepengegrunnlagsendringTest {
    private val transaksjoner = InMemoryTransaksjonProvider()
    private val repository = transaksjoner.sykepengegrunnlag
    private val outbox = transaksjoner.outbox
    private val inntektsmeldinger = FakeInntektsmeldinger(transaksjoner)
    private val endring = Sykepengegrunnlagsendring(transaksjoner, inntektsmeldinger)

    @Test
    fun `korrigert inntektsmelding lagrer et nytt grunnlag sammen med inntektsmeldingen`() {
        val forrige = lagreGrunnlag(lagInntektsmeldingISpedisjon(månedlig = "30000"))
        val korrigert = lagInntektsmeldingISpedisjon(månedlig = "32000")

        val utfall = endring.korrigerInntektsmelding(FØDSELSNUMMER, SKJÆRINGSTIDSPUNKT, A1, korrigert.internDokumentId)

        val nytt = (utfall as Endringsutfall.NyttGrunnlag).grunnlag
        assertEquals(Opphav.KORRIGERT_INNTEKTSMELDING, nytt.opphav)
        assertEquals(listOf(nytt.id, forrige.id), repository.finnAlle(FØDSELSNUMMER, SKJÆRINGSTIDSPUNKT).map { it.id })
        assertEquals(korrigert, repository.inntektsmeldinger.last())
    }

    @Test
    fun `et nytt grunnlag legger endret_sykepengegrunnlag i outboxen`() {
        val forrige = lagreGrunnlag(lagInntektsmeldingISpedisjon(månedlig = "30000"))
        val korrigert = lagInntektsmeldingISpedisjon(månedlig = "32000")

        val utfall = endring.korrigerInntektsmelding(FØDSELSNUMMER, SKJÆRINGSTIDSPUNKT, A1, korrigert.internDokumentId)

        val nytt = (utfall as Endringsutfall.NyttGrunnlag).grunnlag
        val melding = outbox.meldinger.single()
        assertEquals(FØDSELSNUMMER.verdi, melding.fødselsnummer)
        val json = jacksonObjectMapper().readTree(melding.melding)
        assertEquals("endret_sykepengegrunnlag", json.path("@event_name").asString())
        assertEquals(FØDSELSNUMMER.verdi, json.path("fødselsnummer").asString())
        assertEquals(SKJÆRINGSTIDSPUNKT.toString(), json.path("skjæringstidspunkt").asString())
        assertEquals(nytt.id.uuid.toString(), json.path("sykepengegrunnlagId").asString())
        assertEquals(forrige.id.uuid.toString(), json.path("forrigeSykepengegrunnlagId").asString())
        assertEquals("korrigert_inntektsmelding", json.path("opphav").asString())
        assertEquals(false, json.path("manuellVurdering").asBoolean())
    }

    @Test
    fun `korrigert inntektsmelding uten grunnlag ignoreres uten at inntektsmeldingen hentes`() {
        val korrigert = lagInntektsmeldingISpedisjon(månedlig = "32000")

        val utfall = endring.korrigerInntektsmelding(FØDSELSNUMMER, SKJÆRINGSTIDSPUNKT, A1, korrigert.internDokumentId)

        assertEquals(Endringsutfall.IngenGrunnlag(Opphav.KORRIGERT_INNTEKTSMELDING), utfall)
        assertEquals(0, inntektsmeldinger.antallOppslag)
        assertEquals(emptyList<Sykepengegrunnlag>(), repository.alle)
        assertEquals(emptyList<InMemoryOutbox.Melding>(), outbox.meldinger)
    }

    @Test
    fun `korrigert inntektsmelding som ikke endrer grunnlaget gir utfallet ingen endring`() {
        val forrige = lagreGrunnlag(lagInntektsmeldingISpedisjon(månedlig = "30000"))
        val korrigert = lagInntektsmeldingISpedisjon(månedlig = "30000")

        val utfall = endring.korrigerInntektsmelding(FØDSELSNUMMER, SKJÆRINGSTIDSPUNKT, A1, korrigert.internDokumentId)

        assertEquals(Endringsutfall.IngenEndring(Opphav.KORRIGERT_INNTEKTSMELDING, forrige), utfall)
        assertEquals(listOf(forrige.id), repository.alle.map { it.id })
        assertEquals(emptyList<InMemoryOutbox.Melding>(), outbox.meldinger)
    }

    @Test
    fun `lagrer ikke noe grunnlag når oppslaget av inntektsmeldingen feiler`() {
        val forrige = lagreGrunnlag(lagInntektsmeldingISpedisjon(månedlig = "30000"))
        val korrigert = lagInntektsmeldingISpedisjon(månedlig = "32000")
        inntektsmeldinger.feiler()

        assertThrows<IllegalStateException> { endring.korrigerInntektsmelding(FØDSELSNUMMER, SKJÆRINGSTIDSPUNKT, A1, korrigert.internDokumentId) }
        assertEquals(listOf(forrige.id), repository.alle.map { it.id })
        assertEquals(emptyList<InMemoryOutbox.Melding>(), outbox.meldinger)
    }

    @Test
    fun `lagrer ikke noe grunnlag når inntektsmeldingen gjelder en annen arbeidsgiver enn eventen`() {
        val forrige = lagreGrunnlag(lagInntektsmeldingISpedisjon(månedlig = "30000"))
        val korrigert = lagInntektsmeldingISpedisjon(månedlig = "32000", orgnummer = A2)

        assertThrows<IllegalStateException> { endring.korrigerInntektsmelding(FØDSELSNUMMER, SKJÆRINGSTIDSPUNKT, A1, korrigert.internDokumentId) }
        assertEquals(listOf(forrige.id), repository.alle.map { it.id })
        assertEquals(emptyList<InMemoryOutbox.Melding>(), outbox.meldinger)
    }

    private fun lagreGrunnlag(inntektsmelding: Inntektsmelding): Sykepengegrunnlag {
        val grunnlag =
            Sykepengegrunnlag.fastsett(
                fødselsnummer = FØDSELSNUMMER,
                skjæringstidspunkt = SKJÆRINGSTIDSPUNKT,
                rettighetskategoriId = RettighetskategoriId(UUID.randomUUID()),
                arbeidsgivere = listOf(Arbeidsgiverinntekt.fraInntektsmelding(inntektsmelding, Arbeidsgiverårsak.SØKNAD)),
                nå = Instant.now(),
            )
        transaksjoner.transaksjon { it.sykepengegrunnlag.lagre(grunnlag, listOf(inntektsmelding), aOrdningsoppslag = null) }
        return grunnlag
    }

    private fun lagInntektsmeldingISpedisjon(
        månedlig: String,
        orgnummer: Organisasjonsnummer = A1,
    ) = Inntektsmelding(
        internDokumentId = InternDokumentId(UUID.randomUUID()),
        inntektsmeldingId = InntektsmeldingId(UUID.randomUUID()),
        orgnummer = orgnummer,
        beregnetInntektMånedlig = BigDecimal(månedlig),
        mottattDato = Instant.now(),
        hentet = Instant.now(),
    ).also(inntektsmeldinger::leggTil)

    private companion object {
        val FØDSELSNUMMER = Identitetsnummer.fraString(lagIdentitetsnummer())
        val A1 = Organisasjonsnummer.fraString(lagOrganisasjonsnummer())
        val A2 = Organisasjonsnummer.fraString(lagOrganisasjonsnummer())
        val SKJÆRINGSTIDSPUNKT: LocalDate = LocalDate.of(2026, 1, 1)
    }
}
