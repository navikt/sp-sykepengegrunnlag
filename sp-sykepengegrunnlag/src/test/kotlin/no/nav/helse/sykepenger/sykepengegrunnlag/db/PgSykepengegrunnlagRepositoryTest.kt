package no.nav.helse.sykepenger.sykepengegrunnlag.db

import kotliquery.sessionOf
import no.nav.helse.sykepenger.sykepengegrunnlag.TestDatabase
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.AOrdningsinntekt
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.AOrdningsoppslag
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Arbeidsforholdoverstyring
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Arbeidsgiverinntekt
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Arbeidsgiverårsak
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.HendelseId
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Identitetsnummer
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.InntektsdataFraSpleis
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Inntektsmelding
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.InntektsmeldingId
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Inntektsoverstyring
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.InternDokumentId
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Opphav
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Organisasjonsnummer
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.OverstyringId
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.OverstyrtInntekt
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.PensjonsgivendeInntekt
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.RettighetskategoriId
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Selvstendiginntekt
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Skatteopplysning
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Skjønnsfastsatt
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Skjønnsfastsettelse
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.SkjønnsfastsettelseId
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Sykepengegrunnlag
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Søknad
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.SøknadId
import no.nav.sykepenger.libs.testing.assertions.assertJsonEquals
import no.nav.sykepenger.libs.testing.testdata.lagIdentitetsnummer
import no.nav.sykepenger.libs.testing.testdata.lagOrganisasjonsnummer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID

internal class PgSykepengegrunnlagRepositoryTest {
    @BeforeEach
    fun setup() {
        TestDatabase.tøm()
    }

    @Test
    fun `finner det nyeste grunnlaget for personen og skjæringstidspunktet, utenom backfill`() {
        lagre(FØDSELSNUMMER, SKJÆRINGSTIDSPUNKT)
        val nyeste = lagre(FØDSELSNUMMER, SKJÆRINGSTIDSPUNKT)
        lagre(lagIdentitetsnummer(), SKJÆRINGSTIDSPUNKT)
        lagre(FØDSELSNUMMER, SKJÆRINGSTIDSPUNKT.plusDays(1))
        listOf(Opphav.BACKFILL_SPLEIS, Opphav.BACKFILL_INFOTRYGD).forEach { TestDatabase.lagreGrunnlagFraBackfill(FØDSELSNUMMER, SKJÆRINGSTIDSPUNKT, it) }

        assertEquals(nyeste.id, finnNyesteUtenomBackfillOrNull()?.id)
    }

    @Test
    fun `finner ikke grunnlag som bare finnes fra backfill`() {
        TestDatabase.lagreGrunnlagFraBackfill(FØDSELSNUMMER, SKJÆRINGSTIDSPUNKT, Opphav.BACKFILL_SPLEIS)

        assertNull(finnNyesteUtenomBackfillOrNull())
    }

    @Test
    fun `lagrer fastsatt tidspunkt for grunnlag vi fastsetter selv, også etter grunnbeløpsregulering`() {
        val fastsatt = Instant.parse("2020-05-01T10:00:00Z")
        val regulert = Instant.parse("2020-10-01T10:00:00Z")
        val inntektsmelding = lagInntektsmelding()
        val grunnlag =
            Sykepengegrunnlag.fastsett(
                fødselsnummer = Identitetsnummer.fraString(FØDSELSNUMMER),
                skjæringstidspunkt = LocalDate.of(2020, 5, 1),
                rettighetskategoriId = RETTIGHETSKATEGORI_ID,
                arbeidsgivere = listOf(Arbeidsgiverinntekt.fraInntektsmelding(inntektsmelding, Arbeidsgiverårsak.SØKNAD)),
                nå = fastsatt,
            )
        val endretGrunnlag = checkNotNull(grunnlag.grunnbeløpsreguler(nå = regulert))

        lagre(grunnlag, listOf(inntektsmelding))
        lagre(endretGrunnlag)

        assertEquals(fastsatt, finnOrNull(grunnlag.id)?.fastsattTidspunkt)
        assertEquals(regulert, finnOrNull(endretGrunnlag.id)?.fastsattTidspunkt)
    }

    @Test
    fun `lagrer tidspunktet fra Spleis og inntektsmeldingen bare første gang`() {
        val inntektsmelding = lagInntektsmelding()
        val hendelseId = HendelseId(inntektsmelding.internDokumentId.uuid)
        val faktaavklartInntekt =
            InntektsdataFraSpleis(
                hendelseId = hendelseId,
                dato = LocalDate.of(2026, 1, 15),
                beløp = BigDecimal("30000.00"),
                tidsstempel = Instant.parse("2026-01-15T08:30:00Z"),
            )
        val arbeidsgiver =
            Arbeidsgiverinntekt
                .fraInntektsmelding(inntektsmelding, Arbeidsgiverårsak.SØKNAD)
                .copy(
                    faktaavklartInntekt = faktaavklartInntekt,
                    årsak = Arbeidsgiverårsak.SØKNAD,
                    omregnetÅrsinntektFraSpleis = BigDecimal("360000.00"),
                    overstyrtInntekt =
                        OverstyrtInntekt(
                            OverstyringId(UUID.randomUUID()),
                            BigDecimal("372000.00"),
                            LocalDate.of(2026, 1, 16),
                            Instant.parse("2026-01-16T08:30:00Z"),
                        ),
                    skjønnsfastsatt =
                        Skjønnsfastsatt(
                            SkjønnsfastsettelseId(UUID.randomUUID()),
                            BigDecimal("400000.00"),
                            LocalDate.of(2026, 1, 17),
                            Instant.parse("2026-01-17T08:30:00Z"),
                        ),
                    skatteopplysninger =
                        listOf(
                            Skatteopplysning(
                                måned = YearMonth.of(2025, 12),
                                beløp = BigDecimal("30000.00"),
                                type = Skatteopplysning.Inntekttype.LØNNSINNTEKT,
                                fordel = "kontantytelse",
                                beskrivelse = "fastloenn",
                                hendelseId = hendelseId,
                                tidsstempel = Instant.parse("2026-01-10T08:30:00Z"),
                            ),
                        ),
                )
        val fastsattTidspunkt = Instant.parse("2026-02-01T10:00:00Z")
        val grunnlag = lagBackfill(fastsattTidspunkt, listOf(arbeidsgiver))

        assertTrue(lagreBackfill(grunnlag, listOf(inntektsmelding)))
        assertFalse(lagreBackfill(grunnlag, listOf(lagInntektsmelding())))

        val lagret = checkNotNull(finnOrNull(grunnlag.id))
        val lagretArbeidsgiver = lagret.arbeidsgivere.single()
        assertEquals(fastsattTidspunkt, lagret.fastsattTidspunkt)
        assertEquals(faktaavklartInntekt, lagretArbeidsgiver.faktaavklartInntekt)
        assertEquals(Arbeidsgiverårsak.SØKNAD, lagretArbeidsgiver.årsak)
        assertEquals(BigDecimal("360000.00"), lagretArbeidsgiver.omregnetÅrsinntektFraSpleis)
        assertEquals(arbeidsgiver.overstyrtInntekt, lagretArbeidsgiver.overstyrtInntekt)
        assertEquals(arbeidsgiver.skjønnsfastsatt, lagretArbeidsgiver.skjønnsfastsatt)
        assertEquals(arbeidsgiver.skatteopplysninger, lagretArbeidsgiver.skatteopplysninger)
        assertEquals(fastsattTidspunkt, TestDatabase.grunnlag().single().fastsattTidspunkt)
        assertEquals(listOf(inntektsmelding.internDokumentId.uuid), TestDatabase.inntektsmeldinger().map { it.internDokumentId })
        assertEquals(setOf(grunnlag.id), finnEksisterendeIder(setOf(grunnlag.id, Sykepengegrunnlag.Id(UUID.randomUUID()))))
        assertEquals(emptySet<Sykepengegrunnlag.Id>(), finnEksisterendeIder(emptySet()))

        TestDatabase.overskrivLagretFelt(grunnlag.id.uuid, "{backfillMetadata}", """{"fastsattTidspunkt":"2000-01-01T00:00:00Z"}""")
        TestDatabase.fjernLagretFelt(grunnlag.id.uuid, "{arbeidsgivere,0,faktaavklartInntekt}")
        TestDatabase.fjernLagretFelt(grunnlag.id.uuid, "{arbeidsgivere,0,arbeidsgiverårsak}")
        TestDatabase.fjernLagretFelt(grunnlag.id.uuid, "{arbeidsgivere,0,omregnetÅrsinntektFraSpleis}")
        TestDatabase.fjernLagretFelt(grunnlag.id.uuid, "{arbeidsgivere,0,overstyrtInntekt,dato}")
        TestDatabase.fjernLagretFelt(grunnlag.id.uuid, "{arbeidsgivere,0,overstyrtInntekt,tidsstempel}")
        TestDatabase.fjernLagretFelt(grunnlag.id.uuid, "{arbeidsgivere,0,skjønnsfastsatt,dato}")
        TestDatabase.fjernLagretFelt(grunnlag.id.uuid, "{arbeidsgivere,0,skjønnsfastsatt,tidsstempel}")
        TestDatabase.fjernLagretFelt(grunnlag.id.uuid, "{arbeidsgivere,0,skatteopplysninger,0,hendelseId}")
        TestDatabase.fjernLagretFelt(grunnlag.id.uuid, "{arbeidsgivere,0,skatteopplysninger,0,tidsstempel}")

        val eldreRad = checkNotNull(finnOrNull(grunnlag.id))
        val eldreArbeidsgiver = eldreRad.arbeidsgivere.single()
        assertEquals(fastsattTidspunkt, eldreRad.fastsattTidspunkt)
        assertNull(eldreArbeidsgiver.faktaavklartInntekt)
        assertNull(eldreArbeidsgiver.årsak)
        assertNull(eldreArbeidsgiver.omregnetÅrsinntektFraSpleis)
        assertEquals(arbeidsgiver.overstyrtInntekt?.copy(dato = null, tidsstempel = null), eldreArbeidsgiver.overstyrtInntekt)
        assertEquals(arbeidsgiver.skjønnsfastsatt?.copy(dato = null, tidsstempel = null), eldreArbeidsgiver.skjønnsfastsatt)
        assertNull(eldreArbeidsgiver.skatteopplysninger.single().hendelseId)
        assertNull(eldreArbeidsgiver.skatteopplysninger.single().tidsstempel)
    }

    @Test
    fun `sorterer historikken etter fastsatt tidspunkt fra Spleis`() {
        val nyeste = lagBackfill(Instant.parse("2026-02-01T10:00:00Z"))
        val eldre = lagBackfill(Instant.parse("2026-01-01T10:00:00Z"))
        assertTrue(lagreBackfill(nyeste, emptyList()))
        assertTrue(lagreBackfill(eldre, emptyList()))

        val alle =
            sessionOf(TestDatabase.dataSource).use { session ->
                session.transaction { PgSykepengegrunnlagRepository(it).finnAlle(Identitetsnummer.fraString(FØDSELSNUMMER), SKJÆRINGSTIDSPUNKT) }
            }
        val nyesteFunnet =
            sessionOf(TestDatabase.dataSource).use { session ->
                session.transaction { PgSykepengegrunnlagRepository(it).finnNyesteOrNull(Identitetsnummer.fraString(FØDSELSNUMMER), SKJÆRINGSTIDSPUNKT) }
            }

        assertEquals(listOf(nyeste.id, eldre.id), alle.map { it.id })
        assertEquals(nyeste.id, nyesteFunnet?.id)
    }

    @Test
    fun `lagrer egne Spleis-beløp for selvstendig og bruker rotverdiene for eldre rader`() {
        val søknad =
            Søknad(
                internDokumentId = InternDokumentId(UUID.randomUUID()),
                søknadId = SøknadId(UUID.randomUUID()),
                pensjonsgivendeInntekter = listOf(PensjonsgivendeInntekt(2024, true, 0, 0, 500000, 0)),
                hentet = Instant.parse("2026-01-15T08:30:00Z"),
            )
        val selvstendig =
            Selvstendiginntekt.fraLagring(
                søknad = søknad,
                anvendtGrunnbeløp = BigDecimal("12345.6789"),
                årsinntekter = listOf(Selvstendiginntekt.Årsinntekt(2024, 500000, 124028)),
                fastsattÅrsinntekt = BigDecimal("500000.00"),
                beregningsgrunnlag = BigDecimal("480000.00"),
            )
        val grunnlag = lagBackfill(selvstendig = selvstendig)
        assertTrue(lagreBackfill(grunnlag, emptyList(), søknad))

        val lagret = checkNotNull(finnOrNull(grunnlag.id)).selvstendig!!
        assertEquals(søknad, lagret.søknad)
        assertEquals(selvstendig.anvendtGrunnbeløp, lagret.anvendtGrunnbeløp)
        assertEquals(selvstendig.beregningsgrunnlag, lagret.beregningsgrunnlag)

        TestDatabase.overskrivLagretFelt(grunnlag.id.uuid, "{grunnbeløp}", "99.99")
        TestDatabase.overskrivLagretFelt(grunnlag.id.uuid, "{beregningsgrunnlag}", "88.88")
        assertEquals(selvstendig.anvendtGrunnbeløp, checkNotNull(finnOrNull(grunnlag.id)).selvstendig!!.anvendtGrunnbeløp)
        assertEquals(selvstendig.beregningsgrunnlag, checkNotNull(finnOrNull(grunnlag.id)).selvstendig!!.beregningsgrunnlag)

        TestDatabase.overskrivLagretFelt(grunnlag.id.uuid, "{selvstendig,pensjonsgivendeInntekterFraSpleis}", """[{"inntektsår": 2024, "beløp": 500000.00}]""")
        TestDatabase.overskrivLagretFelt(grunnlag.id.uuid, "{selvstendig,skjønnsfastsatt}", "null")
        TestDatabase.overskrivLagretFelt(
            grunnlag.id.uuid,
            "{selvstendig,faktaavklartInntekt}",
            """{"hendelseId": "${søknad.internDokumentId.uuid}", "dato": "2026-01-15", "beløp": 500000.00, "tidsstempel": "2026-01-15T08:30:00Z"}""",
        )
        assertEquals(selvstendig.årsinntekter, checkNotNull(finnOrNull(grunnlag.id)).selvstendig!!.årsinntekter)

        TestDatabase.fjernLagretFelt(grunnlag.id.uuid, "{selvstendig,anvendtGrunnbeløp}")
        TestDatabase.fjernLagretFelt(grunnlag.id.uuid, "{selvstendig,beregningsgrunnlag}")
        val eldreRad = checkNotNull(finnOrNull(grunnlag.id)).selvstendig!!
        assertEquals(BigDecimal("99.99"), eldreRad.anvendtGrunnbeløp)
        assertEquals(BigDecimal("88.88"), eldreRad.beregningsgrunnlag)
    }

    @Test
    fun `gjenoppretter grunnlaget med de lagrede beløpene, uten å regne på nytt`() {
        val grunnlag = lagre(FØDSELSNUMMER, SKJÆRINGSTIDSPUNKT)
        TestDatabase.overskrivLagretFelt(grunnlag.id.uuid, "{sykepengegrunnlag}", "359999.99")
        TestDatabase.overskrivLagretFelt(grunnlag.id.uuid, "{seksG}", "744168.00")

        val lagret = checkNotNull(finnNyesteUtenomBackfillOrNull())

        assertEquals(BigDecimal("359999.99"), lagret.sykepengegrunnlag)
        assertEquals(BigDecimal("744168.00"), lagret.seksG)
        assertEquals(grunnlag.lovreferanser, lagret.lovreferanser)
    }

    @Test
    fun `lagrer det skjønnsfastsatte beløpet og ID-en til skjønnsfastsettelsen`() {
        val forrige = lagre(FØDSELSNUMMER, SKJÆRINGSTIDSPUNKT)
        val skjønnsfastsettelseId = SkjønnsfastsettelseId(UUID.randomUUID())
        val skjønnsfastsatt = forrige.skjønnsfastsett(skjønnsfastsettelseId, listOf(Skjønnsfastsettelse(forrige.arbeidsgivere.single().orgnummer, BigDecimal("400000"))))
        sessionOf(TestDatabase.dataSource).use { session ->
            session.transaction { PgSykepengegrunnlagRepository(it).lagre(skjønnsfastsatt, inntektsmeldinger = emptyList(), aOrdningsoppslag = null) }
        }

        val lagret = checkNotNull(finnNyesteUtenomBackfillOrNull())

        assertEquals(skjønnsfastsatt.id, lagret.id)
        assertEquals(Opphav.SKJØNNSFASTSETTELSE, lagret.opphav)
        assertEquals(Skjønnsfastsatt(skjønnsfastsettelseId, BigDecimal("400000.00")), lagret.arbeidsgivere.single().skjønnsfastsatt)
        assertEquals(BigDecimal("400000.00"), lagret.beregningsgrunnlag)
    }

    @Test
    fun `lagrer den overstyrte inntekten og ID-en til overstyringen`() {
        val forrige = lagre(FØDSELSNUMMER, SKJÆRINGSTIDSPUNKT)
        val overstyringId = OverstyringId(UUID.randomUUID())
        val overstyrt = checkNotNull(forrige.overstyrInntekt(overstyringId, listOf(Inntektsoverstyring(forrige.arbeidsgivere.single().orgnummer, BigDecimal("372000")))))
        sessionOf(TestDatabase.dataSource).use { session ->
            session.transaction { PgSykepengegrunnlagRepository(it).lagre(overstyrt, inntektsmeldinger = emptyList(), aOrdningsoppslag = null) }
        }

        val lagret = checkNotNull(finnNyesteUtenomBackfillOrNull())

        assertEquals(overstyrt.id, lagret.id)
        assertEquals(Opphav.OVERSTYRING_INNTEKT, lagret.opphav)
        assertEquals(OverstyrtInntekt(overstyringId, BigDecimal("372000.00")), lagret.arbeidsgivere.single().overstyrtInntekt)
        assertEquals(
            forrige.arbeidsgivere
                .single()
                .omregnetÅrsinntekt
                .setScale(2),
            lagret.arbeidsgivere.single().omregnetÅrsinntekt,
        )
        assertEquals(BigDecimal("372000.00"), lagret.beregningsgrunnlag)
        assertEquals(2, TestDatabase.grunnlag().size)
    }

    @Test
    fun `lagrer at arbeidsforholdet er deaktivert`() {
        val forrige = lagre(FØDSELSNUMMER, SKJÆRINGSTIDSPUNKT)
        val deaktivert = checkNotNull(forrige.overstyrArbeidsforhold(listOf(lagArbeidsforholdoverstyring(forrige.arbeidsgivere.single().orgnummer))))
        sessionOf(TestDatabase.dataSource).use { session ->
            session.transaction { PgSykepengegrunnlagRepository(it).lagre(deaktivert, inntektsmeldinger = emptyList(), aOrdningsoppslag = null) }
        }

        val lagret = checkNotNull(finnNyesteUtenomBackfillOrNull())

        assertEquals(deaktivert.id, lagret.id)
        assertEquals(Opphav.OVERSTYRING_ARBEIDSFORHOLD, lagret.opphav)
        assertEquals(true, lagret.arbeidsgivere.single().deaktivert)
        assertEquals(0, BigDecimal.ZERO.compareTo(lagret.arbeidsgivere.single().fastsattÅrsinntekt))
        assertEquals(BigDecimal("0.00"), lagret.beregningsgrunnlag)
    }

    @Test
    fun `arbeidsforhold i grunnlag lagret før deaktivering fantes, er aktive`() {
        val grunnlag = lagre(FØDSELSNUMMER, SKJÆRINGSTIDSPUNKT)
        TestDatabase.fjernLagretFelt(grunnlag.id.uuid, "{arbeidsgivere,0,deaktivert}")

        assertEquals(false, checkNotNull(finnNyesteUtenomBackfillOrNull()).arbeidsgivere.single().deaktivert)
    }

    @Test
    fun `endringer bygger på det nyeste grunnlaget, også når det kommer fra backfill`() {
        val vilkårsprøving = lagre(FØDSELSNUMMER, SKJÆRINGSTIDSPUNKT)
        val backfill = vilkårsprøving.somBackfill()
        sessionOf(TestDatabase.dataSource).use { session ->
            session.transaction { PgSykepengegrunnlagRepository(it).lagre(backfill, inntektsmeldinger = emptyList(), aOrdningsoppslag = null) }
        }
        lagre(lagIdentitetsnummer(), SKJÆRINGSTIDSPUNKT)

        val nyeste =
            sessionOf(TestDatabase.dataSource).use { session ->
                session.transaction { PgSykepengegrunnlagRepository(it).finnNyesteOrNull(Identitetsnummer.fraString(FØDSELSNUMMER), SKJÆRINGSTIDSPUNKT) }
            }

        assertEquals(backfill.id, nyeste?.id)
    }

    @Test
    fun `finner alle grunnlagene for personen og skjæringstidspunktet, også fra backfill, med det nyeste først`() {
        val første = lagre(FØDSELSNUMMER, SKJÆRINGSTIDSPUNKT)
        val backfill = første.somBackfill()
        sessionOf(TestDatabase.dataSource).use { session ->
            session.transaction { PgSykepengegrunnlagRepository(it).lagre(backfill, inntektsmeldinger = emptyList(), aOrdningsoppslag = null) }
        }
        val nyeste = lagre(FØDSELSNUMMER, SKJÆRINGSTIDSPUNKT)
        lagre(lagIdentitetsnummer(), SKJÆRINGSTIDSPUNKT)
        lagre(FØDSELSNUMMER, SKJÆRINGSTIDSPUNKT.plusDays(1))

        val alle =
            sessionOf(TestDatabase.dataSource).use { session ->
                session.transaction { PgSykepengegrunnlagRepository(it).finnAlle(Identitetsnummer.fraString(FØDSELSNUMMER), SKJÆRINGSTIDSPUNKT) }
            }

        assertEquals(listOf(nyeste.id, backfill.id, første.id), alle.map { it.id })
    }

    @Test
    fun `finner ingen grunnlag når skjæringstidspunktet ikke har noen`() {
        lagre(FØDSELSNUMMER, SKJÆRINGSTIDSPUNKT)

        val alle =
            sessionOf(TestDatabase.dataSource).use { session ->
                session.transaction { PgSykepengegrunnlagRepository(it).finnAlle(Identitetsnummer.fraString(FØDSELSNUMMER), SKJÆRINGSTIDSPUNKT.minusDays(1)) }
            }

        assertEquals(emptyList<Sykepengegrunnlag>(), alle)
    }

    @Test
    fun `finner grunnlaget med ID-en, også fra backfill`() {
        val grunnlag = lagre(FØDSELSNUMMER, SKJÆRINGSTIDSPUNKT)
        val backfill = grunnlag.somBackfill()
        sessionOf(TestDatabase.dataSource).use { session ->
            session.transaction { PgSykepengegrunnlagRepository(it).lagre(backfill, inntektsmeldinger = emptyList(), aOrdningsoppslag = null) }
        }
        lagre(FØDSELSNUMMER, SKJÆRINGSTIDSPUNKT)

        assertEquals(grunnlag.id, finnOrNull(grunnlag.id)?.id)
        assertEquals(Opphav.BACKFILL_SPLEIS, finnOrNull(backfill.id)?.opphav)
        assertNull(finnOrNull(Sykepengegrunnlag.Id(UUID.randomUUID())))
    }

    @Test
    fun `lagrer inntektsmeldingen én gang, og ett oppslag per grunnlag som bruker den`() {
        val mottatt = Instant.parse("2026-01-15T08:30:00Z")
        val inntektsmelding = lagInntektsmelding(mottattDato = mottatt)
        val første = Sykepengegrunnlag.fastsett(Identitetsnummer.fraString(FØDSELSNUMMER), SKJÆRINGSTIDSPUNKT, RETTIGHETSKATEGORI_ID, listOf(Arbeidsgiverinntekt.fraInntektsmelding(inntektsmelding, Arbeidsgiverårsak.SØKNAD)), Instant.now())
        val andre = Sykepengegrunnlag.fastsett(Identitetsnummer.fraString(FØDSELSNUMMER), SKJÆRINGSTIDSPUNKT.plusMonths(2), RETTIGHETSKATEGORI_ID, listOf(Arbeidsgiverinntekt.fraInntektsmelding(inntektsmelding.copy(hentet = Instant.now().plusSeconds(60)), Arbeidsgiverårsak.SØKNAD)), Instant.now())

        lagre(første, inntektsmeldinger = listOf(inntektsmelding))
        lagre(andre, inntektsmeldinger = listOf(inntektsmelding))

        assertEquals(
            listOf(
                TestDatabase.Inntektsmeldingrad(
                    internDokumentId = inntektsmelding.internDokumentId.uuid,
                    inntektsmeldingId = inntektsmelding.inntektsmeldingId.uuid,
                    orgnummer = inntektsmelding.orgnummer.verdi,
                    beregnetInntekt = BigDecimal("30000.00"),
                    mottattDato = mottatt,
                ),
            ),
            TestDatabase.inntektsmeldinger(),
        )
        val oppslag = TestDatabase.inntektsmeldingoppslag()
        assertEquals(listOf(første.id.uuid, andre.id.uuid), oppslag.map { it.first })
        assertTrue(oppslag[0].second < oppslag[1].second)
    }

    @Test
    fun `lagrer hele svaret fra a-ordningen, og skatteopplysningene til arbeidsgiveren peker på oppslaget`() {
        val a1 = lagOrganisasjonsnummer()
        val a2 = lagOrganisasjonsnummer()
        val svar = """{"arbeidsInntektMaaned": [{"aarMaaned": "2025-10"}]}"""
        val oppslag =
            AOrdningsoppslag(
                id = AOrdningsoppslag.Id(UUID.randomUUID()),
                måneder = YearMonth.of(2025, 10)..YearMonth.of(2025, 12),
                ainntektsfilter = "8-28Sykepenger",
                inntekter =
                    listOf(
                        AOrdningsinntekt(a1, Skatteopplysning(YearMonth.of(2025, 10), BigDecimal("30000"), Skatteopplysning.Inntekttype.LØNNSINNTEKT, "kontantytelse", "fastloenn")),
                        AOrdningsinntekt(a1, Skatteopplysning(YearMonth.of(2025, 12), BigDecimal("2000"), Skatteopplysning.Inntekttype.YTELSE_FRA_OFFENTLIGE, "kontantytelse", "sykepenger")),
                        AOrdningsinntekt(a2, Skatteopplysning(YearMonth.of(2025, 11), BigDecimal("10000"), Skatteopplysning.Inntekttype.LØNNSINNTEKT, "kontantytelse", "fastloenn")),
                    ),
                svar = svar,
                hentet = Instant.now(),
            )
        val grunnlag =
            Sykepengegrunnlag.fastsett(
                Identitetsnummer.fraString(FØDSELSNUMMER),
                SKJÆRINGSTIDSPUNKT,
                RETTIGHETSKATEGORI_ID,
                listOf(Arbeidsgiverinntekt.fraAOrdningen(Organisasjonsnummer.fraString(a1), oppslag, Arbeidsgiverårsak.SØKNAD)),
                Instant.now(),
            )

        lagre(grunnlag, aOrdningsoppslag = oppslag)

        val lagretOppslag = TestDatabase.aOrdningsoppslagrader().single()
        assertEquals(oppslag.id.uuid, lagretOppslag.id)
        assertEquals(FØDSELSNUMMER, lagretOppslag.fødselsnummer)
        assertEquals(YearMonth.of(2025, 10), lagretOppslag.førsteMåned)
        assertEquals(YearMonth.of(2025, 12), lagretOppslag.sisteMåned)
        assertEquals("8-28Sykepenger", lagretOppslag.ainntektsfilter)
        assertJsonEquals(svar, lagretOppslag.svar)
        assertEquals(listOf(oppslag.id.uuid), TestDatabase.arbeidsgivere().map { it.aOrdningsoppslagId })
        assertEquals(
            listOf(
                TestDatabase.Skatteopplysningsrad(grunnlag.id.uuid, a1, YearMonth.of(2025, 10), BigDecimal("30000.00"), "LØNNSINNTEKT", "kontantytelse", "fastloenn"),
                TestDatabase.Skatteopplysningsrad(grunnlag.id.uuid, a1, YearMonth.of(2025, 12), BigDecimal("2000.00"), "YTELSE_FRA_OFFENTLIGE", "kontantytelse", "sykepenger"),
            ),
            TestDatabase.skatteopplysninger(),
        )
        assertEquals(emptyList<TestDatabase.Inntektsmeldingrad>(), TestDatabase.inntektsmeldinger())
    }

    @Test
    fun `lagrer søknaden, de pensjonsgivende inntektene og lovreferansene for selvstendig næringsdrivende`() {
        val søknad =
            Søknad(
                internDokumentId = InternDokumentId(UUID.randomUUID()),
                søknadId = SøknadId(UUID.randomUUID()),
                pensjonsgivendeInntekter =
                    listOf(
                        PensjonsgivendeInntekt(2016, true, 60000, 40000, 400000, 0),
                        PensjonsgivendeInntekt(2015, true, 0, 0, 440000, 10000),
                        PensjonsgivendeInntekt(2014, false, 0, 0, 380000, 0),
                    ),
                hentet = Instant.now(),
            )
        val grunnlag = Sykepengegrunnlag.fastsettForSelvstendig(Identitetsnummer.fraString(FØDSELSNUMMER), LocalDate.of(2018, 6, 16), RETTIGHETSKATEGORI_ID, søknad, Instant.now())

        lagre(grunnlag)

        val id = grunnlag.id.uuid
        assertEquals(emptyList<TestDatabase.Arbeidsgiverrad>(), TestDatabase.arbeidsgivere())
        val selvstendig = TestDatabase.selvstendiginntekter().single()
        assertEquals(id, selvstendig.sykepengegrunnlagId)
        assertEquals(søknad.internDokumentId.uuid, selvstendig.søknadInternDokumentId)
        assertEquals(0, BigDecimal("478906").compareTo(selvstendig.fastsattÅrsinntekt))
        assertJsonEquals(
            """
            [
              {"inntektsår": 2016, "beløp": 500000, "gjennomsnittligG": 91740},
              {"inntektsår": 2015, "beløp": 450000, "gjennomsnittligG": 89502},
              {"inntektsår": 2014, "beløp": 380000, "gjennomsnittligG": 87328}
            ]
            """,
            selvstendig.pensjonsgivendeInntekter,
        )
        assertEquals(listOf(TestDatabase.Søknadsrad(søknad.internDokumentId.uuid, søknad.søknadId.uuid)), TestDatabase.søknader())
        val dokument = søknad.internDokumentId.uuid
        assertEquals(
            listOf(
                TestDatabase.PensjonsgivendeInntektsrad(dokument, 2014, false, 0, 0, 380000, 0),
                TestDatabase.PensjonsgivendeInntektsrad(dokument, 2015, true, 0, 0, 440000, 10000),
                TestDatabase.PensjonsgivendeInntektsrad(dokument, 2016, true, 60000, 40000, 400000, 0),
            ),
            TestDatabase.pensjonsgivendeInntekter(),
        )
        assertEquals(
            listOf(
                TestDatabase.Lovreferanserad(id, "folketrygdloven", "8-10", 2, 1, null, LocalDate.of(2020, 1, 1), "VILKAR_BEREGNET"),
                TestDatabase.Lovreferanserad(id, "folketrygdloven", "8-35", 2, null, null, LocalDate.of(2018, 12, 20), "VILKAR_BEREGNET"),
            ),
            TestDatabase.lovreferanser(),
        )
    }

    private fun lagre(
        grunnlag: Sykepengegrunnlag,
        inntektsmeldinger: List<Inntektsmelding> = emptyList(),
        aOrdningsoppslag: AOrdningsoppslag? = null,
    ) = sessionOf(TestDatabase.dataSource).use { session ->
        session.transaction { PgSykepengegrunnlagRepository(it).lagre(grunnlag, inntektsmeldinger, aOrdningsoppslag) }
    }

    private fun lagreBackfill(
        grunnlag: Sykepengegrunnlag,
        inntektsmeldinger: List<Inntektsmelding>,
        søknad: Søknad? = null,
    ) = sessionOf(TestDatabase.dataSource).use { session ->
        session.transaction { PgSykepengegrunnlagRepository(it).lagreBackfill(grunnlag, inntektsmeldinger, søknad) }
    }

    private fun lagBackfill(
        fastsattTidspunkt: Instant = Instant.parse("2026-02-01T10:00:00Z"),
        arbeidsgivere: List<Arbeidsgiverinntekt> = emptyList(),
        selvstendig: Selvstendiginntekt? = null,
        id: Sykepengegrunnlag.Id = Sykepengegrunnlag.Id(UUID.randomUUID()),
    ) = Sykepengegrunnlag.fraSpleis(
        id = id,
        fødselsnummer = Identitetsnummer.fraString(FØDSELSNUMMER),
        skjæringstidspunkt = SKJÆRINGSTIDSPUNKT,
        rettighetskategoriId = RETTIGHETSKATEGORI_ID,
        opphav = Opphav.BACKFILL_SPLEIS,
        arbeidsgivere = arbeidsgivere,
        selvstendig = selvstendig,
        grunnbeløp = BigDecimal("12345.67"),
        seksG = BigDecimal("74074.02"),
        beregningsgrunnlag = BigDecimal("360000.00"),
        sykepengegrunnlag = BigDecimal("360000.00"),
        er6GBegrenset = false,
        fastsattTidspunkt = fastsattTidspunkt,
    )

    private fun lagInntektsmelding(mottattDato: Instant = Instant.now()) =
        Inntektsmelding(
            internDokumentId = InternDokumentId(UUID.randomUUID()),
            inntektsmeldingId = InntektsmeldingId(UUID.randomUUID()),
            orgnummer = Organisasjonsnummer.fraString(lagOrganisasjonsnummer()),
            beregnetInntektMånedlig = BigDecimal("30000"),
            mottattDato = mottattDato,
            hentet = Instant.now(),
        )

    private fun finnOrNull(id: Sykepengegrunnlag.Id) =
        sessionOf(TestDatabase.dataSource).use { session ->
            session.transaction { PgSykepengegrunnlagRepository(it).finnOrNull(id) }
        }

    private fun finnEksisterendeIder(ider: Set<Sykepengegrunnlag.Id>) =
        sessionOf(TestDatabase.dataSource).use { session ->
            session.transaction { PgSykepengegrunnlagRepository(it).finnEksisterendeIder(ider) }
        }

    private fun Sykepengegrunnlag.somBackfill() =
        Sykepengegrunnlag.fraLagring(
            id = Sykepengegrunnlag.Id(UUID.randomUUID()),
            fødselsnummer = fødselsnummer,
            skjæringstidspunkt = skjæringstidspunkt,
            rettighetskategoriId = rettighetskategoriId,
            opphav = Opphav.BACKFILL_SPLEIS,
            arbeidsgivere = arbeidsgivere,
            selvstendig = selvstendig,
            grunnbeløp = grunnbeløp,
            seksG = seksG,
            beregningsgrunnlag = beregningsgrunnlag,
            sykepengegrunnlag = sykepengegrunnlag,
            er6GBegrenset = er6GBegrenset,
            lovreferanser = lovreferanser,
            fastsattTidspunkt = Instant.now(),
        )

    private fun lagArbeidsforholdoverstyring(
        orgnummer: Organisasjonsnummer,
        deaktivert: Boolean = true,
    ) = Arbeidsforholdoverstyring(orgnummer, deaktivert)

    private fun finnNyesteUtenomBackfillOrNull() =
        sessionOf(TestDatabase.dataSource).use { session ->
            session.transaction { PgSykepengegrunnlagRepository(it).finnNyesteUtenomBackfillOrNull(Identitetsnummer.fraString(FØDSELSNUMMER), SKJÆRINGSTIDSPUNKT) }
        }

    private fun lagre(
        fødselsnummer: String,
        skjæringstidspunkt: LocalDate,
    ): Sykepengegrunnlag {
        val inntektsmelding = lagInntektsmelding()
        val grunnlag =
            Sykepengegrunnlag.fastsett(
                fødselsnummer = Identitetsnummer.fraString(fødselsnummer),
                skjæringstidspunkt = skjæringstidspunkt,
                rettighetskategoriId = RettighetskategoriId(UUID.randomUUID()),
                arbeidsgivere = listOf(Arbeidsgiverinntekt.fraInntektsmelding(inntektsmelding, Arbeidsgiverårsak.SØKNAD)),
                nå = Instant.now(),
            )
        lagre(grunnlag, listOf(inntektsmelding))
        return grunnlag
    }

    private companion object {
        val FØDSELSNUMMER = lagIdentitetsnummer()
        val SKJÆRINGSTIDSPUNKT: LocalDate = LocalDate.of(2026, 1, 1)
        val RETTIGHETSKATEGORI_ID = RettighetskategoriId(UUID.randomUUID())
    }
}
