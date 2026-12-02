package no.nav.helse.sykepenger.sykepengegrunnlag.kafka

import com.github.navikt.tbd_libs.rapids_and_rivers.test_support.TestRapid
import no.nav.helse.sykepenger.sykepengegrunnlag.TestDatabase
import no.nav.helse.sykepenger.sykepengegrunnlag.application.Spleis
import no.nav.helse.sykepenger.sykepengegrunnlag.client.inntektskomponenten.FakeInntektskomponenten
import no.nav.helse.sykepenger.sykepengegrunnlag.client.rettighetskategori.FakeRettighetskategori
import no.nav.helse.sykepenger.sykepengegrunnlag.client.spedisjon.FakeSpedisjon
import no.nav.helse.sykepenger.sykepengegrunnlag.client.spleis.FakeSpleis
import no.nav.helse.sykepenger.sykepengegrunnlag.db.PgTransaksjonProvider
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Opphav
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Sykepengegrunnlag
import no.nav.helse.sykepenger.sykepengegrunnlag.registrerRivers
import no.nav.sykepenger.libs.testing.testdata.lagIdentitetsnummer
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertNull

internal class PersonAvstemmingRiverTest {
    private val fødselsnummer = lagIdentitetsnummer()
    private val spleis = FakeSpleis()
    private val transaksjoner = PgTransaksjonProvider(TestDatabase.dataSource)

    @BeforeEach
    fun tømDatabasen() = TestDatabase.tøm()

    @Test
    fun `personavstemming lagrer grunnlag fra Spleis`() {
        val id = Sykepengegrunnlag.Id(spleis.lagInfotrygdgrunnlag(fødselsnummer))

        lagRapid(spleis.client).sendTestMessage(lagAvstemming(), fødselsnummer)

        assertEquals(Opphav.BACKFILL_INFOTRYGD, transaksjoner.transaksjon { it.sykepengegrunnlag.finnOrNull(id) }?.opphav)
    }

    @Test
    fun `personavstemming lagrer ingenting når backfill er av`() {
        val id = Sykepengegrunnlag.Id(spleis.lagInfotrygdgrunnlag(fødselsnummer))

        lagRapid(null).sendTestMessage(lagAvstemming(), fødselsnummer)

        assertNull(transaksjoner.transaksjon { it.sykepengegrunnlag.finnOrNull(id) })
    }

    private fun lagRapid(spleis: Spleis?) =
        TestRapid().apply {
            registrerRivers(TestDatabase.dataSource, FakeSpedisjon().client, FakeRettighetskategori().client, FakeInntektskomponenten().client, spleis)
        }

    private fun lagAvstemming() = """{"@event_name":"person_avstemming","@id":"${UUID.randomUUID()}","fødselsnummer":"$fødselsnummer"}"""
}
