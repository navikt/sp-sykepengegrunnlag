package no.nav.helse.sykepenger.sykepengegrunnlag.application

import no.nav.helse.sykepenger.sykepengegrunnlag.domain.AOrdningsinntekt
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Arbeidsgiverårsak
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Hovedkategori
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Identitetsnummer
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Inntektskilde
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Inntektsmelding
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.InntektsmeldingId
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.InternDokumentId
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Opphav
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Organisasjonsnummer
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.PensjonsgivendeInntekt
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.RettighetskategoriId
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Skatteopplysning
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Skjønnsfastsettelse
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.SkjønnsfastsettelseId
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Sykepengegrunnlagsbehov
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Søknad
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.SøknadId
import no.nav.sykepenger.libs.testing.testdata.lagIdentitetsnummer
import no.nav.sykepenger.libs.testing.testdata.lagOrganisasjonsnummer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID

internal class SykepengegrunnlagsfastsettelseTest {
    private val transaksjoner = InMemoryTransaksjonProvider()
    private val repository = transaksjoner.sykepengegrunnlag
    private val rettighetskategorier = FakeRettighetskategorier(transaksjoner)
    private val inntektsmeldinger = FakeInntektsmeldinger(transaksjoner)
    private val søknader = FakeSøknader(transaksjoner)
    private val aOrdningen = FakeAOrdningen(transaksjoner)
    private val fastsettelse =
        Sykepengegrunnlagsfastsettelse(transaksjoner, rettighetskategorier, inntektsmeldinger, søknader, aOrdningen)

    @Test
    fun `fastsetter og lagrer grunnlaget fra inntektsmeldingen`() {
        val inntektsmelding = lagInntektsmelding(A1, månedlig = "30000")
        val behov = lagBehov(arbeidsgivere = listOf(fraInntektsmelding(inntektsmelding)))

        val grunnlag = fastsettelse.fastsett(behov)

        assertEquals(Opphav.VILKÅRSPRØVING, grunnlag.opphav)
        assertBeløp("360000", grunnlag.sykepengegrunnlag)
        assertEquals(listOf(grunnlag.id), repository.alle.map { it.id })
        assertEquals(listOf(inntektsmelding), repository.inntektsmeldinger)
    }

    @Test
    fun `fastsetter grunnlaget med hoved-ID-en når behovet viser til inntektsmeldingen med en alias-ID`() {
        val inntektsmelding = lagInntektsmelding(A1, månedlig = "30000")
        val alias = inntektsmeldinger.lagAlias(inntektsmelding)
        val behov = lagBehov(arbeidsgivere = listOf(fraInntektsmelding(inntektsmelding).copy(inntektsmeldingInternDokumentId = alias)))

        val grunnlag = fastsettelse.fastsett(behov)

        assertEquals(inntektsmelding.internDokumentId, grunnlag.arbeidsgivere.single().inntektsmeldingInternDokumentId)
        assertEquals(listOf(inntektsmelding.internDokumentId), repository.inntektsmeldinger.map { it.internDokumentId })
    }

    @Test
    fun `henter a-ordningen én gang for alle arbeidsgiverne med inntektskilden A_ORDNINGEN`() {
        lagAOrdningsinntekt(A1, beløp = "30000")
        lagAOrdningsinntekt(A2, beløp = "15000")
        val behov = lagBehov(arbeidsgivere = listOf(fraAOrdningen(A1), fraAOrdningen(A2)))

        val grunnlag = fastsettelse.fastsett(behov)

        assertEquals(1, aOrdningen.antallOppslag)
        assertEquals(0, inntektsmeldinger.antallOppslag)
        assertEquals(listOf(A1, A2), grunnlag.arbeidsgivere.map { it.orgnummer })
        assertBeløp("180000", grunnlag.sykepengegrunnlag)
        assertEquals(grunnlag.arbeidsgivere.map { it.aOrdningsoppslagId }.distinct(), repository.aOrdningsoppslag.map { it.id })
    }

    @Test
    fun `fastsetter grunnlaget med inntektsmelding og ghost-arbeidsforhold fra a-ordningen`() {
        val inntektsmelding = lagInntektsmelding(A1, månedlig = "30000")
        lagAOrdningsinntekt(A2, beløp = "15000")
        val behov = lagBehov(arbeidsgivere = listOf(fraAOrdningen(A2, Arbeidsgiverårsak.GHOST), fraInntektsmelding(inntektsmelding)))

        val grunnlag = fastsettelse.fastsett(behov)

        assertEquals(listOf(Inntektskilde.A_ORDNINGEN, Inntektskilde.INNTEKTSMELDING), grunnlag.arbeidsgivere.map { it.inntektskilde })
        assertEquals(listOf(Arbeidsgiverårsak.GHOST, Arbeidsgiverårsak.SØKNAD), grunnlag.arbeidsgivere.map { it.årsak })
        assertEquals(listOf(A2, A1), grunnlag.arbeidsgivere.map { it.orgnummer })
        assertBeløp("420000", grunnlag.sykepengegrunnlag)
        assertEquals(1, repository.aOrdningsoppslag.size)
        assertEquals(listOf(inntektsmelding), repository.inntektsmeldinger)
    }

    @Test
    fun `fastsetter grunnlaget for selvstendig næringsdrivende fra søknaden`() {
        val søknad = lagSøknad()
        val behov =
            lagBehov(
                søknadInternDokumentId = søknad.internDokumentId,
                rettighetskategoriId = rettighetskategorier.lagRettighetskategori(Hovedkategori.SELVSTENDIG_NAERINGSDRIVENDE),
            )

        val grunnlag = fastsettelse.fastsett(behov)

        assertEquals(søknad, grunnlag.selvstendig?.søknad)
        assertEquals(emptyList<Any>(), grunnlag.arbeidsgivere)
        assertEquals(listOf(grunnlag.id), repository.alle.map { it.id })
        assertEquals(0, inntektsmeldinger.antallOppslag)
        assertEquals(0, aOrdningen.antallOppslag)
    }

    @ParameterizedTest
    @EnumSource(Hovedkategori::class, names = ["ARBEIDSTAKER"], mode = EnumSource.Mode.EXCLUDE)
    fun `fastsetter ikke grunnlaget for arbeidsgivere når hovedkategorien ikke er arbeidstaker`(hovedkategori: Hovedkategori) {
        val inntektsmelding = lagInntektsmelding(A1, månedlig = "30000")
        val behov =
            lagBehov(
                arbeidsgivere = listOf(fraInntektsmelding(inntektsmelding)),
                rettighetskategoriId = rettighetskategorier.lagRettighetskategori(hovedkategori),
            )

        assertThrows<IllegalStateException> { fastsettelse.fastsett(behov) }
        assertEquals(emptyList<Any>(), repository.alle)
    }

    @ParameterizedTest
    @EnumSource(Hovedkategori::class, names = ["SELVSTENDIG_NAERINGSDRIVENDE"], mode = EnumSource.Mode.EXCLUDE)
    fun `fastsetter ikke grunnlaget fra søknaden når hovedkategorien ikke er selvstendig næringsdrivende`(hovedkategori: Hovedkategori) {
        val behov =
            lagBehov(
                søknadInternDokumentId = lagSøknad().internDokumentId,
                rettighetskategoriId = rettighetskategorier.lagRettighetskategori(hovedkategori),
            )

        assertThrows<IllegalStateException> { fastsettelse.fastsett(behov) }
        assertEquals(emptyList<Any>(), repository.alle)
    }

    @Test
    fun `gjenbruker grunnlaget og henter bare inntektsmeldingene på nytt når det samme behovet kommer på nytt`() {
        val inntektsmelding = lagInntektsmelding(A1, månedlig = "30000")
        lagAOrdningsinntekt(A2, beløp = "15000")
        val behov = lagBehov(arbeidsgivere = listOf(fraInntektsmelding(inntektsmelding), fraAOrdningen(A2)))
        val første = fastsettelse.fastsett(behov)

        val andre = fastsettelse.fastsett(behov)

        assertEquals(første.id, andre.id)
        assertEquals(listOf(første.id), repository.alle.map { it.id })
        assertEquals(1, rettighetskategorier.antallOppslag)
        assertEquals(2, inntektsmeldinger.antallOppslag)
        assertEquals(1, aOrdningen.antallOppslag)
    }

    @Test
    fun `gjenbruker grunnlaget når det samme behovet kommer på nytt med en alias-ID`() {
        val inntektsmelding = lagInntektsmelding(A1, månedlig = "30000")
        val alias = inntektsmeldinger.lagAlias(inntektsmelding)
        val rettighetskategoriId = rettighetskategorier.lagRettighetskategori()
        val første = fastsettelse.fastsett(lagBehov(arbeidsgivere = listOf(fraInntektsmelding(inntektsmelding)), rettighetskategoriId = rettighetskategoriId))

        val andre =
            fastsettelse.fastsett(
                lagBehov(
                    arbeidsgivere = listOf(fraInntektsmelding(inntektsmelding).copy(inntektsmeldingInternDokumentId = alias)),
                    rettighetskategoriId = rettighetskategoriId,
                ),
            )

        assertEquals(første.id, andre.id)
        assertEquals(listOf(første.id), repository.alle.map { it.id })
    }

    @Test
    fun `gjenbruker grunnlaget for selvstendig næringsdrivende når det samme behovet kommer på nytt`() {
        val behov =
            lagBehov(
                søknadInternDokumentId = lagSøknad().internDokumentId,
                rettighetskategoriId = rettighetskategorier.lagRettighetskategori(Hovedkategori.SELVSTENDIG_NAERINGSDRIVENDE),
            )
        val første = fastsettelse.fastsett(behov)

        val andre = fastsettelse.fastsett(behov)

        assertEquals(første.id, andre.id)
        assertEquals(1, søknader.antallOppslag)
    }

    @Test
    fun `fastsetter et nytt grunnlag når behovet er ulikt det forrige`() {
        val inntektsmelding = lagInntektsmelding(A1, månedlig = "30000")
        val første = fastsettelse.fastsett(lagBehov(arbeidsgivere = listOf(fraInntektsmelding(inntektsmelding)), rettighetskategoriId = rettighetskategorier.lagRettighetskategori()))

        val andre = fastsettelse.fastsett(lagBehov(arbeidsgivere = listOf(fraInntektsmelding(inntektsmelding)), rettighetskategoriId = rettighetskategorier.lagRettighetskategori()))

        assertNotEquals(første.id, andre.id)
        assertEquals(listOf(andre.id, første.id), repository.finnAlle(FØDSELSNUMMER, SKJÆRINGSTIDSPUNKT).map { it.id })
    }

    @Test
    fun `fastsetter et nytt grunnlag når årsaken er ulik den i det forrige`() {
        lagAOrdningsinntekt(A2, beløp = "15000")
        val rettighetskategoriId = rettighetskategorier.lagRettighetskategori()
        val første = fastsettelse.fastsett(lagBehov(arbeidsgivere = listOf(fraAOrdningen(A2, Arbeidsgiverårsak.GHOST)), rettighetskategoriId = rettighetskategoriId))

        val andre = fastsettelse.fastsett(lagBehov(arbeidsgivere = listOf(fraAOrdningen(A2, Arbeidsgiverårsak.SØKNAD)), rettighetskategoriId = rettighetskategoriId))

        assertNotEquals(første.id, andre.id)
        assertEquals(Arbeidsgiverårsak.SØKNAD, andre.arbeidsgivere.single().årsak)
    }

    @Test
    fun `gjenbruker bare det nyeste grunnlaget`() {
        val inntektsmelding = lagInntektsmelding(A1, månedlig = "30000")
        val behov = lagBehov(arbeidsgivere = listOf(fraInntektsmelding(inntektsmelding)))
        val vilkårsprøvd = fastsettelse.fastsett(behov)
        val skjønnsfastsatt =
            vilkårsprøvd.skjønnsfastsett(SkjønnsfastsettelseId(UUID.randomUUID()), listOf(Skjønnsfastsettelse(A1, BigDecimal("400000"))))
        transaksjoner.transaksjon { it.sykepengegrunnlag.lagre(skjønnsfastsatt, inntektsmeldinger = emptyList(), aOrdningsoppslag = null) }

        val nytt = fastsettelse.fastsett(behov)

        assertEquals(Opphav.VILKÅRSPRØVING, nytt.opphav)
        assertNotEquals(vilkårsprøvd.id, nytt.id)
        assertNotEquals(skjønnsfastsatt.id, nytt.id)
    }

    enum class Oppslag { RETTIGHETSKATEGORI, INNTEKTSMELDINGER, A_ORDNINGEN }

    @ParameterizedTest
    @EnumSource(Oppslag::class)
    fun `fastsetter ikke grunnlaget når et oppslag feiler`(oppslag: Oppslag) {
        when (oppslag) {
            Oppslag.RETTIGHETSKATEGORI -> rettighetskategorier.feiler()
            Oppslag.INNTEKTSMELDINGER -> inntektsmeldinger.feiler()
            Oppslag.A_ORDNINGEN -> aOrdningen.feiler()
        }
        val inntektsmelding = lagInntektsmelding(A1, månedlig = "30000")
        lagAOrdningsinntekt(A2, beløp = "15000")
        val behov = lagBehov(arbeidsgivere = listOf(fraInntektsmelding(inntektsmelding), fraAOrdningen(A2)))

        assertThrows<IllegalStateException> { fastsettelse.fastsett(behov) }
        assertEquals(emptyList<Any>(), repository.alle)
    }

    @Test
    fun `fastsetter ikke grunnlaget for selvstendig næringsdrivende når oppslaget av søknaden feiler`() {
        søknader.feiler()
        val behov =
            lagBehov(
                søknadInternDokumentId = lagSøknad().internDokumentId,
                rettighetskategoriId = rettighetskategorier.lagRettighetskategori(Hovedkategori.SELVSTENDIG_NAERINGSDRIVENDE),
            )

        assertThrows<IllegalStateException> { fastsettelse.fastsett(behov) }
        assertEquals(emptyList<Any>(), repository.alle)
    }

    private fun lagSøknad() =
        Søknad(
            internDokumentId = InternDokumentId(UUID.randomUUID()),
            søknadId = SøknadId(UUID.randomUUID()),
            pensjonsgivendeInntekter =
                (2022..2024).map {
                    PensjonsgivendeInntekt(
                        år = it,
                        erFerdigLignet = true,
                        lønnsinntekt = 0,
                        lønnsinntektBarePensjonsdel = 0,
                        næringsinntekt = 500000,
                        næringsinntektFraFiskeFangstEllerFamiliebarnehage = 0,
                    )
                },
            hentet = Instant.now(),
        ).also(søknader::leggTil)

    private fun lagAOrdningsinntekt(
        orgnummer: Organisasjonsnummer,
        beløp: String,
    ) = YearMonth.from(SKJÆRINGSTIDSPUNKT).minusMonths(1).let { måned ->
        aOrdningen.leggTil(
            AOrdningsinntekt(
                virksomhet = orgnummer.verdi,
                skatteopplysning =
                    Skatteopplysning(
                        måned = måned,
                        beløp = BigDecimal(beløp),
                        type = Skatteopplysning.Inntekttype.LØNNSINNTEKT,
                        fordel = "kontantytelse",
                        beskrivelse = "fastloenn",
                    ),
            ),
        )
    }

    private fun fraAOrdningen(
        orgnummer: Organisasjonsnummer,
        årsak: Arbeidsgiverårsak = Arbeidsgiverårsak.SØKNAD,
    ) = Sykepengegrunnlagsbehov.Arbeidsgiver(orgnummer, Inntektskilde.A_ORDNINGEN, null, årsak)

    private fun lagInntektsmelding(
        orgnummer: Organisasjonsnummer,
        månedlig: String,
    ) = Inntektsmelding(
        internDokumentId = InternDokumentId(UUID.randomUUID()),
        inntektsmeldingId = InntektsmeldingId(UUID.randomUUID()),
        orgnummer = orgnummer,
        beregnetInntektMånedlig = BigDecimal(månedlig),
        mottattDato = Instant.now(),
        hentet = Instant.now(),
    ).also(inntektsmeldinger::leggTil)

    private fun fraInntektsmelding(
        inntektsmelding: Inntektsmelding,
        årsak: Arbeidsgiverårsak = Arbeidsgiverårsak.SØKNAD,
    ) = Sykepengegrunnlagsbehov.Arbeidsgiver(inntektsmelding.orgnummer, Inntektskilde.INNTEKTSMELDING, inntektsmelding.internDokumentId, årsak)

    private fun lagBehov(
        arbeidsgivere: List<Sykepengegrunnlagsbehov.Arbeidsgiver> = emptyList(),
        søknadInternDokumentId: InternDokumentId? = null,
        rettighetskategoriId: RettighetskategoriId = rettighetskategorier.lagRettighetskategori(),
        skjæringstidspunkt: LocalDate = SKJÆRINGSTIDSPUNKT,
    ) = Sykepengegrunnlagsbehov(FØDSELSNUMMER, skjæringstidspunkt, rettighetskategoriId, arbeidsgivere, søknadInternDokumentId)

    private fun assertBeløp(
        forventet: String,
        faktisk: BigDecimal,
    ) = assertEquals(0, BigDecimal(forventet).compareTo(faktisk), "forventet $forventet, men var $faktisk")

    private companion object {
        val A1 = Organisasjonsnummer.fraString(lagOrganisasjonsnummer())
        val A2 = Organisasjonsnummer.fraString(lagOrganisasjonsnummer())
        val FØDSELSNUMMER = Identitetsnummer.fraString(lagIdentitetsnummer())
        val SKJÆRINGSTIDSPUNKT: LocalDate = LocalDate.of(2026, 1, 1)
    }
}
