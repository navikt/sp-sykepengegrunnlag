package no.nav.helse.sykepenger.sykepengegrunnlag.client.spedisjon

import no.nav.helse.sykepenger.sykepengegrunnlag.domain.InntektsmeldingId
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.InternDokumentId
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Organisasjonsnummer
import no.nav.sykepenger.libs.testing.testdata.lagIdentitetsnummer
import no.nav.sykepenger.libs.testing.testdata.lagOrganisasjonsnummer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.math.BigDecimal
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID

internal class SpedisjonInntektsmeldingerTest {
    private val spedisjon = FakeSpedisjon()
    private val inntektsmeldinger = SpedisjonInntektsmeldinger(spedisjon.client)

    @Test
    fun `tolker inntektsmeldingene i samme rekkefølge som ID-ene`() {
        val mottatt = LocalDateTime.of(2026, 1, 15, 9, 30)
        val inntektsmeldingId = UUID.randomUUID()
        val første = spedisjon.lagInntektsmelding(FØDSELSNUMMER, A1, beregnetInntekt = "30000.0", mottattDato = mottatt, inntektsmeldingId = inntektsmeldingId)
        val andre = spedisjon.lagInntektsmelding(FØDSELSNUMMER, A2)

        val hentet = inntektsmeldinger.hent(listOf(InternDokumentId(andre), InternDokumentId(første)))

        assertEquals(listOf(andre, første), hentet.map { it.internDokumentId.uuid })
        val inntektsmelding = hentet[1]
        assertEquals(InntektsmeldingId(inntektsmeldingId), inntektsmelding.inntektsmeldingId)
        assertEquals(Organisasjonsnummer.fraString(A1), inntektsmelding.orgnummer)
        assertEquals(0, BigDecimal("30000").compareTo(inntektsmelding.beregnetInntektMånedlig))
        assertEquals(mottatt.atZone(ZoneId.of("Europe/Oslo")).toInstant(), inntektsmelding.mottattDato)
        assertEquals(1, spedisjon.antallOppslag)
    }

    @Test
    fun `finner inntektsmeldinger på alias-ID og gir hoved-ID-en og aliasene`() {
        val første = spedisjon.lagInntektsmelding(FØDSELSNUMMER, A1)
        val andre = spedisjon.lagInntektsmelding(FØDSELSNUMMER, A2)
        val aliasForFørste = spedisjon.lagAlias(første)
        val aliasForAndre = spedisjon.lagAlias(andre)

        val hentet = inntektsmeldinger.hent(listOf(aliasForAndre, første, aliasForFørste).map(::InternDokumentId))

        assertEquals(listOf(andre, første, første), hentet.map { it.internDokumentId.uuid })
        assertEquals(listOf(listOf(aliasForAndre), listOf(aliasForFørste), listOf(aliasForFørste)), hentet.map { it.aliaser.map(InternDokumentId::uuid) })
        assertEquals(1, spedisjon.antallOppslag)
    }

    @Test
    fun `feiler når Spedisjon mangler en inntektsmelding`() {
        val finnes = spedisjon.lagInntektsmelding(FØDSELSNUMMER, A1)

        assertThrows<IllegalStateException> { inntektsmeldinger.hent(listOf(InternDokumentId(finnes), InternDokumentId(UUID.randomUUID()))) }
    }

    @Test
    fun `feiler når Spedisjon feiler`() {
        val inntektsmelding = spedisjon.lagInntektsmelding(FØDSELSNUMMER, A1)
        spedisjon.feiler()

        assertThrows<Exception> { inntektsmeldinger.hent(listOf(InternDokumentId(inntektsmelding))) }
    }

    private companion object {
        val A1 = lagOrganisasjonsnummer()
        val A2 = lagOrganisasjonsnummer()
        val FØDSELSNUMMER = lagIdentitetsnummer()
    }
}
