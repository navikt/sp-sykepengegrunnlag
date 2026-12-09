package no.nav.helse.sykepenger.sykepengegrunnlag.domain

import no.nav.sykepenger.libs.testing.testdata.lagIdentitetsnummer
import no.nav.sykepenger.libs.testing.testdata.lagOrganisasjonsnummer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertDoesNotThrow
import org.junit.jupiter.api.assertThrows
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

internal class SykepengegrunnlagsbehovTest {
    @Test
    fun `behovet kan ha arbeidsgivere`() {
        assertDoesNotThrow { lagBehov(arbeidsgivere = listOf(lagArbeidsgiver())) }
    }

    @Test
    fun `behovet kan ha søknad fra selvstendig næringsdrivende`() {
        assertDoesNotThrow { lagBehov(søknadInternDokumentId = InternDokumentId(UUID.randomUUID())) }
    }

    @Test
    fun `behovet kan ikke ha både arbeidsgivere og søknad fra selvstendig næringsdrivende`() {
        assertThrows<IllegalArgumentException> {
            lagBehov(arbeidsgivere = listOf(lagArbeidsgiver()), søknadInternDokumentId = InternDokumentId(UUID.randomUUID()))
        }
    }

    @Test
    fun `behovet må ha enten arbeidsgivere eller søknad fra selvstendig næringsdrivende`() {
        assertThrows<IllegalArgumentException> { lagBehov() }
    }

    @Test
    fun `arbeidsgiver med inntektskilden INNTEKTSMELDING må ha inntektsmelding`() {
        assertThrows<IllegalArgumentException> { lagArbeidsgiver(Inntektskilde.INNTEKTSMELDING, inntektsmeldingInternDokumentId = null) }
    }

    @Test
    fun `arbeidsgiver med inntektskilden A_ORDNINGEN kan ikke ha inntektsmelding`() {
        assertThrows<IllegalArgumentException> { lagArbeidsgiver(Inntektskilde.A_ORDNINGEN, InternDokumentId(UUID.randomUUID())) }
    }

    @Test
    fun `bytter ID-ene til inntektsmeldingene med hoved-ID-ene og lar andre arbeidsgivere være`() {
        val alias = InternDokumentId(UUID.randomUUID())
        val hovedId = InternDokumentId(UUID.randomUUID())
        val fraAOrdningen = lagArbeidsgiver()
        val behov = lagBehov(arbeidsgivere = listOf(lagArbeidsgiver(Inntektskilde.INNTEKTSMELDING, alias), fraAOrdningen))

        val medHovedIder = behov.medHovedIder(listOf(lagInntektsmelding(hovedId, aliaser = listOf(alias))))

        assertEquals(listOf(hovedId, null), medHovedIder.arbeidsgivere.map { it.inntektsmeldingInternDokumentId })
        assertEquals(fraAOrdningen, medHovedIder.arbeidsgivere.last())
    }

    private fun lagInntektsmelding(
        internDokumentId: InternDokumentId,
        aliaser: List<InternDokumentId>,
    ) = Inntektsmelding(
        internDokumentId = internDokumentId,
        inntektsmeldingId = InntektsmeldingId(UUID.randomUUID()),
        orgnummer = Organisasjonsnummer.fraString(lagOrganisasjonsnummer()),
        beregnetInntektMånedlig = BigDecimal("30000"),
        mottattDato = Instant.now(),
        hentet = Instant.now(),
        aliaser = aliaser,
    )

    private fun lagArbeidsgiver(
        inntektskilde: Inntektskilde = Inntektskilde.A_ORDNINGEN,
        inntektsmeldingInternDokumentId: InternDokumentId? = null,
    ) = Sykepengegrunnlagsbehov.Arbeidsgiver(
        Organisasjonsnummer.fraString(lagOrganisasjonsnummer()),
        inntektskilde,
        inntektsmeldingInternDokumentId,
        Arbeidsgiverårsak.SØKNAD,
    )

    private fun lagBehov(
        arbeidsgivere: List<Sykepengegrunnlagsbehov.Arbeidsgiver> = emptyList(),
        søknadInternDokumentId: InternDokumentId? = null,
    ) = Sykepengegrunnlagsbehov(
        fødselsnummer = Identitetsnummer.fraString(lagIdentitetsnummer()),
        skjæringstidspunkt = LocalDate.of(2026, 1, 1),
        rettighetskategoriId = RettighetskategoriId(UUID.randomUUID()),
        arbeidsgivere = arbeidsgivere,
        søknadInternDokumentId = søknadInternDokumentId,
    )
}
