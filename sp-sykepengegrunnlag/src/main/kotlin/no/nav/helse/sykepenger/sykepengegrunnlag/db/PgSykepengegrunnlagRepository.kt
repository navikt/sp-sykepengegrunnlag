package no.nav.helse.sykepenger.sykepengegrunnlag.db

import kotliquery.Row
import kotliquery.TransactionalSession
import kotliquery.queryOf
import no.nav.helse.sykepenger.sykepengegrunnlag.application.SykepengegrunnlagRepository
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.AOrdningsoppslag
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Arbeidsgiverinntekt
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Arbeidsgiverårsak
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.HendelseId
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Identitetsnummer
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.InntektsdataFraSpleis
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Inntektskilde
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Inntektsmelding
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.InternDokumentId
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Lovreferanse
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Opphav
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Organisasjonsnummer
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.OverstyringId
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.OverstyrtInntekt
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.PensjonsgivendeInntekt
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.RettighetskategoriId
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Selvstendiginntekt
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Skatteopplysning
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Skjønnsfastsatt
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.SkjønnsfastsettelseId
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Sykepengegrunnlag
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Søknad
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.SøknadId
import org.intellij.lang.annotations.Language
import tools.jackson.module.kotlin.jacksonObjectMapper
import tools.jackson.module.kotlin.readValue
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID

internal class PgSykepengegrunnlagRepository(
    private val tx: TransactionalSession,
) : SykepengegrunnlagRepository {
    override fun lagre(
        grunnlag: Sykepengegrunnlag,
        inntektsmeldinger: List<Inntektsmelding>,
        aOrdningsoppslag: AOrdningsoppslag?,
    ) {
        inntektsmeldinger.forEach { lagreInntektsmelding(grunnlag.fødselsnummer, it) }
        aOrdningsoppslag?.let { lagreAOrdningsoppslag(grunnlag.fødselsnummer, it) }
        grunnlag.selvstendig?.let { lagreSøknad(grunnlag.fødselsnummer, it.søknad) }
        lagreGrunnlag(grunnlag)
    }

    override fun finnEksisterendeIder(ider: Set<Sykepengegrunnlag.Id>): Set<Sykepengegrunnlag.Id> {
        if (ider.isEmpty()) return emptySet()

        @Language("PostgreSQL")
        val sql = "SELECT id FROM sykepengegrunnlag WHERE id = ANY(CAST(:ider AS uuid[]))"
        val idListe = ider.joinToString(prefix = "{", postfix = "}") { it.uuid.toString() }
        return tx.run(queryOf(sql, mapOf("ider" to idListe)).map { Sykepengegrunnlag.Id(it.uuid("id")) }.asList).toSet()
    }

    override fun lagreBackfill(
        grunnlag: Sykepengegrunnlag,
        inntektsmeldinger: List<Inntektsmelding>,
        søknad: Søknad?,
    ): Boolean {
        require(søknad?.internDokumentId == grunnlag.selvstendig?.søknad?.internDokumentId) { "Søknaden må samsvare med grunnlaget fra backfill" }
        if (!lagreGrunnlagHvisNy(grunnlag)) return false
        inntektsmeldinger.forEach { lagreInntektsmelding(grunnlag.fødselsnummer, it) }
        søknad?.let { lagreSøknad(grunnlag.fødselsnummer, it) }
        return true
    }

    override fun finnOrNull(id: Sykepengegrunnlag.Id): Sykepengegrunnlag? {
        @Language("PostgreSQL")
        val sql =
            """
            SELECT id, fødselsnummer, skjæringstidspunkt, rettighetskategori_id, opphav, fastsatt_tidspunkt, data
            FROM sykepengegrunnlag
            WHERE id = :id
            """
        return tx.run(queryOf(sql, mapOf("id" to id.uuid)).map { it.tilSykepengegrunnlag() }.asSingle)
    }

    override fun finnNyesteOrNull(
        fødselsnummer: Identitetsnummer,
        skjæringstidspunkt: LocalDate,
    ): Sykepengegrunnlag? {
        @Language("PostgreSQL")
        val sql =
            """
            SELECT id, fødselsnummer, skjæringstidspunkt, rettighetskategori_id, opphav, fastsatt_tidspunkt, data
            FROM sykepengegrunnlag
            WHERE fødselsnummer = :fodselsnummer
              AND skjæringstidspunkt = :skjaeringstidspunkt
            ORDER BY fastsatt_tidspunkt DESC, opprettet DESC
            LIMIT 1
            """
        return tx.run(
            queryOf(
                sql,
                mapOf(
                    "fodselsnummer" to fødselsnummer.verdi,
                    "skjaeringstidspunkt" to skjæringstidspunkt,
                ),
            ).map { it.tilSykepengegrunnlag() }.asSingle,
        )
    }

    override fun finnNyesteUtenomBackfillOrNull(
        fødselsnummer: Identitetsnummer,
        skjæringstidspunkt: LocalDate,
    ): Sykepengegrunnlag? {
        @Language("PostgreSQL")
        val sql =
            """
            SELECT id, fødselsnummer, skjæringstidspunkt, rettighetskategori_id, opphav, fastsatt_tidspunkt, data
            FROM sykepengegrunnlag
            WHERE fødselsnummer = :fodselsnummer
              AND skjæringstidspunkt = :skjaeringstidspunkt
              AND opphav NOT IN (:backfillSpleis, :backfillInfotrygd)
            ORDER BY fastsatt_tidspunkt DESC, opprettet DESC
            LIMIT 1
            """
        return tx.run(
            queryOf(
                sql,
                mapOf(
                    "fodselsnummer" to fødselsnummer.verdi,
                    "skjaeringstidspunkt" to skjæringstidspunkt,
                    "backfillSpleis" to Opphav.BACKFILL_SPLEIS.name,
                    "backfillInfotrygd" to Opphav.BACKFILL_INFOTRYGD.name,
                ),
            ).map { it.tilSykepengegrunnlag() }.asSingle,
        )
    }

    override fun finnAlle(
        fødselsnummer: Identitetsnummer,
        skjæringstidspunkt: LocalDate,
    ): List<Sykepengegrunnlag> {
        @Language("PostgreSQL")
        val sql =
            """
            SELECT id, fødselsnummer, skjæringstidspunkt, rettighetskategori_id, opphav, fastsatt_tidspunkt, data
            FROM sykepengegrunnlag
            WHERE fødselsnummer = :fodselsnummer
              AND skjæringstidspunkt = :skjaeringstidspunkt
            ORDER BY fastsatt_tidspunkt DESC, opprettet DESC
            """
        return tx.run(
            queryOf(
                sql,
                mapOf(
                    "fodselsnummer" to fødselsnummer.verdi,
                    "skjaeringstidspunkt" to skjæringstidspunkt,
                ),
            ).map { it.tilSykepengegrunnlag() }.asList,
        )
    }

    private fun Row.tilSykepengegrunnlag(): Sykepengegrunnlag {
        val data = objectMapper.readValue<SykepengegrunnlagDto>(string("data"))
        return Sykepengegrunnlag.fraLagring(
            id = Sykepengegrunnlag.Id(uuid("id")),
            fødselsnummer = Identitetsnummer.fraString(string("fødselsnummer")),
            skjæringstidspunkt = localDate("skjæringstidspunkt"),
            rettighetskategoriId = RettighetskategoriId(uuid("rettighetskategori_id")),
            opphav = Opphav.valueOf(string("opphav")),
            arbeidsgivere = data.arbeidsgivere.map { it.tilArbeidsgiverinntekt() },
            selvstendig = data.selvstendig?.tilSelvstendiginntekt(data),
            grunnbeløp = data.grunnbeløp,
            seksG = data.seksG,
            beregningsgrunnlag = data.beregningsgrunnlag,
            sykepengegrunnlag = data.sykepengegrunnlag,
            er6GBegrenset = data.er6GBegrenset,
            lovreferanser = data.lovreferanser.map { it.tilLovreferanse() },
            fastsattTidspunkt = instant("fastsatt_tidspunkt"),
        )
    }

    private fun ArbeidsgiverinntektDto.tilArbeidsgiverinntekt() =
        Arbeidsgiverinntekt(
            orgnummer = Organisasjonsnummer.fraString(orgnummer),
            inntektskilde = Inntektskilde.valueOf(inntektskilde),
            inntektsmeldingInternDokumentId = inntektsmeldingInternDokumentId?.let(::InternDokumentId),
            inntektsmeldingHentet = inntektsmeldingHentet,
            skatteopplysninger =
                skatteopplysninger.map {
                    Skatteopplysning(
                        måned = it.måned,
                        beløp = it.beløp,
                        type = Skatteopplysning.Inntekttype.valueOf(it.type),
                        fordel = it.fordel,
                        beskrivelse = it.beskrivelse,
                        hendelseId = it.hendelseId?.let(::HendelseId),
                        tidsstempel = it.tidsstempel,
                    )
                },
            aOrdningsoppslagId = aOrdningsoppslagId?.let { AOrdningsoppslag.Id(it) },
            aOrdningenHentet = aOrdningenHentet,
            omregnetÅrsinntekt = omregnetÅrsinntekt,
            overstyrtInntekt =
                overstyrtInntekt?.let {
                    OverstyrtInntekt(OverstyringId(it.overstyringId), it.beløp, it.dato, it.tidsstempel)
                },
            skjønnsfastsatt =
                skjønnsfastsatt?.let {
                    Skjønnsfastsatt(SkjønnsfastsettelseId(it.skjønnsfastsettelseId), it.beløp, it.dato, it.tidsstempel)
                },
            deaktivert = deaktivert,
            faktaavklartInntekt = faktaavklartInntekt?.tilInntektsdataFraSpleis(),
            årsak = arbeidsgiverårsak?.let(Arbeidsgiverårsak::valueOf),
            omregnetÅrsinntektFraSpleis = omregnetÅrsinntektFraSpleis,
        )

    private fun InntektsdataFraSpleisDto.tilInntektsdataFraSpleis() =
        InntektsdataFraSpleis(
            hendelseId = HendelseId(hendelseId),
            dato = dato,
            beløp = beløp.tilDesimal(),
            tidsstempel = tidsstempel,
        )

    private fun SelvstendiginntektDto.tilSelvstendiginntekt(grunnlag: SykepengegrunnlagDto) =
        Selvstendiginntekt.fraLagring(
            søknad = hentSøknad(this),
            anvendtGrunnbeløp = anvendtGrunnbeløp ?: grunnlag.grunnbeløp,
            årsinntekter = pensjonsgivendeInntekter.map { Selvstendiginntekt.Årsinntekt(år = it.inntektsår, beløp = it.beløp, gjennomsnittligG = it.gjennomsnittligG) },
            fastsattÅrsinntekt = fastsattÅrsinntekt,
            beregningsgrunnlag = beregningsgrunnlag ?: grunnlag.beregningsgrunnlag,
        )

    private fun LovreferanseDto.tilLovreferanse() =
        Lovreferanse(
            lov = lov,
            paragraf = paragraf,
            avsnitt = avsnitt,
            setning = setning,
            bokstav = bokstav,
            iKraftFra = iKraftFra,
            utfall = utfall,
        )

    private fun hentSøknad(selvstendig: SelvstendiginntektDto): Søknad {
        val internDokumentId = InternDokumentId(selvstendig.søknadInternDokumentId)

        @Language("PostgreSQL")
        val søknadSql = "SELECT søknad_id FROM soknad WHERE søknad_intern_dokument_id = :soknadInternDokumentId"

        @Language("PostgreSQL")
        val inntektSql =
            """
            SELECT år, er_ferdig_lignet, lønnsinntekt, lønnsinntekt_bare_pensjonsdel, næringsinntekt,
                   næringsinntekt_fra_fiske_fangst_eller_familiebarnehage
            FROM pensjonsgivende_inntekt
            WHERE søknad_intern_dokument_id = :soknadInternDokumentId
            ORDER BY år
            """
        val parametere = mapOf("soknadInternDokumentId" to internDokumentId.uuid)
        val søknadId =
            checkNotNull(tx.run(queryOf(søknadSql, parametere).map { SøknadId(it.uuid("søknad_id")) }.asSingle)) {
                "Fant ikke søknaden sykepengegrunnlaget bygger på"
            }
        val pensjonsgivendeInntekter =
            tx
                .run(
                    queryOf(inntektSql, parametere)
                        .map { row ->
                            PensjonsgivendeInntekt(
                                år = row.int("år"),
                                erFerdigLignet = row.boolean("er_ferdig_lignet"),
                                lønnsinntekt = row.bigDecimal("lønnsinntekt").intValueExact(),
                                lønnsinntektBarePensjonsdel = row.bigDecimal("lønnsinntekt_bare_pensjonsdel").intValueExact(),
                                næringsinntekt = row.bigDecimal("næringsinntekt").intValueExact(),
                                næringsinntektFraFiskeFangstEllerFamiliebarnehage = row.bigDecimal("næringsinntekt_fra_fiske_fangst_eller_familiebarnehage").intValueExact(),
                            )
                        }.asList,
                )
        return Søknad(
            internDokumentId = internDokumentId,
            søknadId = søknadId,
            pensjonsgivendeInntekter = pensjonsgivendeInntekter,
            hentet = selvstendig.søknadHentet,
        )
    }

    private fun lagreInntektsmelding(
        fødselsnummer: Identitetsnummer,
        inntektsmelding: Inntektsmelding,
    ) {
        @Language("PostgreSQL")
        val sql =
            """
            INSERT INTO inntektsmelding (intern_dokument_id, inntektsmelding_id, fødselsnummer, orgnummer, beregnet_inntekt, mottatt_dato)
            VALUES (:internDokumentId, :inntektsmeldingId, :fodselsnummer, :orgnummer, :beregnetInntekt, :mottattDato)
            ON CONFLICT (intern_dokument_id) DO NOTHING
            """
        tx.run(
            queryOf(
                sql,
                mapOf(
                    "internDokumentId" to inntektsmelding.internDokumentId.uuid,
                    "inntektsmeldingId" to inntektsmelding.inntektsmeldingId.uuid,
                    "fodselsnummer" to fødselsnummer.verdi,
                    "orgnummer" to inntektsmelding.orgnummer.verdi,
                    "beregnetInntekt" to inntektsmelding.beregnetInntektMånedlig.tilDesimal(),
                    "mottattDato" to inntektsmelding.mottattDato,
                ),
            ).asUpdate,
        )
    }

    private fun lagreAOrdningsoppslag(
        fødselsnummer: Identitetsnummer,
        oppslag: AOrdningsoppslag,
    ) {
        @Language("PostgreSQL")
        val sql =
            """
            INSERT INTO a_ordningsoppslag (id, fødselsnummer, første_måned, siste_måned, ainntektsfilter, hentet, svar)
            VALUES (:id, :fodselsnummer, :forsteManed, :sisteManed, :ainntektsfilter, :hentet, CAST(:svar AS jsonb))
            """
        tx.run(
            queryOf(
                sql,
                mapOf(
                    "id" to oppslag.id.uuid,
                    "fodselsnummer" to fødselsnummer.verdi,
                    "forsteManed" to oppslag.måneder.start.atDay(1),
                    "sisteManed" to oppslag.måneder.endInclusive.atDay(1),
                    "ainntektsfilter" to oppslag.ainntektsfilter,
                    "hentet" to oppslag.hentet,
                    "svar" to oppslag.svar,
                ),
            ).asUpdate,
        )
    }

    private fun lagreSøknad(
        fødselsnummer: Identitetsnummer,
        søknad: Søknad,
    ) {
        @Language("PostgreSQL")
        val søknadSql =
            """
            INSERT INTO soknad (søknad_intern_dokument_id, søknad_id, fødselsnummer)
            VALUES (:soknadInternDokumentId, :soknadId, :fodselsnummer)
            ON CONFLICT (søknad_intern_dokument_id) DO NOTHING
            """
        tx.run(
            queryOf(
                søknadSql,
                mapOf(
                    "soknadInternDokumentId" to søknad.internDokumentId.uuid,
                    "soknadId" to søknad.søknadId.uuid,
                    "fodselsnummer" to fødselsnummer.verdi,
                ),
            ).asUpdate,
        )

        @Language("PostgreSQL")
        val inntektSql =
            """
            INSERT INTO pensjonsgivende_inntekt (søknad_intern_dokument_id, år, er_ferdig_lignet, lønnsinntekt, lønnsinntekt_bare_pensjonsdel,
                                                 næringsinntekt, næringsinntekt_fra_fiske_fangst_eller_familiebarnehage)
            VALUES (:soknadInternDokumentId, :ar, :erFerdigLignet, :lonnsinntekt, :lonnsinntektBarePensjonsdel, :naringsinntekt,
                    :naringsinntektFraFiskeFangstEllerFamiliebarnehage)
            ON CONFLICT (søknad_intern_dokument_id, år) DO NOTHING
            """
        søknad.pensjonsgivendeInntekter.forEach { inntekt ->
            tx.run(
                queryOf(
                    inntektSql,
                    mapOf(
                        "soknadInternDokumentId" to søknad.internDokumentId.uuid,
                        "ar" to inntekt.år,
                        "erFerdigLignet" to inntekt.erFerdigLignet,
                        "lonnsinntekt" to inntekt.lønnsinntekt,
                        "lonnsinntektBarePensjonsdel" to inntekt.lønnsinntektBarePensjonsdel,
                        "naringsinntekt" to inntekt.næringsinntekt,
                        "naringsinntektFraFiskeFangstEllerFamiliebarnehage" to inntekt.næringsinntektFraFiskeFangstEllerFamiliebarnehage,
                    ),
                ).asUpdate,
            )
        }
    }

    private fun lagreGrunnlag(grunnlag: Sykepengegrunnlag) {
        @Language("PostgreSQL")
        val sql =
            """
            INSERT INTO sykepengegrunnlag (id, fødselsnummer, skjæringstidspunkt, rettighetskategori_id, opphav, fastsatt_tidspunkt, data)
            VALUES (:id, :fodselsnummer, :skjaeringstidspunkt, :rettighetskategoriId, :opphav, :fastsattTidspunkt, CAST(:data AS jsonb))
            """
        tx.run(
            queryOf(
                sql,
                grunnlag.parametere(),
            ).asUpdate,
        )
    }

    private fun lagreGrunnlagHvisNy(grunnlag: Sykepengegrunnlag): Boolean {
        @Language("PostgreSQL")
        val sql =
            """
            INSERT INTO sykepengegrunnlag (id, fødselsnummer, skjæringstidspunkt, rettighetskategori_id, opphav, fastsatt_tidspunkt, data)
            VALUES (:id, :fodselsnummer, :skjaeringstidspunkt, :rettighetskategoriId, :opphav, :fastsattTidspunkt, CAST(:data AS jsonb))
            ON CONFLICT (id) DO NOTHING
            """
        return tx.run(queryOf(sql, grunnlag.parametere()).asUpdate) == 1
    }

    private fun Sykepengegrunnlag.parametere() =
        mapOf(
            "id" to id.uuid,
            "fodselsnummer" to fødselsnummer.verdi,
            "skjaeringstidspunkt" to skjæringstidspunkt,
            "rettighetskategoriId" to rettighetskategoriId.uuid,
            "opphav" to opphav.name,
            "fastsattTidspunkt" to fastsattTidspunkt,
            "data" to objectMapper.writeValueAsString(tilDto()),
        )

    private fun Sykepengegrunnlag.tilDto() =
        SykepengegrunnlagDto(
            grunnbeløp = grunnbeløp,
            beregningsgrunnlag = beregningsgrunnlag.tilDesimal(),
            sykepengegrunnlag = sykepengegrunnlag.tilDesimal(),
            seksG = seksG.tilDesimal(),
            er6GBegrenset = er6GBegrenset,
            arbeidsgivere = arbeidsgivere.map { it.tilDto() },
            selvstendig = selvstendig?.tilDto(),
            lovreferanser = lovreferanser.map { it.tilDto() },
        )

    private fun Arbeidsgiverinntekt.tilDto() =
        ArbeidsgiverinntektDto(
            orgnummer = orgnummer.verdi,
            inntektskilde = inntektskilde.name,
            inntektsmeldingInternDokumentId = inntektsmeldingInternDokumentId?.uuid,
            inntektsmeldingHentet = inntektsmeldingHentet,
            aOrdningsoppslagId = aOrdningsoppslagId?.uuid,
            aOrdningenHentet = aOrdningenHentet,
            omregnetÅrsinntekt = omregnetÅrsinntekt.tilDesimal(),
            overstyrtInntekt =
                overstyrtInntekt?.let {
                    OverstyrtInntektDto(it.overstyringId.uuid, it.årsinntekt.tilDesimal(), it.dato, it.tidsstempel)
                },
            skjønnsfastsatt =
                skjønnsfastsatt?.let {
                    SkjønnsfastsattDto(it.skjønnsfastsettelseId.uuid, it.årsinntekt.tilDesimal(), it.dato, it.tidsstempel)
                },
            deaktivert = deaktivert,
            skatteopplysninger =
                skatteopplysninger.map {
                    SkatteopplysningDto(
                        måned = it.måned,
                        beløp = it.beløp.tilDesimal(),
                        type = it.type.name,
                        fordel = it.fordel,
                        beskrivelse = it.beskrivelse,
                        hendelseId = it.hendelseId?.uuid,
                        tidsstempel = it.tidsstempel,
                    )
                },
            faktaavklartInntekt = faktaavklartInntekt?.tilDto(),
            arbeidsgiverårsak = årsak?.name,
            omregnetÅrsinntektFraSpleis = omregnetÅrsinntektFraSpleis?.tilDesimal(),
        )

    private fun InntektsdataFraSpleis.tilDto() =
        InntektsdataFraSpleisDto(
            hendelseId = hendelseId.uuid,
            dato = dato,
            beløp = beløp.tilDesimal(),
            tidsstempel = tidsstempel,
        )

    private fun Selvstendiginntekt.tilDto() =
        SelvstendiginntektDto(
            søknadInternDokumentId = søknad.internDokumentId.uuid,
            søknadHentet = søknad.hentet,
            pensjonsgivendeInntekter = årsinntekter.map { PensjonsgivendeInntektDto(inntektsår = it.år, beløp = it.beløp, gjennomsnittligG = it.gjennomsnittligG) },
            fastsattÅrsinntekt = fastsattÅrsinntekt.tilDesimal(),
            anvendtGrunnbeløp = anvendtGrunnbeløp,
            beregningsgrunnlag = beregningsgrunnlag.tilDesimal(),
        )

    private fun Lovreferanse.tilDto() =
        LovreferanseDto(
            lov = lov,
            paragraf = paragraf,
            avsnitt = avsnitt,
            setning = setning,
            bokstav = bokstav,
            iKraftFra = iKraftFra,
            utfall = utfall,
        )

    private fun BigDecimal.tilDesimal() = setScale(2, RoundingMode.HALF_UP)

    private companion object {
        val objectMapper = jacksonObjectMapper()
    }
}

private data class SykepengegrunnlagDto(
    val grunnbeløp: BigDecimal,
    val beregningsgrunnlag: BigDecimal,
    val sykepengegrunnlag: BigDecimal,
    val seksG: BigDecimal,
    val er6GBegrenset: Boolean,
    val arbeidsgivere: List<ArbeidsgiverinntektDto>,
    val selvstendig: SelvstendiginntektDto?,
    val lovreferanser: List<LovreferanseDto>,
)

private data class ArbeidsgiverinntektDto(
    val orgnummer: String,
    val inntektskilde: String,
    val inntektsmeldingInternDokumentId: UUID?,
    val inntektsmeldingHentet: Instant?,
    val aOrdningsoppslagId: UUID?,
    val aOrdningenHentet: Instant?,
    val omregnetÅrsinntekt: BigDecimal,
    val overstyrtInntekt: OverstyrtInntektDto? = null,
    val skjønnsfastsatt: SkjønnsfastsattDto? = null,
    val deaktivert: Boolean = false,
    val skatteopplysninger: List<SkatteopplysningDto>,
    val faktaavklartInntekt: InntektsdataFraSpleisDto? = null,
    val arbeidsgiverårsak: String? = null,
    val omregnetÅrsinntektFraSpleis: BigDecimal? = null,
)

private data class OverstyrtInntektDto(
    val overstyringId: UUID,
    val beløp: BigDecimal,
    val dato: LocalDate? = null,
    val tidsstempel: Instant? = null,
)

private data class SkjønnsfastsattDto(
    val skjønnsfastsettelseId: UUID,
    val beløp: BigDecimal,
    val dato: LocalDate? = null,
    val tidsstempel: Instant? = null,
)

private data class SkatteopplysningDto(
    val måned: YearMonth,
    val beløp: BigDecimal,
    val type: String,
    val fordel: String,
    val beskrivelse: String,
    val hendelseId: UUID? = null,
    val tidsstempel: Instant? = null,
)

private data class InntektsdataFraSpleisDto(
    val hendelseId: UUID,
    val dato: LocalDate,
    val beløp: BigDecimal,
    val tidsstempel: Instant,
)

private data class SelvstendiginntektDto(
    val søknadInternDokumentId: UUID,
    val søknadHentet: Instant,
    val pensjonsgivendeInntekter: List<PensjonsgivendeInntektDto>,
    val fastsattÅrsinntekt: BigDecimal,
    val anvendtGrunnbeløp: BigDecimal? = null,
    val beregningsgrunnlag: BigDecimal? = null,
)

private data class PensjonsgivendeInntektDto(
    val inntektsår: Int,
    val beløp: Int,
    val gjennomsnittligG: Int,
)

private data class LovreferanseDto(
    val lov: String,
    val paragraf: String,
    val avsnitt: Int?,
    val setning: Int?,
    val bokstav: String?,
    val iKraftFra: LocalDate,
    val utfall: String,
)
