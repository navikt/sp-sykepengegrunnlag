package no.nav.helse.sykepenger.sykepengegrunnlag.application

import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Identitetsnummer

internal class InMemoryTransaksjonProvider(
    override val sykepengegrunnlag: InMemorySykepengegrunnlagRepository = InMemorySykepengegrunnlagRepository(),
    override val outbox: InMemoryOutbox = InMemoryOutbox(),
) : TransaksjonProvider,
    Transaksjonskontekst {
    val logginnslag = mutableListOf<Logginnslag>()
    override val migreringslogg =
        Migreringslogg { fødselsnummer, antallFraSpleis, antallNye ->
            logginnslag.add(Logginnslag(fødselsnummer, antallFraSpleis, antallNye))
        }

    data class Logginnslag(
        val fødselsnummer: Identitetsnummer,
        val antallFraSpleis: Int,
        val antallNye: Int,
    )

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
