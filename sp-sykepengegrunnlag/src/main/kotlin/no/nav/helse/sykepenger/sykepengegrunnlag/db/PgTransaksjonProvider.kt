package no.nav.helse.sykepenger.sykepengegrunnlag.db

import kotliquery.TransactionalSession
import kotliquery.queryOf
import kotliquery.sessionOf
import no.nav.helse.sykepenger.sykepengegrunnlag.application.Migreringslogg
import no.nav.helse.sykepenger.sykepengegrunnlag.application.TransaksjonProvider
import no.nav.helse.sykepenger.sykepengegrunnlag.application.Transaksjonskontekst
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Identitetsnummer
import org.intellij.lang.annotations.Language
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
    override val migreringslogg = PgMigreringslogg(session)
}

private class PgMigreringslogg(
    private val tx: TransactionalSession,
) : Migreringslogg {
    override fun loggfør(
        fødselsnummer: Identitetsnummer,
        antallFraSpleis: Int,
        antallNye: Int,
    ) {
        @Language("PostgreSQL")
        val sql =
            """
            INSERT INTO migreringslogg (fødselsnummer, antall_fra_spleis, antall_nye)
            VALUES (:fodselsnummer, :antallFraSpleis, :antallNye)
            """
        tx.run(
            queryOf(
                sql,
                mapOf(
                    "fodselsnummer" to fødselsnummer.verdi,
                    "antallFraSpleis" to antallFraSpleis,
                    "antallNye" to antallNye,
                ),
            ).asUpdate,
        )
    }
}
