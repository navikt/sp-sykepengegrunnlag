package no.nav.helse.sykepenger.sykepengegrunnlag.application

internal interface TransaksjonProvider {
    fun <T> transaksjon(block: (SykepengegrunnlagRepository) -> T): T
}
