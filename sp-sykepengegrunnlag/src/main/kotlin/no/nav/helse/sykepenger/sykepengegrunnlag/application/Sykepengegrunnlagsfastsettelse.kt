package no.nav.helse.sykepenger.sykepengegrunnlag.application

import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Arbeidsgiverinntekt
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Hovedkategori
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Inntektskilde
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.InternDokumentId
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Sykepengegrunnlag
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Sykepengegrunnlagsbehov
import no.nav.sykepenger.libs.logging.loggInfo
import java.time.Instant

internal class Sykepengegrunnlagsfastsettelse(
    private val transaksjoner: TransaksjonProvider,
    private val rettighetskategorier: Rettighetskategorier,
    private val inntektsmeldinger: Inntektsmeldinger,
    private val søknader: Søknader,
    private val aOrdningen: AOrdningen,
) {
    /**
     * Oppslagene gjøres utenfor databasetransaksjonene, slik at ingen transaksjon står åpen mens vi venter på andre systemer. To like behov
     * samtidig kan derfor gi to grunnlag, men da gjenbrukes det nyeste neste gang.
     */
    fun fastsett(behov: Sykepengegrunnlagsbehov): Sykepengegrunnlag {
        finnGrunnlagSomKanGjenbrukes(behov)?.let { return it }
        val hovedkategori = rettighetskategorier.hentHovedkategori(behov.rettighetskategoriId, behov.fødselsnummer)
        val søknadInternDokumentId = behov.søknadInternDokumentId
        if (søknadInternDokumentId != null) {
            check(hovedkategori == Hovedkategori.SELVSTENDIG_NAERINGSDRIVENDE) {
                "Hovedkategorien $hovedkategori passer ikke med søknaden fra selvstendig næringsdrivende"
            }
            return fastsettForSelvstendig(behov, søknadInternDokumentId)
        }
        check(hovedkategori == Hovedkategori.ARBEIDSTAKER) { "Hovedkategorien $hovedkategori støttes ikke ennå" }
        return fastsettForArbeidsgivere(behov)
    }

    /** Bare det nyeste grunnlaget gjenbrukes, slik at det nyeste alltid er det Spleis bruker når neste endring kommer. */
    private fun finnGrunnlagSomKanGjenbrukes(behov: Sykepengegrunnlagsbehov): Sykepengegrunnlag? =
        transaksjoner
            .transaksjon { it.sykepengegrunnlag.finnNyesteOrNull(behov.fødselsnummer, behov.skjæringstidspunkt) }
            ?.takeIf { it.kanGjenbrukesFor(behov) }
            ?.also { loggInfo("Gjenbruker sykepengegrunnlaget", "sykepengegrunnlagId" to it.id.uuid.toString()) }

    private fun fastsettForSelvstendig(
        behov: Sykepengegrunnlagsbehov,
        søknadInternDokumentId: InternDokumentId,
    ): Sykepengegrunnlag {
        val søknad = søknader.hent(søknadInternDokumentId)
        val grunnlag =
            Sykepengegrunnlag.fastsettForSelvstendig(behov.fødselsnummer, behov.skjæringstidspunkt, behov.rettighetskategoriId, søknad, nå = Instant.now())
        transaksjoner.transaksjon { it.sykepengegrunnlag.lagre(grunnlag, inntektsmeldinger = emptyList(), aOrdningsoppslag = null) }
        return grunnlag
    }

    private fun fastsettForArbeidsgivere(behov: Sykepengegrunnlagsbehov): Sykepengegrunnlag {
        val inntektsmeldinger =
            behov.arbeidsgivere
                .mapNotNull { it.inntektsmeldingInternDokumentId }
                .takeIf { it.isNotEmpty() }
                ?.let(inntektsmeldinger::hent)
                .orEmpty()
        val aOrdningsoppslag =
            if (behov.arbeidsgivere.none { it.inntektskilde == Inntektskilde.A_ORDNINGEN }) {
                null
            } else {
                aOrdningen.hentInntekterForSykepengegrunnlag(
                    behov.fødselsnummer,
                    Arbeidsgiverinntekt.beregningsperiodeForAOrdningen(behov.skjæringstidspunkt),
                )
            }
        val inntektsmeldingPerId = inntektsmeldinger.associateBy { it.internDokumentId }
        val arbeidsgivere =
            behov.arbeidsgivere.map { arbeidsgiver ->
                arbeidsgiver.inntektsmeldingInternDokumentId
                    ?.let { Arbeidsgiverinntekt.fraInntektsmelding(inntektsmeldingPerId.getValue(it), arbeidsgiver.årsak) }
                    ?: Arbeidsgiverinntekt.fraAOrdningen(arbeidsgiver.orgnummer, checkNotNull(aOrdningsoppslag), arbeidsgiver.årsak)
            }
        val grunnlag =
            Sykepengegrunnlag.fastsett(behov.fødselsnummer, behov.skjæringstidspunkt, behov.rettighetskategoriId, arbeidsgivere, nå = Instant.now())
        transaksjoner.transaksjon { it.sykepengegrunnlag.lagre(grunnlag, inntektsmeldinger, aOrdningsoppslag) }
        return grunnlag
    }
}
