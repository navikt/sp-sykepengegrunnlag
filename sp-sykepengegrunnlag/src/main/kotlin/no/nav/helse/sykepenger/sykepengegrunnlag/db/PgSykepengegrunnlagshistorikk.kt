package no.nav.helse.sykepenger.sykepengegrunnlag.db

import kotliquery.sessionOf
import no.nav.helse.sykepenger.sykepengegrunnlag.api.Sykepengegrunnlagshistorikk
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Identitetsnummer
import java.time.LocalDate
import javax.sql.DataSource

internal class PgSykepengegrunnlagshistorikk(
    private val dataSource: DataSource,
) : Sykepengegrunnlagshistorikk {
    override fun finnAlle(
        fødselsnummer: Identitetsnummer,
        skjæringstidspunkt: LocalDate,
    ) = sessionOf(dataSource).use { session ->
        session.transaction { PgSykepengegrunnlagRepository(it).finnAlle(fødselsnummer, skjæringstidspunkt) }
    }
}
