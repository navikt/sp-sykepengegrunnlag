package no.nav.helse.sykepenger.sykepengegrunnlag.application

import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Arbeidsgiverinntekt
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Identitetsnummer
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.InntektsdataFraSpleis
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Inntektskilde
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Inntektsmelding
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.InternDokumentId
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Opphav
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.PensjonsgivendeInntektFraSpleis
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.RettighetskategoriId
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Selvstendiginntekt
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Sykepengegrunnlag
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Søknad
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.finnMedId
import no.nav.sykepenger.libs.logging.loggError
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate

internal data class SykepengegrunnlagFraSpleis(
    val id: Sykepengegrunnlag.Id,
    val skjæringstidspunkt: LocalDate,
    val rettighetskategoriId: RettighetskategoriId,
    val opphav: Opphav,
    val fastsattTidspunkt: Instant,
    val arbeidsgivere: List<Arbeidsgiverinntekt>,
    val selvstendig: Selvstendig?,
    val grunnbeløp: BigDecimal,
    val seksG: BigDecimal,
    val beregningsgrunnlag: BigDecimal,
    val sykepengegrunnlag: BigDecimal,
    val er6GBegrenset: Boolean,
) {
    data class Selvstendig(
        val faktaavklartInntekt: InntektsdataFraSpleis,
        val pensjonsgivendeInntekter: List<PensjonsgivendeInntektFraSpleis>,
        val anvendtGrunnbeløp: BigDecimal,
        val beregningsgrunnlag: BigDecimal,
    )
}

internal class SykepengegrunnlagBackfill(
    private val transaksjoner: TransaksjonProvider,
    private val spleis: Spleis,
    private val inntektsmeldinger: Inntektsmeldinger,
    private val søknader: Søknader,
) {
    fun kjør(fødselsnummer: Identitetsnummer) {
        val fraSpleis = spleis.hentSykepengegrunnlag(fødselsnummer).distinctBy { it.id }
        val eksisterende = transaksjoner.transaksjon { it.sykepengegrunnlag.finnEksisterendeIder(fraSpleis.map { grunnlag -> grunnlag.id }.toSet()) }
        val nye = fraSpleis.filterNot { it.id in eksisterende }
        if (nye.isEmpty()) return

        val inntektsmeldingIder = nye.flatMap { it.arbeidsgivere }.mapNotNull { it.inntektsmeldingId() }.distinct()
        val hentedeInntektsmeldinger =
            if (inntektsmeldingIder.isEmpty()) {
                emptyList()
            } else {
                inntektsmeldinger.hent(inntektsmeldingIder)
            }
        val hentedeSøknader =
            nye
                .mapNotNull { it.selvstendig?.faktaavklartInntekt?.hendelseId }
                .distinct()
                .associateWith { søknader.hent(InternDokumentId(it.uuid)) }

        val grunnlagMedKilder =
            nye.map { grunnlag ->
                val inntektsmeldinger = grunnlag.arbeidsgivere.mapNotNull { it.inntektsmeldingId()?.let(hentedeInntektsmeldinger::finnMedId) }
                val arbeidsgivere =
                    grunnlag.arbeidsgivere.map { arbeidsgiver ->
                        val dokument = arbeidsgiver.inntektsmeldingId()?.let(hentedeInntektsmeldinger::finnMedId)
                        arbeidsgiver.copy(inntektsmeldingInternDokumentId = dokument?.internDokumentId, inntektsmeldingHentet = dokument?.hentet)
                    }
                val (selvstendig, søknad) =
                    grunnlag.selvstendig?.let {
                        val søknad = hentedeSøknader.getValue(it.faktaavklartInntekt.hendelseId)
                        if (!søknad.harSammePensjonsgivendeInntekterSom(it.pensjonsgivendeInntekter)) {
                            loggError(
                                "Pensjonsgivende inntekt fra Spleis er ulik summen i søknaden under backfill",
                                "identitetsnummer" to fødselsnummer.verdi,
                                "sykepengegrunnlagId" to grunnlag.id.uuid.toString(),
                                "søknadInternDokumentId" to søknad.internDokumentId.uuid.toString(),
                                "pensjonsgivendeInntekterFraSøknad" to søknad.pensjonsgivendeInntekter.joinToString { inntekt -> "${inntekt.år}: ${inntekt.sum}" },
                                "pensjonsgivendeInntekterFraSpleis" to it.pensjonsgivendeInntekter.joinToString { inntekt -> "${inntekt.år}: ${inntekt.beløp.toPlainString()}" },
                            )
                        }
                        Selvstendiginntekt.fraSpleis(
                            søknad = søknad,
                            anvendtGrunnbeløp = it.anvendtGrunnbeløp,
                            beregningsgrunnlag = it.beregningsgrunnlag,
                        ) to søknad
                    } ?: (null to null)
                GrunnlagMedKilder(
                    grunnlag =
                        Sykepengegrunnlag.fraSpleis(
                            id = grunnlag.id,
                            fødselsnummer = fødselsnummer,
                            skjæringstidspunkt = grunnlag.skjæringstidspunkt,
                            rettighetskategoriId = grunnlag.rettighetskategoriId,
                            opphav = grunnlag.opphav,
                            arbeidsgivere = arbeidsgivere,
                            selvstendig = selvstendig,
                            grunnbeløp = grunnlag.grunnbeløp,
                            seksG = grunnlag.seksG,
                            beregningsgrunnlag = grunnlag.beregningsgrunnlag,
                            sykepengegrunnlag = grunnlag.sykepengegrunnlag,
                            er6GBegrenset = grunnlag.er6GBegrenset,
                            fastsattTidspunkt = grunnlag.fastsattTidspunkt,
                        ),
                    inntektsmeldinger = inntektsmeldinger,
                    søknad = søknad,
                )
            }
        transaksjoner.transaksjon { tx ->
            val antallNye = grunnlagMedKilder.count { (grunnlag, inntektsmeldinger, søknad) -> tx.sykepengegrunnlag.lagreBackfill(grunnlag, inntektsmeldinger, søknad) }
            if (antallNye > 0) tx.migreringslogg.loggfør(fødselsnummer, fraSpleis.size, antallNye)
        }
    }

    private fun Arbeidsgiverinntekt.inntektsmeldingId(): InternDokumentId? = if (inntektskilde == Inntektskilde.INNTEKTSMELDING) InternDokumentId(requireNotNull(faktaavklartInntekt).hendelseId.uuid) else null

    private fun Søknad.harSammePensjonsgivendeInntekterSom(fraSpleis: List<PensjonsgivendeInntektFraSpleis>): Boolean {
        val fraSøknaden = pensjonsgivendeInntekter.associate { it.år to it.sum.toBigDecimal() }
        return fraSøknaden.size == fraSpleis.size && fraSpleis.all { fraSøknaden[it.år]?.compareTo(it.beløp) == 0 }
    }

    private data class GrunnlagMedKilder(
        val grunnlag: Sykepengegrunnlag,
        val inntektsmeldinger: List<Inntektsmelding>,
        val søknad: Søknad?,
    )
}

internal class Sykepengegrunnlagsoppslag(
    private val transaksjoner: TransaksjonProvider,
    private val backfill: SykepengegrunnlagBackfill,
) {
    fun finn(
        fødselsnummer: Identitetsnummer,
        id: Sykepengegrunnlag.Id,
    ): Sykepengegrunnlag? {
        fun lokalt() = transaksjoner.transaksjon { it.sykepengegrunnlag.finnOrNull(id) }
        val kjentGrunnlag = lokalt()
        if (kjentGrunnlag != null) return kjentGrunnlag.takeIf { it.fødselsnummer == fødselsnummer }
        backfill.kjør(fødselsnummer)
        return lokalt()?.takeIf { it.fødselsnummer == fødselsnummer }
    }
}
