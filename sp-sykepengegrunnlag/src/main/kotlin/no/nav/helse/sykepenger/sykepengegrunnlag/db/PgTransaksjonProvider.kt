package no.nav.helse.sykepenger.sykepengegrunnlag.db

import kotliquery.sessionOf
import no.nav.helse.sykepenger.sykepengegrunnlag.application.SykepengegrunnlagRepository
import no.nav.helse.sykepenger.sykepengegrunnlag.application.TransaksjonProvider
import javax.sql.DataSource

internal class PgTransaksjonProvider(
    private val dataSource: DataSource,
) : TransaksjonProvider {
    override fun <T> transaksjon(block: (SykepengegrunnlagRepository) -> T): T =
        sessionOf(dataSource).use { session ->
            session.transaction { tx -> block(PgSykepengegrunnlagRepository(tx)) }
        }
}
