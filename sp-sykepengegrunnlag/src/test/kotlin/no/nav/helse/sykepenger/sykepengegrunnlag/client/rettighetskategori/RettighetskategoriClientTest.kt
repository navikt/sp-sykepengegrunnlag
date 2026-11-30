package no.nav.helse.sykepenger.sykepengegrunnlag.client.rettighetskategori

import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Hovedkategori
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Identitetsnummer
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.RettighetskategoriId
import no.nav.sykepenger.libs.testing.testdata.lagIdentitetsnummer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.util.UUID

internal class RettighetskategoriClientTest {
    private val rettighetskategori = FakeRettighetskategori()

    @Test
    fun `henter hovedkategorien`() {
        val id = rettighetskategori.lagRettighetskategori(FØDSELSNUMMER, hovedkategori = "SELVSTENDIG_NAERINGSDRIVENDE")

        val hovedkategori = rettighetskategori.client.hentHovedkategori(RettighetskategoriId(id), Identitetsnummer.fraString(FØDSELSNUMMER))

        assertEquals(Hovedkategori.SELVSTENDIG_NAERINGSDRIVENDE, hovedkategori)
    }

    @Test
    fun `feiler når sp-rettighetskategori ikke kjenner rettighetskategorien`() {
        assertThrows<IllegalStateException> {
            rettighetskategori.client.hentHovedkategori(RettighetskategoriId(UUID.randomUUID()), Identitetsnummer.fraString(FØDSELSNUMMER))
        }
    }

    @Test
    fun `feiler når sp-rettighetskategori feiler`() {
        val id = rettighetskategori.lagRettighetskategori(FØDSELSNUMMER)
        rettighetskategori.feiler()

        assertThrows<IllegalStateException> {
            rettighetskategori.client.hentHovedkategori(RettighetskategoriId(id), Identitetsnummer.fraString(FØDSELSNUMMER))
        }
    }

    private companion object {
        val FØDSELSNUMMER = lagIdentitetsnummer()
    }
}
