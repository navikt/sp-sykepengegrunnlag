package no.nav.helse.sykepenger.sykepengegrunnlag.application

import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Identitetsnummer
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Inntektsmelding
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.InternDokumentId
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Opphav
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Organisasjonsnummer
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Sykepengegrunnlag
import no.nav.sykepenger.libs.logging.loggInfo
import java.time.LocalDate

/**
 * Endringer i grunnlaget etter vilkårsprøvingen går gjennom sp-sykepengegrunnlag (ADR 0020). Endringer for skjæringstidspunkter uten
 * grunnlag, for eksempel fra før skyggedriften, ignoreres i stedet for å feile. Gir endringen ikke noe nytt grunnlag, for eksempel
 * fordi inntekten er den samme som før, lagres ingenting.
 */
internal class Sykepengegrunnlagsendring(
    private val transaksjoner: TransaksjonProvider,
    private val inntektsmeldinger: Inntektsmeldinger,
) {
    /**
     * Inntektsmeldingen hentes fra Spedisjon utenfor databasetransaksjonen, og bare når det finnes et grunnlag å endre. Endringer for
     * grunnlag fra før skyggedriften gir da ingen kall til Spedisjon.
     */
    fun korrigerInntektsmelding(
        fødselsnummer: Identitetsnummer,
        skjæringstidspunkt: LocalDate,
        orgnummer: Organisasjonsnummer,
        inntektsmeldingInternDokumentId: InternDokumentId,
    ): Endringsutfall {
        val opphav = Opphav.KORRIGERT_INNTEKTSMELDING
        if (transaksjoner.transaksjon { it.finnNyesteOrNull(fødselsnummer, skjæringstidspunkt) } == null) {
            return Endringsutfall.IngenGrunnlag(opphav).also { logg(it, skjæringstidspunkt) }
        }
        val inntektsmelding = inntektsmeldinger.hent(listOf(inntektsmeldingInternDokumentId)).single()
        check(inntektsmelding.orgnummer == orgnummer) { "Inntektsmeldingen gjelder en annen arbeidsgiver enn eventen" }
        return endre(fødselsnummer, skjæringstidspunkt, opphav, listOf(inntektsmelding)) { it.korrigerInntektsmelding(inntektsmelding) }
    }

    fun endre(
        fødselsnummer: Identitetsnummer,
        skjæringstidspunkt: LocalDate,
        opphav: Opphav,
        inntektsmeldinger: List<Inntektsmelding> = emptyList(),
        endring: (forrige: Sykepengegrunnlag) -> Sykepengegrunnlag?,
    ): Endringsutfall {
        val utfall =
            transaksjoner.transaksjon { repository ->
                val forrige = repository.finnNyesteOrNull(fødselsnummer, skjæringstidspunkt) ?: return@transaksjon Endringsutfall.IngenGrunnlag(opphav)
                val nytt = endring(forrige) ?: return@transaksjon Endringsutfall.IngenEndring(opphav, forrige)
                repository.lagre(nytt, inntektsmeldinger, aOrdningsoppslag = null)
                Endringsutfall.NyttGrunnlag(nytt)
            }
        logg(utfall, skjæringstidspunkt)
        return utfall
    }

    private fun logg(
        utfall: Endringsutfall,
        skjæringstidspunkt: LocalDate,
    ) {
        when (utfall) {
            is Endringsutfall.IngenGrunnlag ->
                loggInfo(
                    "Ignorerer endring av sykepengegrunnlaget fordi det ikke finnes noe grunnlag for skjæringstidspunktet",
                    "opphav" to utfall.opphav.iMeldinger,
                    "skjæringstidspunkt" to skjæringstidspunkt.toString(),
                )
            is Endringsutfall.IngenEndring ->
                loggInfo(
                    "Endringen gir ikke noe nytt sykepengegrunnlag",
                    "opphav" to utfall.opphav.iMeldinger,
                    "sykepengegrunnlagId" to
                        utfall.forrige.id.uuid
                            .toString(),
                    "skjæringstidspunkt" to skjæringstidspunkt.toString(),
                )
            is Endringsutfall.NyttGrunnlag ->
                loggInfo(
                    "Lagret nytt sykepengegrunnlag fra endring",
                    "opphav" to utfall.grunnlag.opphav.iMeldinger,
                    "sykepengegrunnlagId" to
                        utfall.grunnlag.id.uuid
                            .toString(),
                    "skjæringstidspunkt" to skjæringstidspunkt.toString(),
                )
        }
    }
}

internal sealed interface Endringsutfall {
    data class IngenGrunnlag(
        val opphav: Opphav,
    ) : Endringsutfall

    data class IngenEndring(
        val opphav: Opphav,
        val forrige: Sykepengegrunnlag,
    ) : Endringsutfall

    data class NyttGrunnlag(
        val grunnlag: Sykepengegrunnlag,
    ) : Endringsutfall
}
