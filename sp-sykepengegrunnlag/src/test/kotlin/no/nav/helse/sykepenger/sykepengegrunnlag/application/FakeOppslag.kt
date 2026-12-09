package no.nav.helse.sykepenger.sykepengegrunnlag.application

import no.nav.helse.sykepenger.sykepengegrunnlag.domain.AOrdningsinntekt
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.AOrdningsoppslag
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Hovedkategori
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Identitetsnummer
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Inntektsmelding
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.InternDokumentId
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.RettighetskategoriId
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Søknad
import java.time.Instant
import java.time.YearMonth
import java.util.UUID

/** Felles for de falske oppslagene: teller kallene, kan feile, og feiler hvis de kalles mens en databasetransaksjon er åpen. */
internal abstract class FakeOppslag(
    private val transaksjoner: InMemoryTransaksjonProvider,
) {
    private var feiler = false
    var antallOppslag = 0
        private set

    fun feiler() {
        feiler = true
    }

    protected fun <T> oppslag(block: () -> T): T {
        check(!transaksjoner.erÅpen) { "Oppslag mens databasetransaksjonen er åpen" }
        antallOppslag++
        check(!feiler) { "Oppslaget feilet" }
        return block()
    }
}

internal class FakeRettighetskategorier(
    transaksjoner: InMemoryTransaksjonProvider,
) : FakeOppslag(transaksjoner),
    Rettighetskategorier {
    private val hovedkategorier = mutableMapOf<RettighetskategoriId, Hovedkategori>()

    fun lagRettighetskategori(hovedkategori: Hovedkategori = Hovedkategori.ARBEIDSTAKER) = RettighetskategoriId(UUID.randomUUID()).also { hovedkategorier[it] = hovedkategori }

    override fun hentHovedkategori(
        rettighetskategoriId: RettighetskategoriId,
        fødselsnummer: Identitetsnummer,
    ) = oppslag { hovedkategorier.getValue(rettighetskategoriId) }
}

internal class FakeInntektsmeldinger(
    transaksjoner: InMemoryTransaksjonProvider,
) : FakeOppslag(transaksjoner),
    Inntektsmeldinger {
    private val inntektsmeldinger = mutableMapOf<InternDokumentId, Inntektsmelding>()

    fun leggTil(inntektsmelding: Inntektsmelding) {
        inntektsmeldinger[inntektsmelding.internDokumentId] = inntektsmelding
    }

    /** Inntektsmeldingen kan da hentes med alias-ID-en, men har fortsatt hoved-ID-en, slik som i Spedisjon. */
    fun lagAlias(inntektsmelding: Inntektsmelding): InternDokumentId {
        val alias = InternDokumentId(UUID.randomUUID())
        val medAlias = inntektsmeldinger.getValue(inntektsmelding.internDokumentId).let { it.copy(aliaser = it.aliaser + alias) }
        (medAlias.aliaser + medAlias.internDokumentId).forEach { inntektsmeldinger[it] = medAlias }
        return alias
    }

    override fun hent(internDokumentIder: List<InternDokumentId>) = oppslag { internDokumentIder.map(inntektsmeldinger::getValue) }
}

internal class FakeSøknader(
    transaksjoner: InMemoryTransaksjonProvider,
) : FakeOppslag(transaksjoner),
    Søknader {
    private val søknader = mutableMapOf<InternDokumentId, Søknad>()

    fun leggTil(søknad: Søknad) {
        søknader[søknad.internDokumentId] = søknad
    }

    override fun hent(internDokumentId: InternDokumentId) = oppslag { søknader.getValue(internDokumentId) }
}

internal class FakeAOrdningen(
    transaksjoner: InMemoryTransaksjonProvider,
) : FakeOppslag(transaksjoner),
    AOrdningen {
    private val inntekter = mutableListOf<AOrdningsinntekt>()

    fun leggTil(inntekt: AOrdningsinntekt) {
        inntekter.add(inntekt)
    }

    override fun hentInntekterForSykepengegrunnlag(
        fødselsnummer: Identitetsnummer,
        måneder: ClosedRange<YearMonth>,
    ) = oppslag {
        AOrdningsoppslag(
            id = AOrdningsoppslag.Id(UUID.randomUUID()),
            måneder = måneder,
            ainntektsfilter = "8-28Sykepenger",
            inntekter = inntekter.toList(),
            svar = "{}",
            hentet = Instant.now(),
        )
    }
}
