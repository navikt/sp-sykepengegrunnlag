package no.nav.helse.sykepenger.sykepengegrunnlag.db

import kotliquery.TransactionalSession
import kotliquery.sessionOf
import no.nav.helse.sykepenger.sykepengegrunnlag.application.TransaksjonProvider
import no.nav.helse.sykepenger.sykepengegrunnlag.application.Transaksjonskontekst
import javax.sql.DataSource

internal class PgTransaksjonProvider(
    private val dataSource: DataSource,
) : TransaksjonProvider {
    override fun <T> transaksjon(block: (Transaksjonskontekst) -> T): T =
        sessionOf(dataSource).use { session ->
            session.transaction { tx -> block(PgTransaksjonskontekst(tx)) }
        }
}

private class PgTransaksjonskontekst(
    session: TransactionalSession,
) : Transaksjonskontekst {
    override val sykepengegrunnlag = PgSykepengegrunnlagRepository(session)
    override val outbox = PgOutbox(session)
}
