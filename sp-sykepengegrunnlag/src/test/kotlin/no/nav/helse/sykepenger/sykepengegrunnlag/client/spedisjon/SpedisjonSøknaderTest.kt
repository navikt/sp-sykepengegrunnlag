package no.nav.helse.sykepenger.sykepengegrunnlag.client.spedisjon

import no.nav.helse.sykepenger.sykepengegrunnlag.domain.InternDokumentId
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.PensjonsgivendeInntekt
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.SøknadId
import no.nav.sykepenger.libs.testing.testdata.lagIdentitetsnummer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.util.UUID

internal class SpedisjonSøknaderTest {
    private val spedisjon = FakeSpedisjon()
    private val søknader = SpedisjonSøknader(spedisjon.client)

    @Test
    fun `tolker den pensjonsgivende inntekten i søknaden`() {
        val søknadId = UUID.randomUUID()
        val internDokumentId =
            spedisjon.lagSelvstendigSøknad(
                FØDSELSNUMMER,
                listOf(
                    FakeSpedisjon.InntektsÅr(2016, næringsinntekt = 400000, lønnsinntekt = 60000, lønnsinntektBarePensjonsdel = 40000),
                    FakeSpedisjon.InntektsÅr(2015, næringsinntekt = 440000, næringsinntektFraFiskeFangstEllerFamiliebarnehage = 10000),
                    FakeSpedisjon.InntektsÅr(2014, næringsinntekt = 380000, erFerdigLignet = false),
                ),
                søknadId = søknadId,
            )

        val søknad = søknader.hent(InternDokumentId(internDokumentId))

        assertEquals(InternDokumentId(internDokumentId), søknad.internDokumentId)
        assertEquals(SøknadId(søknadId), søknad.søknadId)
        assertEquals(
            listOf(
                PensjonsgivendeInntekt(2016, true, 60000, 40000, 400000, 0),
                PensjonsgivendeInntekt(2015, true, 0, 0, 440000, 10000),
                PensjonsgivendeInntekt(2014, false, 0, 0, 380000, 0),
            ),
            søknad.pensjonsgivendeInntekter,
        )
    }

    @Test
    fun `feiler når Spedisjon mangler søknaden`() {
        assertThrows<IllegalStateException> { søknader.hent(InternDokumentId(UUID.randomUUID())) }
    }

    private companion object {
        val FØDSELSNUMMER = lagIdentitetsnummer()
    }
}
