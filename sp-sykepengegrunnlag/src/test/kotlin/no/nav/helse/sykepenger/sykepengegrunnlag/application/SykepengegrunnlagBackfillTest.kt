package no.nav.helse.sykepenger.sykepengegrunnlag.application

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import no.nav.helse.sykepenger.sykepengegrunnlag.client.spedisjon.FakeSpedisjon
import no.nav.helse.sykepenger.sykepengegrunnlag.client.spedisjon.SpedisjonInntektsmeldinger
import no.nav.helse.sykepenger.sykepengegrunnlag.client.spedisjon.SpedisjonSøknader
import no.nav.helse.sykepenger.sykepengegrunnlag.client.spleis.FakeSpleis
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Arbeidsgiverårsak
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Grunnbeløp
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Identitetsnummer
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.InternDokumentId
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Opphav
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Selvstendiginntekt
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Sykepengegrunnlag
import no.nav.sykepenger.libs.testing.testdata.lagIdentitetsnummer
import no.nav.sykepenger.libs.testing.testdata.lagOrganisasjonsnummer
import org.junit.jupiter.api.Test
import org.slf4j.LoggerFactory
import java.time.Instant
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull

internal class SykepengegrunnlagBackfillTest {
    private val fødselsnummer = Identitetsnummer.fraString(lagIdentitetsnummer())
    private val spedisjon = FakeSpedisjon()
    private val spleis = FakeSpleis()
    private val transaksjoner = InMemoryTransaksjonProvider()
    private val backfill =
        SykepengegrunnlagBackfill(
            transaksjoner,
            spleis.client,
            SpedisjonInntektsmeldinger(spedisjon.client),
            SpedisjonSøknader(spedisjon.client),
        )
    private val oppslag = Sykepengegrunnlagsoppslag(transaksjoner, backfill)

    @Test
    fun `beholder historiske beløp og henter inntektsmeldingen med hendelse-ID-en fra Spleis`() {
        val orgnummer = lagOrganisasjonsnummer()
        val inntektsmelding = spedisjon.lagInntektsmelding(fødselsnummer.verdi, orgnummer, beregnetInntekt = "31000")
        val korrigering = UUID.randomUUID()
        val skjønn = UUID.randomUUID()
        val skattehendelse = UUID.randomUUID()
        val id =
            spleis.lagGrunnlag(
                fødselsnummer.verdi,
                felt =
                    mapOf(
                        "vurdertInfotrygd" to true,
                        "arbeidsgivere" to
                            listOf(
                                lagArbeidsgiver(orgnummer, "INNTEKTSMELDING", inntektsmelding) +
                                    mapOf("korrigertInntekt" to lagInntektsdata(korrigering, 430000), "skjønnsmessigFastsatt" to lagInntektsdata(skjønn, 440000)),
                                lagArbeidsgiver(lagOrganisasjonsnummer(), "A_ORDNINGEN") +
                                    mapOf(
                                        "deaktivert" to true,
                                        "årsak" to "GHOST",
                                        "skatteopplysninger" to
                                            listOf(
                                                mapOf(
                                                    "hendelseId" to skattehendelse,
                                                    "måned" to "2025-12",
                                                    "beløp" to 35000,
                                                    "type" to "LØNNSINNTEKT",
                                                    "fordel" to "kontantytelse",
                                                    "beskrivelse" to "fastloenn",
                                                    "tidsstempel" to "2026-02-01T10:00:00",
                                                ),
                                            ),
                                    ),
                            ),
                    ),
            )

        val grunnlag = assertNotNull(oppslag.finn(fødselsnummer, Sykepengegrunnlag.Id(id)))

        assertEquals(id, grunnlag.id.uuid)
        assertEquals(Opphav.BACKFILL_SPLEIS, grunnlag.opphav)
        assertEquals(420000.toBigDecimal(), grunnlag.sykepengegrunnlag)
        assertEquals(Instant.parse("2026-02-01T09:00:00Z"), grunnlag.fastsattTidspunkt)
        val aktiv = grunnlag.aktiveArbeidsgivere.single()
        assertEquals(korrigering, aktiv.overstyrtInntekt?.overstyringId?.uuid)
        assertEquals(skjønn, aktiv.skjønnsfastsatt?.skjønnsfastsettelseId?.uuid)
        assertEquals(440000.toBigDecimal(), aktiv.fastsattÅrsinntekt)
        assertEquals(InternDokumentId(inntektsmelding), aktiv.inntektsmeldingInternDokumentId)
        assertEquals(
            0,
            transaksjoner.sykepengegrunnlag.inntektsmeldinger
                .single()
                .beregnetInntektMånedlig
                .compareTo("31000".toBigDecimal()),
        )
        val ghost = grunnlag.arbeidsgivere.last()
        assertEquals(Arbeidsgiverårsak.GHOST, ghost.årsak)
        assertEquals(
            skattehendelse,
            ghost.skatteopplysninger
                .single()
                .hendelseId
                ?.uuid,
        )
        assertEquals(0.toBigDecimal(), ghost.fastsattÅrsinntekt)
        assertEquals(listOf(InMemoryTransaksjonProvider.Logginnslag(fødselsnummer, 1, 1)), transaksjoner.logginnslag)
    }

    @Test
    fun `lagrer hoved-ID-en når Spleis viser til inntektsmeldingen med en alias-ID`() {
        val a1 = lagOrganisasjonsnummer()
        val a2 = lagOrganisasjonsnummer()
        val inntektsmeldingA1 = spedisjon.lagInntektsmelding(fødselsnummer.verdi, a1)
        val inntektsmeldingA2 = spedisjon.lagInntektsmelding(fødselsnummer.verdi, a2)
        val alias = spedisjon.lagAlias(inntektsmeldingA1)
        val id =
            spleis.lagGrunnlag(
                fødselsnummer.verdi,
                felt =
                    mapOf(
                        "arbeidsgivere" to
                            listOf(
                                lagArbeidsgiver(a1, "INNTEKTSMELDING", alias),
                                lagArbeidsgiver(a2, "INNTEKTSMELDING", inntektsmeldingA2),
                            ),
                    ),
            )

        val grunnlag = assertNotNull(oppslag.finn(fødselsnummer, Sykepengegrunnlag.Id(id)))

        assertEquals(listOf(inntektsmeldingA1, inntektsmeldingA2).map(::InternDokumentId), grunnlag.arbeidsgivere.map { it.inntektsmeldingInternDokumentId })
        assertEquals(
            setOf(inntektsmeldingA1, inntektsmeldingA2).map(::InternDokumentId).toSet(),
            transaksjoner.sykepengegrunnlag.inntektsmeldinger
                .map { it.internDokumentId }
                .toSet(),
        )
        assertEquals(1, spedisjon.antallOppslag)
    }

    @Test
    fun `henter hele blokken med pensjonsgivende inntekt fra søknaden og bevarer beløpene fra Spleis`() {
        val søknadId =
            spedisjon.lagSelvstendigSøknad(
                fødselsnummer.verdi,
                listOf(FakeSpedisjon.InntektsÅr(2024, 300000, 90000, 8000, 2000, erFerdigLignet = false)),
            )
        val id =
            spleis.lagGrunnlag(
                fødselsnummer.verdi,
                felt =
                    mapOf(
                        "selvstendig" to
                            mapOf(
                                "faktaavklartInntekt" to lagInntektsdata(søknadId, 431000),
                                "pensjonsgivendeInntekter" to listOf(mapOf("år" to 2024, "beløp" to 400000)),
                                "anvendtGrunnbeløp" to 124028,
                                "beregningsgrunnlag" to 410000,
                            ),
                    ),
            )

        val errorlogg = fangErrorlogg { backfill.kjør(fødselsnummer) }
        val selvstendig = assertNotNull(oppslag.finn(fødselsnummer, Sykepengegrunnlag.Id(id))?.selvstendig)

        assertEquals(emptyList(), errorlogg)
        assertEquals(135300.toBigDecimal(), selvstendig.fastsattÅrsinntekt)
        assertEquals(410000.toBigDecimal(), selvstendig.beregningsgrunnlag)
        assertEquals(124028.toBigDecimal(), selvstendig.anvendtGrunnbeløp)
        assertEquals(listOf(Selvstendiginntekt.Årsinntekt(2024, 400000, Grunnbeløp.snitt(2024))), selvstendig.årsinntekter)
        val lagretSøknad = transaksjoner.sykepengegrunnlag.søknader.single()
        assertEquals(søknadId, lagretSøknad.internDokumentId.uuid)
        val pensjonsgivende = lagretSøknad.pensjonsgivendeInntekter.single()
        assertEquals(300000, pensjonsgivende.næringsinntekt)
        assertEquals(90000, pensjonsgivende.lønnsinntekt)
        assertEquals(8000, pensjonsgivende.lønnsinntektBarePensjonsdel)
        assertEquals(2000, pensjonsgivende.næringsinntektFraFiskeFangstEllerFamiliebarnehage)
        assertFalse(pensjonsgivende.erFerdigLignet)
    }

    @Test
    fun `logger error når pensjonsgivende inntekt fra Spleis er ulik summen i søknaden`() {
        val søknadId = spedisjon.lagSelvstendigSøknad(fødselsnummer.verdi, listOf(FakeSpedisjon.InntektsÅr(2024, 400000, 0, 0, 0)))
        val id =
            spleis.lagGrunnlag(
                fødselsnummer.verdi,
                felt =
                    mapOf(
                        "selvstendig" to
                            mapOf(
                                "faktaavklartInntekt" to lagInntektsdata(søknadId, 400000),
                                "pensjonsgivendeInntekter" to listOf(mapOf("år" to 2024, "beløp" to 410000)),
                                "anvendtGrunnbeløp" to 124028,
                                "beregningsgrunnlag" to 410000,
                            ),
                    ),
            )

        val errorlogg = fangErrorlogg { backfill.kjør(fødselsnummer) }

        assertEquals(listOf("Pensjonsgivende inntekt fra Spleis er ulik summen i søknaden under backfill"), errorlogg)
        val selvstendig = assertNotNull(oppslag.finn(fødselsnummer, Sykepengegrunnlag.Id(id))?.selvstendig)
        assertEquals(400000, selvstendig.årsinntekter.single().beløp)
    }

    @Test
    fun `utleder grunnbeløpet hvis en eldre versjon av spleis-api ikke sender det for Infotrygd`() {
        val id = spleis.lagInfotrygdgrunnlag(fødselsnummer.verdi, felt = mapOf("grunnbeløp" to null, "seksG" to 561805))

        assertEquals("93634.17".toBigDecimal(), oppslag.finn(fødselsnummer, Sykepengegrunnlag.Id(id))?.grunnbeløp)
    }

    @Test
    fun `beholder grunnlaget når backfill kjøres på nytt og gir det ikke til en annen person`() {
        val vilkårsgrunnlag = UUID.randomUUID()
        val id = Sykepengegrunnlag.Id(spleis.lagInfotrygdgrunnlag(fødselsnummer.verdi, vilkårsgrunnlag))
        backfill.kjør(fødselsnummer)
        spleis.lagInfotrygdgrunnlag(fødselsnummer.verdi, vilkårsgrunnlag, mapOf("sykepengegrunnlag" to 500000))

        backfill.kjør(fødselsnummer)

        assertEquals(420000.toBigDecimal(), oppslag.finn(fødselsnummer, id)?.sykepengegrunnlag)
        assertNull(oppslag.finn(Identitetsnummer.fraString(lagIdentitetsnummer()), id))
        assertEquals(listOf(InMemoryTransaksjonProvider.Logginnslag(fødselsnummer, 1, 1)), transaksjoner.logginnslag)
    }

    private fun lagArbeidsgiver(
        orgnummer: String,
        kilde: String,
        dokumentId: UUID = UUID.randomUUID(),
    ) = mapOf(
        "orgnummer" to orgnummer,
        "deaktivert" to false,
        "årsak" to "SØKNAD",
        "inntektskilde" to kilde,
        "faktaavklartInntekt" to lagInntektsdata(dokumentId),
        "omregnetÅrsinntekt" to 430000,
        "korrigertInntekt" to null,
        "skjønnsmessigFastsatt" to null,
        "skatteopplysninger" to emptyList<Any>(),
    )

    private fun fangErrorlogg(block: () -> Unit): List<String> {
        val logger = LoggerFactory.getLogger(SykepengegrunnlagBackfill::class.java) as Logger
        val appender = ListAppender<ILoggingEvent>().apply { start() }
        logger.addAppender(appender)
        try {
            block()
        } finally {
            logger.detachAppender(appender)
        }
        return appender.list
            .filter { it.level == Level.ERROR && it.markerList.orEmpty().any { marker -> marker.name == "NOT_TEAM_LOGS" } }
            .map { it.formattedMessage }
    }

    private fun lagInntektsdata(
        hendelseId: UUID = UUID.randomUUID(),
        beløp: Int = 372000,
    ) = mapOf("hendelseId" to hendelseId, "dato" to "2026-01-01", "beløp" to beløp, "tidsstempel" to "2026-02-01T10:00:00")
}
