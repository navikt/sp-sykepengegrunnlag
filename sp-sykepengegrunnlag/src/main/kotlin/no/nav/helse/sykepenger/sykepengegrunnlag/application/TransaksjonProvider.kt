package no.nav.helse.sykepenger.sykepengegrunnlag.application

internal interface TransaksjonProvider {
    fun <T> transaksjon(block: (Transaksjonskontekst) -> T): T
}

internal interface Transaksjonskontekst {
    val sykepengegrunnlag: SykepengegrunnlagRepository
    val outbox: Outbox
}
