package no.nav.helse.sykepenger.sykepengegrunnlag.application

import no.nav.helse.sykepenger.sykepengegrunnlag.domain.AOrdningsoppslag
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Identitetsnummer
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Inntektsmelding
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Opphav
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Sykepengegrunnlag
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Søknad
import java.time.LocalDate

internal class InMemorySykepengegrunnlagRepository : SykepengegrunnlagRepository {
    private val grunnlag = mutableListOf<Sykepengegrunnlag>()
    private val _inntektsmeldinger = mutableListOf<Inntektsmelding>()
    private val _aOrdningsoppslag = mutableListOf<AOrdningsoppslag>()
    private val _søknader = mutableListOf<Søknad>()

    val alle: List<Sykepengegrunnlag> get() = grunnlag.toList()
    val inntektsmeldinger: List<Inntektsmelding> get() = _inntektsmeldinger.toList()
    val aOrdningsoppslag: List<AOrdningsoppslag> get() = _aOrdningsoppslag.toList()
    val søknader: List<Søknad> get() = _søknader.toList()

    override fun lagre(
        grunnlag: Sykepengegrunnlag,
        inntektsmeldinger: List<Inntektsmelding>,
        aOrdningsoppslag: AOrdningsoppslag?,
    ) {
        this.grunnlag.add(grunnlag)
        _inntektsmeldinger.addAll(inntektsmeldinger)
        aOrdningsoppslag?.let(_aOrdningsoppslag::add)
    }

    override fun finnOrNull(id: Sykepengegrunnlag.Id) = grunnlag.find { it.id == id }

    override fun finnEksisterendeIder(ider: Set<Sykepengegrunnlag.Id>) = grunnlag.map { it.id }.filter { it in ider }.toSet()

    override fun lagreBackfill(
        grunnlag: Sykepengegrunnlag,
        inntektsmeldinger: List<Inntektsmelding>,
        søknad: Søknad?,
    ): Boolean {
        if (finnOrNull(grunnlag.id) != null) return false
        lagre(grunnlag, inntektsmeldinger, null)
        søknad?.let(_søknader::add)
        return true
    }

    override fun finnNyesteOrNull(
        fødselsnummer: Identitetsnummer,
        skjæringstidspunkt: LocalDate,
    ) = finnAlle(fødselsnummer, skjæringstidspunkt).firstOrNull()

    override fun finnNyesteUtenomBackfillOrNull(
        fødselsnummer: Identitetsnummer,
        skjæringstidspunkt: LocalDate,
    ) = finnAlle(fødselsnummer, skjæringstidspunkt).firstOrNull { it.opphav !in BACKFILL }

    override fun finnAlle(
        fødselsnummer: Identitetsnummer,
        skjæringstidspunkt: LocalDate,
    ) = grunnlag.filter { it.fødselsnummer == fødselsnummer && it.skjæringstidspunkt == skjæringstidspunkt }.reversed()

    private companion object {
        val BACKFILL = setOf(Opphav.BACKFILL_SPLEIS, Opphav.BACKFILL_INFOTRYGD)
    }
}
