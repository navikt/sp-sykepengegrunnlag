package no.nav.helse.sykepenger.sykepengegrunnlag.application

import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Identitetsnummer
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Opphav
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
) {
    fun endre(
        fødselsnummer: Identitetsnummer,
        skjæringstidspunkt: LocalDate,
        opphav: Opphav,
        endring: (forrige: Sykepengegrunnlag) -> Sykepengegrunnlag?,
    ): Endringsutfall {
        val utfall =
            transaksjoner.transaksjon { repository ->
                val forrige = repository.finnNyesteOrNull(fødselsnummer, skjæringstidspunkt) ?: return@transaksjon Endringsutfall.IngenGrunnlag(opphav)
                val nytt = endring(forrige) ?: return@transaksjon Endringsutfall.IngenEndring(forrige)
                repository.lagre(nytt, inntektsmeldinger = emptyList(), aOrdningsoppslag = null)
                Endringsutfall.NyttGrunnlag(nytt)
            }
        when (utfall) {
            is Endringsutfall.IngenGrunnlag ->
                loggInfo(
                    "Ignorerer endring av sykepengegrunnlaget fordi det ikke finnes noe grunnlag for skjæringstidspunktet",
                    "opphav" to opphav.iMeldinger,
                    "skjæringstidspunkt" to skjæringstidspunkt.toString(),
                )
            is Endringsutfall.IngenEndring ->
                loggInfo(
                    "Endringen gir ikke noe nytt sykepengegrunnlag",
                    "opphav" to opphav.iMeldinger,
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
        return utfall
    }
}

internal sealed interface Endringsutfall {
    data class IngenGrunnlag(
        val opphav: Opphav,
    ) : Endringsutfall

    data class IngenEndring(
        val forrige: Sykepengegrunnlag,
    ) : Endringsutfall

    data class NyttGrunnlag(
        val grunnlag: Sykepengegrunnlag,
    ) : Endringsutfall
}
