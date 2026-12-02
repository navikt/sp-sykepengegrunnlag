package no.nav.helse.sykepenger.sykepengegrunnlag.application

import no.nav.helse.sykepenger.sykepengegrunnlag.domain.AOrdningsoppslag
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Hovedkategori
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Identitetsnummer
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Inntektsmelding
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.InternDokumentId
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.RettighetskategoriId
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Søknad
import java.time.YearMonth

internal interface Rettighetskategorier {
    fun hentHovedkategori(
        rettighetskategoriId: RettighetskategoriId,
        fødselsnummer: Identitetsnummer,
    ): Hovedkategori
}

/** Gir inntektsmeldingene i samme rekkefølge som ID-ene, og feiler hvis noen mangler. */
internal interface Inntektsmeldinger {
    fun hent(internDokumentIder: List<InternDokumentId>): List<Inntektsmelding>
}

internal interface Søknader {
    fun hent(internDokumentId: InternDokumentId): Søknad
}

internal fun interface Spleis {
    fun hentSykepengegrunnlag(fødselsnummer: Identitetsnummer): List<SykepengegrunnlagFraSpleis>
}

internal interface AOrdningen {
    fun hentInntekterForSykepengegrunnlag(
        fødselsnummer: Identitetsnummer,
        måneder: ClosedRange<YearMonth>,
    ): AOrdningsoppslag
}
