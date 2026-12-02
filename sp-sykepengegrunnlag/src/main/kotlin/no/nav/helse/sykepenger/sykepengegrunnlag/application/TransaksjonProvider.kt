package no.nav.helse.sykepenger.sykepengegrunnlag.application

import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Identitetsnummer

internal interface TransaksjonProvider {
    fun <T> transaksjon(block: (Transaksjonskontekst) -> T): T
}

internal interface Transaksjonskontekst {
    val sykepengegrunnlag: SykepengegrunnlagRepository
    val outbox: Outbox
    val migreringslogg: Migreringslogg
}

internal fun interface Migreringslogg {
    fun loggfør(
        fødselsnummer: Identitetsnummer,
        antallFraSpleis: Int,
        antallNye: Int,
    )
}
