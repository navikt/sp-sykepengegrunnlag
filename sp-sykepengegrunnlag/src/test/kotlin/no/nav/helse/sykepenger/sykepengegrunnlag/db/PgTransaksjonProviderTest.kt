package no.nav.helse.sykepenger.sykepengegrunnlag.db

import no.nav.helse.sykepenger.sykepengegrunnlag.TestDatabase
import no.nav.helse.sykepenger.sykepengegrunnlag.application.Transaksjonskontekst
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Arbeidsgiverinntekt
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Arbeidsgiverårsak
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Identitetsnummer
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Inntektsmelding
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.InntektsmeldingId
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.InternDokumentId
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Organisasjonsnummer
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.RettighetskategoriId
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Sykepengegrunnlag
import no.nav.sykepenger.libs.testing.assertions.assertJsonEquals
import no.nav.sykepenger.libs.testing.testdata.lagIdentitetsnummer
import no.nav.sykepenger.libs.testing.testdata.lagOrganisasjonsnummer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

internal class PgTransaksjonProviderTest {
    private val transaksjoner = PgTransaksjonProvider(TestDatabase.dataSource)

    @BeforeEach
    fun setup() {
        TestDatabase.tøm()
    }

    @Test
    fun `lagrer grunnlaget og meldingen i outboxen i samme transaksjon`() {
        val grunnlag = lagGrunnlag()

        transaksjoner.transaksjon { it.lagreMedMelding(grunnlag) }

        assertEquals(grunnlag.id, finnNyeste()?.id)
        val rad = TestDatabase.outbox().single()
        assertEquals(FØDSELSNUMMER, rad.fødselsnummer)
        assertJsonEquals(MELDING, rad.melding)
        assertNull(rad.publisertTidspunkt)
    }

    @Test
    fun `verken grunnlaget eller meldingen blir lagret når transaksjonen rulles tilbake`() {
        assertThrows<IllegalStateException> {
            transaksjoner.transaksjon {
                it.lagreMedMelding(lagGrunnlag())
                it.migreringslogg.loggfør(Identitetsnummer.fraString(FØDSELSNUMMER), antallFraSpleis = 2, antallNye = 1)
                error("Feiler etter at grunnlaget og meldingen er skrevet")
            }
        }

        assertNull(finnNyeste())
        assertEquals(emptyList<TestDatabase.Outboxrad>(), TestDatabase.outbox())
        assertEquals(emptyList<TestDatabase.Migreringsloggrad>(), TestDatabase.migreringslogg())
    }

    @Test
    fun `lagrer migreringsloggen i transaksjonen`() {
        transaksjoner.transaksjon {
            it.migreringslogg.loggfør(Identitetsnummer.fraString(FØDSELSNUMMER), antallFraSpleis = 3, antallNye = 2)
        }

        val rad = TestDatabase.migreringslogg().single()
        assertEquals(FØDSELSNUMMER, rad.fødselsnummer)
        assertEquals(3, rad.antallFraSpleis)
        assertEquals(2, rad.antallNye)
    }

    private fun Transaksjonskontekst.lagreMedMelding(grunnlag: Sykepengegrunnlag) {
        sykepengegrunnlag.lagre(grunnlag, listOf(INNTEKTSMELDING), aOrdningsoppslag = null)
        outbox.leggTil(FØDSELSNUMMER, MELDING)
    }

    private fun finnNyeste() = transaksjoner.transaksjon { it.sykepengegrunnlag.finnNyesteOrNull(Identitetsnummer.fraString(FØDSELSNUMMER), SKJÆRINGSTIDSPUNKT) }

    private fun lagGrunnlag() =
        Sykepengegrunnlag.fastsett(
            fødselsnummer = Identitetsnummer.fraString(FØDSELSNUMMER),
            skjæringstidspunkt = SKJÆRINGSTIDSPUNKT,
            rettighetskategoriId = RettighetskategoriId(UUID.randomUUID()),
            arbeidsgivere = listOf(Arbeidsgiverinntekt.fraInntektsmelding(INNTEKTSMELDING, Arbeidsgiverårsak.SØKNAD)),
            nå = Instant.now(),
        )

    private companion object {
        val FØDSELSNUMMER = lagIdentitetsnummer()
        val SKJÆRINGSTIDSPUNKT: LocalDate = LocalDate.of(2026, 1, 1)
        val INNTEKTSMELDING =
            Inntektsmelding(
                internDokumentId = InternDokumentId(UUID.randomUUID()),
                inntektsmeldingId = InntektsmeldingId(UUID.randomUUID()),
                orgnummer = Organisasjonsnummer.fraString(lagOrganisasjonsnummer()),
                beregnetInntektMånedlig = BigDecimal("30000"),
                mottattDato = Instant.now(),
                hentet = Instant.now(),
            )
        const val MELDING = """{"@event_name":"endret_sykepengegrunnlag"}"""
    }
}
