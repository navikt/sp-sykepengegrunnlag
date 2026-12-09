package no.nav.helse.sykepenger.sykepengegrunnlag.kafka

import com.github.navikt.tbd_libs.rapids_and_rivers.test_support.TestRapid
import no.nav.helse.sykepenger.sykepengegrunnlag.TestDatabase
import no.nav.helse.sykepenger.sykepengegrunnlag.client.inntektskomponenten.FakeInntektskomponenten
import no.nav.helse.sykepenger.sykepengegrunnlag.client.rettighetskategori.FakeRettighetskategori
import no.nav.helse.sykepenger.sykepengegrunnlag.client.spedisjon.FakeSpedisjon
import no.nav.helse.sykepenger.sykepengegrunnlag.client.spleis.FakeSpleis
import no.nav.helse.sykepenger.sykepengegrunnlag.registrerRivers
import no.nav.sykepenger.libs.testing.testdata.lagIdentitetsnummer
import no.nav.sykepenger.libs.testing.testdata.lagOrganisasjonsnummer
import org.intellij.lang.annotations.Language
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import tools.jackson.databind.JsonNode
import tools.jackson.databind.node.ObjectNode
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.util.UUID

internal class SykepengegrunnlagRiverTest {
    private val spedisjon = FakeSpedisjon()
    private val rettighetskategori = FakeRettighetskategori()
    private val inntektskomponenten = FakeInntektskomponenten()
    private val rapid =
        TestRapid().apply {
            registrerRivers(TestDatabase.dataSource, spedisjon.client, rettighetskategori.client, inntektskomponenten.client, FakeSpleis().client)
        }

    @BeforeEach
    fun tømDatabasen() {
        TestDatabase.tøm()
    }

    @Test
    fun `svarer med ID-en til grunnlaget som er fastsatt fra inntektsmeldingen`() {
        val rettighetskategoriId = rettighetskategori.lagRettighetskategori(FØDSELSNUMMER)
        val inntektsmelding = spedisjon.lagInntektsmelding(FØDSELSNUMMER, A1, beregnetInntekt = "30000.0")

        rapid.sendTestMessage(lagSykepengegrunnlagBehov(rettighetskategoriId, listOf(lagArbeidsgiver(A1, inntektsmelding))), FØDSELSNUMMER)

        assertEquals(1, rapid.inspektør.size)
        assertEquals(FØDSELSNUMMER, rapid.inspektør.key(0))
        val løsning = rapid.inspektør.message(0).løsning()
        assertEquals(setOf("id"), løsning.propertyNames().toSet())
        val grunnlag = TestDatabase.grunnlag().single()
        assertEquals(UUID.fromString(løsning.path("id").asString()), grunnlag.id)
        assertEquals(FØDSELSNUMMER, grunnlag.fødselsnummer)
        assertEquals(SKJÆRINGSTIDSPUNKT, grunnlag.skjæringstidspunkt)
        assertEquals(rettighetskategoriId, grunnlag.rettighetskategoriId)
        assertBeløp("360000", grunnlag.sykepengegrunnlag)
        assertEquals(listOf(inntektsmelding), TestDatabase.inntektsmeldinger().map { it.internDokumentId })
    }

    @Test
    fun `svarer ikke når fastsettelsen feiler`() {
        val rettighetskategoriId = rettighetskategori.lagRettighetskategori(FØDSELSNUMMER)
        val im = spedisjon.lagInntektsmelding(FØDSELSNUMMER, A1)
        rettighetskategori.feiler()

        rapid.sendTestMessage(lagSykepengegrunnlagBehov(rettighetskategoriId, listOf(lagArbeidsgiver(A1, im))), FØDSELSNUMMER)

        assertSvarteIkke()
    }

    @Test
    fun `svarer med ID-en til grunnlaget som er fastsatt fra a-ordningen`() {
        val rettighetskategoriId = rettighetskategori.lagRettighetskategori(FØDSELSNUMMER)
        listOf(10, 11, 12).forEach { måned -> inntektskomponenten.leggTilInntekt(FØDSELSNUMMER, A1, YearMonth.of(2025, måned), "30000") }

        rapid.sendTestMessage(lagSykepengegrunnlagBehov(rettighetskategoriId, listOf(lagAOrdningen(A1, årsak = "GHOST"))), FØDSELSNUMMER)

        val grunnlag = TestDatabase.grunnlag().single()
        assertEquals(
            UUID.fromString(
                rapid.inspektør
                    .message(0)
                    .løsning()
                    .path("id")
                    .asString(),
            ),
            grunnlag.id,
        )
        assertBeløp("360000", grunnlag.sykepengegrunnlag)
        assertEquals(listOf(grunnlag.id to A1), TestDatabase.aOrdningsoppslag())
        assertEquals("GHOST", TestDatabase.arbeidsgivere().single().årsak)
    }

    @Test
    fun `svarer ikke når en arbeidsgiver mangler årsak`() {
        val rettighetskategoriId = rettighetskategori.lagRettighetskategori(FØDSELSNUMMER)
        val im = spedisjon.lagInntektsmelding(FØDSELSNUMMER, A1)

        rapid.sendTestMessage(lagSykepengegrunnlagBehov(rettighetskategoriId, listOf(lagArbeidsgiver(A1, im, årsak = null))), FØDSELSNUMMER)

        assertSvarteIkke()
    }

    @Test
    fun `svarer ikke når en arbeidsgiver har en ukjent inntektskilde`() {
        val rettighetskategoriId = rettighetskategori.lagRettighetskategori(FØDSELSNUMMER)
        val im = spedisjon.lagInntektsmelding(FØDSELSNUMMER, A1)

        rapid.sendTestMessage(
            lagSykepengegrunnlagBehov(rettighetskategoriId, listOf(lagArbeidsgiver(A1, im), lagArbeidsgiver(A2, null, inntektskilde = "INFOTRYGD"))),
            FØDSELSNUMMER,
        )

        assertSvarteIkke()
        assertEquals(emptyList<FakeInntektskomponenten.Kall>(), inntektskomponenten.kall)
    }

    @Test
    fun `behandler ikke behov som allerede er løst`() {
        val rettighetskategoriId = rettighetskategori.lagRettighetskategori(FØDSELSNUMMER)
        val im = spedisjon.lagInntektsmelding(FØDSELSNUMMER, A1)
        val behov = objectMapper.readTree(lagSykepengegrunnlagBehov(rettighetskategoriId, listOf(lagArbeidsgiver(A1, im)))) as ObjectNode
        behov.putObject("@løsning").putObject("Sykepengegrunnlag").put("id", UUID.randomUUID().toString())

        rapid.sendTestMessage(behov.toString(), FØDSELSNUMMER)

        assertSvarteIkke()
    }

    @Test
    fun `svarer med det samme grunnlaget når det samme behovet kommer på nytt`() {
        val rettighetskategoriId = rettighetskategori.lagRettighetskategori(FØDSELSNUMMER)
        val im1 = spedisjon.lagInntektsmelding(FØDSELSNUMMER, A1)
        val im2 = spedisjon.lagInntektsmelding(FØDSELSNUMMER, A2)

        rapid.sendTestMessage(lagSykepengegrunnlagBehov(rettighetskategoriId, listOf(lagArbeidsgiver(A1, im1), lagArbeidsgiver(A2, im2), lagAOrdningen(A3))), FØDSELSNUMMER)
        rapid.sendTestMessage(lagSykepengegrunnlagBehov(rettighetskategoriId, listOf(lagAOrdningen(A3), lagArbeidsgiver(A2, im2), lagArbeidsgiver(A1, im1))), FØDSELSNUMMER)

        assertEquals(2, rapid.inspektør.size)
        val id =
            rapid.inspektør
                .message(0)
                .løsning()
                .path("id")
                .asString()
        assertEquals(
            id,
            rapid.inspektør
                .message(1)
                .løsning()
                .path("id")
                .asString(),
        )
        assertEquals(listOf(UUID.fromString(id)), TestDatabase.grunnlag().map { it.id })
        assertEquals(2, spedisjon.antallOppslag)
        assertEquals(1, rettighetskategori.antallOppslag)
        assertEquals(1, inntektskomponenten.kall.size)
    }

    @Test
    fun `svarer med ID-en til grunnlaget som er fastsatt fra søknaden til selvstendig næringsdrivende`() {
        val rettighetskategoriId = rettighetskategori.lagRettighetskategori(FØDSELSNUMMER, hovedkategori = "SELVSTENDIG_NAERINGSDRIVENDE")
        val søknad = spedisjon.lagSelvstendigSøknad(FØDSELSNUMMER, listOf(FakeSpedisjon.InntektsÅr(2025, næringsinntekt = 500000)))

        rapid.sendTestMessage(lagSykepengegrunnlagBehov(rettighetskategoriId, emptyList(), søknadMeldingsreferanseId = søknad), FØDSELSNUMMER)

        val grunnlag = TestDatabase.grunnlag().single()
        assertEquals(
            UUID.fromString(
                rapid.inspektør
                    .message(0)
                    .løsning()
                    .path("id")
                    .asString(),
            ),
            grunnlag.id,
        )
        assertEquals(listOf(søknad), TestDatabase.selvstendiginntekter().map { it.søknadInternDokumentId })
    }

    private fun assertSvarteIkke() {
        assertEquals(0, rapid.inspektør.size)
        assertEquals(emptyList<TestDatabase.Grunnlagsrad>(), TestDatabase.grunnlag())
        assertEquals(emptyList<TestDatabase.Inntektsmeldingrad>(), TestDatabase.inntektsmeldinger())
        assertEquals(emptyList<TestDatabase.Søknadsrad>(), TestDatabase.søknader())
    }

    private fun assertBeløp(
        forventet: String,
        faktisk: BigDecimal,
    ) = assertEquals(0, BigDecimal(forventet).compareTo(faktisk), "forventet $forventet, men var $faktisk")

    private fun JsonNode.løsning() = path("@løsning").path("Sykepengegrunnlag")

    @Language("JSON")
    private fun lagSykepengegrunnlagBehov(
        rettighetskategoriId: UUID,
        arbeidsgivere: List<String>,
        skjæringstidspunkt: LocalDate = SKJÆRINGSTIDSPUNKT,
        fødselsnummer: String = FØDSELSNUMMER,
        søknadMeldingsreferanseId: UUID? = null,
    ) = """
        {
          "@event_name": "behov",
          "@id": "${UUID.randomUUID()}",
          "@opprettet": "${LocalDateTime.now()}",
          "@behov": ["Sykepengegrunnlag"],
          "fødselsnummer": "$fødselsnummer",
          "Sykepengegrunnlag": {
            "skjæringstidspunkt": "$skjæringstidspunkt",
            "rettighetskategoriId": "$rettighetskategoriId",
            "arbeidsgivere": [${arbeidsgivere.joinToString()}]${søknadMeldingsreferanseId?.let { ""","selvstendig": {"søknadMeldingsreferanseId": "$it"}""" } ?: ""}
          }
        }
        """

    @Language("JSON")
    private fun lagArbeidsgiver(
        orgnummer: String,
        inntektsmeldingMeldingsreferanseId: UUID?,
        inntektskilde: String = "INNTEKTSMELDING",
        årsak: String? = "SØKNAD",
    ) = """{"orgnummer": "$orgnummer", "inntektskilde": "$inntektskilde"${inntektsmeldingMeldingsreferanseId?.let { ", \"inntektsmeldingMeldingsreferanseId\": \"$it\"" } ?: ""}${årsak?.let { ", \"årsak\": \"$it\"" } ?: ""}}"""

    private fun lagAOrdningen(
        orgnummer: String,
        årsak: String = "SØKNAD",
    ) = lagArbeidsgiver(orgnummer, inntektsmeldingMeldingsreferanseId = null, inntektskilde = "A_ORDNINGEN", årsak = årsak)

    private companion object {
        val A1 = lagOrganisasjonsnummer()
        val A2 = lagOrganisasjonsnummer()
        val A3 = lagOrganisasjonsnummer()
        val FØDSELSNUMMER = lagIdentitetsnummer()
        val objectMapper = jacksonObjectMapper()
        val SKJÆRINGSTIDSPUNKT: LocalDate = LocalDate.of(2026, 1, 1)
    }
}
