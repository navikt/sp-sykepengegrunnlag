package no.nav.helse.sykepenger.sykepengegrunnlag.application

internal class InMemoryTransaksjonProvider(
    override val sykepengegrunnlag: InMemorySykepengegrunnlagRepository = InMemorySykepengegrunnlagRepository(),
    override val outbox: InMemoryOutbox = InMemoryOutbox(),
) : TransaksjonProvider,
    Transaksjonskontekst {
    var erÅpen = false
        private set

    override fun <T> transaksjon(block: (Transaksjonskontekst) -> T): T {
        check(!erÅpen) { "Transaksjonen er allerede åpen" }
        erÅpen = true
        try {
            return block(this)
        } finally {
            erÅpen = false
        }
    }
}
