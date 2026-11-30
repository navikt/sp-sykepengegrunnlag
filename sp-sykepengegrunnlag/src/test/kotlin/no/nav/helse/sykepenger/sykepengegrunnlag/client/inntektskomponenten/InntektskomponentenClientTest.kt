package no.nav.helse.sykepenger.sykepengegrunnlag.client.inntektskomponenten

import no.nav.helse.sykepenger.sykepengegrunnlag.domain.AOrdningsinntekt
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Identitetsnummer
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Skatteopplysning
import no.nav.sykepenger.libs.testing.testdata.lagIdentitetsnummer
import no.nav.sykepenger.libs.testing.testdata.lagOrganisasjonsnummer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.math.BigDecimal
import java.time.YearMonth

internal class InntektskomponentenClientTest {
    private val inntektskomponenten = FakeInntektskomponenten()

    @Test
    fun `spør etter inntektene for sykepengegrunnlaget med fødselsnummeret`() {
        hent()

        assertEquals(
            listOf(
                FakeInntektskomponenten.Kall(
                    fødselsnummer = FØDSELSNUMMER,
                    aktoerType = "NATURLIG_IDENT",
                    ainntektsfilter = "8-28Sykepenger",
                    formaal = "Sykepenger",
                    maanedFom = YearMonth.of(2025, 10),
                    maanedTom = YearMonth.of(2025, 12),
                    authorization = "Bearer token",
                ),
            ),
            inntektskomponenten.kall,
        )
    }

    @Test
    fun `tolker inntektene og tar vare på hele svaret`() {
        inntektskomponenten.leggTilInntekt(FØDSELSNUMMER, A1, YearMonth.of(2025, 11), "31000.50", fordel = "kontantytelse", beskrivelse = "fastloenn")
        inntektskomponenten.leggTilInntekt(FØDSELSNUMMER, A2, YearMonth.of(2025, 12), "2000", inntektType = "YTELSE_FRA_OFFENTLIGE", beskrivelse = "sykepenger")

        val oppslag = hent()

        assertEquals(
            listOf(
                AOrdningsinntekt(
                    A1,
                    Skatteopplysning(YearMonth.of(2025, 11), BigDecimal("31000.5"), Skatteopplysning.Inntekttype.LØNNSINNTEKT, "kontantytelse", "fastloenn"),
                ),
                AOrdningsinntekt(
                    A2,
                    Skatteopplysning(YearMonth.of(2025, 12), BigDecimal("2000"), Skatteopplysning.Inntekttype.YTELSE_FRA_OFFENTLIGE, "kontantytelse", "sykepenger"),
                ),
            ),
            oppslag.inntekter,
        )
        assertEquals(MÅNEDER, oppslag.måneder)
        assertEquals("8-28Sykepenger", oppslag.ainntektsfilter)
        assertEquals(true, oppslag.svar.contains(A1) && oppslag.svar.contains(A2))
    }

    @Test
    fun `feiler når inntektskomponenten svarer med aktør-ID`() {
        inntektskomponenten.leggTilInntekt(FØDSELSNUMMER, "1234567890123", YearMonth.of(2025, 12), "30000", virksomhetstype = "AKTOER_ID")

        assertThrows<IllegalStateException> { hent() }
    }

    @Test
    fun `feiler når inntektskomponenten feiler`() {
        inntektskomponenten.feiler()

        assertThrows<IllegalStateException> { hent() }
    }

    private fun hent() = inntektskomponenten.client.hentInntekterForSykepengegrunnlag(Identitetsnummer.fraString(FØDSELSNUMMER), MÅNEDER)

    private companion object {
        val A1 = lagOrganisasjonsnummer()
        val A2 = lagOrganisasjonsnummer()
        val FØDSELSNUMMER = lagIdentitetsnummer()
        val MÅNEDER = YearMonth.of(2025, 10)..YearMonth.of(2025, 12)
    }
}
