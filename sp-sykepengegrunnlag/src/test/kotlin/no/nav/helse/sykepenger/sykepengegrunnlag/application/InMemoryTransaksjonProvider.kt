package no.nav.helse.sykepenger.sykepengegrunnlag.application

internal class InMemoryTransaksjonProvider(
    val repository: InMemorySykepengegrunnlagRepository = InMemorySykepengegrunnlagRepository(),
) : TransaksjonProvider {
    var erÅpen = false
        private set

    override fun <T> transaksjon(block: (SykepengegrunnlagRepository) -> T): T {
        check(!erÅpen) { "Transaksjonen er allerede åpen" }
        erÅpen = true
        try {
            return block(repository)
        } finally {
            erÅpen = false
        }
    }
}
