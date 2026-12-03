package no.nav.helse.sykepenger.sykepengegrunnlag.domain

import no.nav.sykepenger.libs.testing.testdata.lagIdentitetsnummer
import no.nav.sykepenger.libs.testing.testdata.lagOrganisasjonsnummer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID

internal class SykepengegrunnlagTest {
    private val pensjonsgivendeInntekterUnder6G =
        listOf(
            lagPensjonsgivendeInntekt(2016, 500000),
            lagPensjonsgivendeInntekt(2015, 450000),
            lagPensjonsgivendeInntekt(2014, 380000),
        )

    @Test
    fun `omregnet årsinntekt fra inntektsmeldingen er månedsinntekten ganget med tolv`() {
        val grunnlag = lagGrunnlag(lagArbeidsgiverinntekt(A1, månedlig = "30000"))

        assertBeløp("360000", grunnlag.arbeidsgivere.single().omregnetÅrsinntekt)
        assertBeløp("360000", grunnlag.beregningsgrunnlag)
        assertBeløp("360000", grunnlag.sykepengegrunnlag)
    }

    @Test
    fun `et nytt grunnlag kommer fra vilkårsprøving og er ikke en endring`() {
        val grunnlag = lagGrunnlag(lagArbeidsgiverinntekt(A1, månedlig = "30000"))

        assertEquals(Opphav.VILKÅRSPRØVING, grunnlag.opphav)
        assertEquals(emptyList<EndretSykepengegrunnlag>(), grunnlag.hendelser)
    }

    @Test
    fun `beregningsgrunnlaget er summen av omregnet årsinntekt hos alle arbeidsgiverne`() {
        val grunnlag = lagGrunnlag(lagArbeidsgiverinntekt(A1, månedlig = "20000"), lagArbeidsgiverinntekt(A2, månedlig = "15000.5"))

        assertEquals(listOf(A1, A2), grunnlag.arbeidsgivere.map { it.orgnummer })
        assertBeløp("240000", grunnlag.arbeidsgivere[0].omregnetÅrsinntekt)
        assertBeløp("180006", grunnlag.arbeidsgivere[1].omregnetÅrsinntekt)
        assertBeløp("420006", grunnlag.beregningsgrunnlag)
        assertBeløp("420006", grunnlag.sykepengegrunnlag)
        assertFalse(grunnlag.er6GBegrenset)
    }

    @Test
    fun `sykepengegrunnlaget begrenses til 6G`() {
        val grunnlag = lagGrunnlag(lagArbeidsgiverinntekt(A1, månedlig = "70000"), nå = NÅ)

        assertBeløp("840000", grunnlag.beregningsgrunnlag)
        assertBeløp("780960", grunnlag.seksG)
        assertBeløp("780960", grunnlag.sykepengegrunnlag)
        assertTrue(grunnlag.er6GBegrenset)
    }

    @Test
    fun `beregningsgrunnlag på nøyaktig 6G er ikke 6G-begrenset`() {
        val grunnlag = lagGrunnlag(lagArbeidsgiverinntekt(A1, månedlig = "49929"), skjæringstidspunkt = LocalDate.of(2019, 5, 1), nå = NÅ)

        assertBeløp("599148", grunnlag.beregningsgrunnlag)
        assertBeløp("599148", grunnlag.sykepengegrunnlag)
        assertFalse(grunnlag.er6GBegrenset)
    }

    @Test
    fun `sykepengegrunnlaget skal ikke rundes av - 6G-begrenset`() {
        val grunnlag = lagGrunnlag(lagArbeidsgiverinntekt(A1, månedlig = "46817"), skjæringstidspunkt = LocalDate.of(2018, 1, 1), nå = NÅ)

        assertBeløp("561804", grunnlag.seksG)
        assertBeløp("561804", grunnlag.sykepengegrunnlag)
    }

    @Test
    fun `sykepengegrunnlaget skal ikke rundes av - under 6G`() {
        val skjæringstidspunkt = LocalDate.of(2018, 1, 1)
        val oppslag =
            lagAOrdningsoppslag(
                listOf(
                    lagAOrdningsinntekt(A1, YearMonth.of(2017, 10), "5535.5"),
                    lagAOrdningsinntekt(A1, YearMonth.of(2017, 11), "5536"),
                    lagAOrdningsinntekt(A1, YearMonth.of(2017, 12), "5536"),
                ),
                skjæringstidspunkt = skjæringstidspunkt,
            )

        val grunnlag = lagGrunnlag(Arbeidsgiverinntekt.fraAOrdningen(A1, oppslag, Arbeidsgiverårsak.SØKNAD), skjæringstidspunkt = skjæringstidspunkt, nå = NÅ)

        assertBeløp("66430", grunnlag.sykepengegrunnlag)
    }

    @ParameterizedTest(name = "skjæringstidspunkt {0} gir grunnbeløpet {1} og 6G {2}")
    @CsvSource(
        "2019-04-30, 96883, 581298",
        "2019-05-01, 99858, 599148",
        "2020-05-01, 101351, 608106",
        "2025-04-30, 124028, 744168",
        "2025-05-01, 130160, 780960",
        "2026-05-01, 136549, 819294",
    )
    fun `grunnlaget fastsettes med grunnbeløpet som gjelder på skjæringstidspunktet`(
        skjæringstidspunkt: LocalDate,
        grunnbeløp: String,
        seksG: String,
    ) {
        val grunnlag = lagGrunnlag(lagArbeidsgiverinntekt(A1, månedlig = "100000"), skjæringstidspunkt = skjæringstidspunkt, nå = NÅ)

        assertBeløp(grunnbeløp, grunnlag.grunnbeløp)
        assertBeløp(seksG, grunnlag.seksG)
        assertBeløp(seksG, grunnlag.sykepengegrunnlag)
    }

    @Test
    fun `skjønnsfastsettelse gir et nytt grunnlag der beregningsgrunnlaget er summen av de skjønnsfastsatte beløpene`() {
        val forrige = lagGrunnlag(lagArbeidsgiverinntekt(A1, månedlig = "25000"), lagArbeidsgiverinntekt(A2, månedlig = "20000"))

        val nytt =
            forrige.skjønnsfastsett(
                skjønnsfastsettelseId = SKJØNNSFASTSETTELSE_ID,
                fastsettelser = listOf(lagSkjønnsfastsettelse(A1, "350000"), lagSkjønnsfastsettelse(A2, "250000")),
            )

        assertNotEquals(forrige.id, nytt.id)
        assertEquals(Opphav.SKJØNNSFASTSETTELSE, nytt.opphav)
        assertEquals(BigDecimal("600000"), nytt.beregningsgrunnlag)
        assertEquals(BigDecimal("600000"), nytt.sykepengegrunnlag)
        assertEquals(false, nytt.er6GBegrenset)
        assertEquals(
            listOf(
                Skjønnsfastsatt(SKJØNNSFASTSETTELSE_ID, BigDecimal("350000")),
                Skjønnsfastsatt(SKJØNNSFASTSETTELSE_ID, BigDecimal("250000")),
            ),
            nytt.arbeidsgivere.map { it.skjønnsfastsatt },
        )
        assertEquals(listOf(BigDecimal("300000"), BigDecimal("240000")), nytt.arbeidsgivere.map { it.omregnetÅrsinntekt })
    }

    @Test
    fun `skjønnsfastsettelse er en manuell vurdering som erstatter det forrige grunnlaget`() {
        val forrige = lagGrunnlag(lagArbeidsgiverinntekt(A1, månedlig = "25000"))

        val nytt = forrige.skjønnsfastsett(SKJØNNSFASTSETTELSE_ID, listOf(lagSkjønnsfastsettelse(A1, "350000")))

        assertEquals(
            listOf(
                EndretSykepengegrunnlag(
                    fødselsnummer = FØDSELSNUMMER,
                    skjæringstidspunkt = SKJÆRINGSTIDSPUNKT,
                    sykepengegrunnlagId = nytt.id,
                    forrigeSykepengegrunnlagId = forrige.id,
                    opphav = Opphav.SKJØNNSFASTSETTELSE,
                    manuellVurdering = true,
                ),
            ),
            nytt.hendelser,
        )
        assertEquals(emptyList<EndretSykepengegrunnlag>(), forrige.hendelser)
    }

    @Test
    fun `skjønnsfastsatt grunnlag begrenses til 6G med grunnbeløpet grunnlaget er fastsatt med`() {
        val forrige = lagGrunnlag(lagArbeidsgiverinntekt(A1, månedlig = "25000"))

        val nytt = forrige.skjønnsfastsett(SKJØNNSFASTSETTELSE_ID, listOf(lagSkjønnsfastsettelse(A1, "900000")))

        assertEquals(BigDecimal("900000"), nytt.beregningsgrunnlag)
        assertEquals(forrige.seksG, nytt.sykepengegrunnlag)
        assertEquals(forrige.grunnbeløp, nytt.grunnbeløp)
        assertEquals(true, nytt.er6GBegrenset)
    }

    @Test
    fun `alle arbeidsgiverne i grunnlaget må skjønnsfastsettes`() {
        val forrige = lagGrunnlag(lagArbeidsgiverinntekt(A1, månedlig = "25000"), lagArbeidsgiverinntekt(A2, månedlig = "20000"))

        assertThrows<IllegalStateException> { forrige.skjønnsfastsett(SKJØNNSFASTSETTELSE_ID, listOf(lagSkjønnsfastsettelse(A1, "350000"))) }
        assertThrows<IllegalStateException> {
            forrige.skjønnsfastsett(
                SKJØNNSFASTSETTELSE_ID,
                listOf(lagSkjønnsfastsettelse(A1, "350000"), lagSkjønnsfastsettelse(A2, "250000"), lagSkjønnsfastsettelse(A3, "100000")),
            )
        }
    }

    @Test
    fun `overstyring av inntekt gir et nytt grunnlag med overstyrt inntekt for arbeidsgiveren`() {
        val forrige = lagGrunnlag(lagArbeidsgiverinntekt(A1, månedlig = "25000"), lagArbeidsgiverinntekt(A2, månedlig = "20000"))

        val nytt =
            checkNotNull(
                forrige.overstyrInntekt(OVERSTYRING_ID, listOf(lagInntektsoverstyring(A1, "330000"), lagInntektsoverstyring(A2, "240000"))),
            )

        assertNotEquals(forrige.id, nytt.id)
        assertEquals(Opphav.OVERSTYRING_INNTEKT, nytt.opphav)
        assertEquals(listOf(OverstyrtInntekt(OVERSTYRING_ID, BigDecimal("330000")), null), nytt.arbeidsgivere.map { it.overstyrtInntekt })
        assertEquals(listOf(BigDecimal("300000"), BigDecimal("240000")), nytt.arbeidsgivere.map { it.omregnetÅrsinntekt })
        assertEquals(0, BigDecimal("570000").compareTo(nytt.beregningsgrunnlag))
        assertEquals(0, BigDecimal("570000").compareTo(nytt.sykepengegrunnlag))
        assertEquals(
            listOf(
                EndretSykepengegrunnlag(
                    fødselsnummer = FØDSELSNUMMER,
                    skjæringstidspunkt = SKJÆRINGSTIDSPUNKT,
                    sykepengegrunnlagId = nytt.id,
                    forrigeSykepengegrunnlagId = forrige.id,
                    opphav = Opphav.OVERSTYRING_INNTEKT,
                    manuellVurdering = true,
                ),
            ),
            nytt.hendelser,
        )
    }

    @Test
    fun `overstyring som ikke endrer inntekten gir ikke noe nytt grunnlag`() {
        val forrige = lagGrunnlag(lagArbeidsgiverinntekt(A1, månedlig = "25000"))

        assertEquals(null, forrige.overstyrInntekt(OVERSTYRING_ID, listOf(lagInntektsoverstyring(A1, "300000.00"))))
        assertEquals(null, forrige.overstyrInntekt(OVERSTYRING_ID, listOf(lagInntektsoverstyring(A3, "500000"))))
    }

    @Test
    fun `overstyring sammenligner med inntekten saksbehandler har overstyrt fra før`() {
        val overstyrt = checkNotNull(lagGrunnlag(lagArbeidsgiverinntekt(A1, månedlig = "25000")).overstyrInntekt(OVERSTYRING_ID, listOf(lagInntektsoverstyring(A1, "330000"))))
        val nyOverstyring = OverstyringId(UUID.randomUUID())

        assertEquals(null, overstyrt.overstyrInntekt(nyOverstyring, listOf(lagInntektsoverstyring(A1, "330000"))))
        val tilbake = checkNotNull(overstyrt.overstyrInntekt(nyOverstyring, listOf(lagInntektsoverstyring(A1, "300000"))))
        assertEquals(OverstyrtInntekt(nyOverstyring, BigDecimal("300000")), tilbake.arbeidsgivere.single().overstyrtInntekt)
    }

    @Test
    fun `overstyring av inntekten til én arbeidsgiver nullstiller skjønnsfastsettelsen for alle`() {
        val skjønnsfastsatt =
            lagGrunnlag(lagArbeidsgiverinntekt(A1, månedlig = "25000"), lagArbeidsgiverinntekt(A2, månedlig = "20000"))
                .skjønnsfastsett(SKJØNNSFASTSETTELSE_ID, listOf(lagSkjønnsfastsettelse(A1, "350000"), lagSkjønnsfastsettelse(A2, "250000")))

        val nytt = checkNotNull(skjønnsfastsatt.overstyrInntekt(OVERSTYRING_ID, listOf(lagInntektsoverstyring(A1, "330000"), lagInntektsoverstyring(A2, "240000"))))

        assertEquals(listOf(null, null), nytt.arbeidsgivere.map { it.skjønnsfastsatt })
        assertEquals(0, BigDecimal("570000").compareTo(nytt.beregningsgrunnlag))
    }

    @Test
    fun `overstyring som ikke endrer inntekten beholder skjønnsfastsettelsen`() {
        val skjønnsfastsatt =
            lagGrunnlag(lagArbeidsgiverinntekt(A1, månedlig = "25000"))
                .skjønnsfastsett(SKJØNNSFASTSETTELSE_ID, listOf(lagSkjønnsfastsettelse(A1, "350000")))

        assertEquals(null, skjønnsfastsatt.overstyrInntekt(OVERSTYRING_ID, listOf(lagInntektsoverstyring(A1, "300000"))))
    }

    @Test
    fun `overstyrt inntekt over 6G begrenses med grunnbeløpet grunnlaget er fastsatt med`() {
        val forrige = lagGrunnlag(lagArbeidsgiverinntekt(A1, månedlig = "25000"))

        val nytt = checkNotNull(forrige.overstyrInntekt(OVERSTYRING_ID, listOf(lagInntektsoverstyring(A1, "900000"))))

        assertEquals(0, BigDecimal("900000").compareTo(nytt.beregningsgrunnlag))
        assertEquals(forrige.seksG, nytt.sykepengegrunnlag)
        assertEquals(forrige.grunnbeløp, nytt.grunnbeløp)
        assertEquals(true, nytt.er6GBegrenset)
    }

    @Test
    fun `deaktivering gir et nytt grunnlag der arbeidsforholdet er med som deaktivert, med fastsatt årsinntekt 0`() {
        val forrige = lagGrunnlag(lagArbeidsgiverinntekt(A1, månedlig = "25000"), lagArbeidsgiverinntekt(A2, månedlig = "20000"))

        val nytt = checkNotNull(forrige.overstyrArbeidsforhold(listOf(lagArbeidsforholdoverstyring(A2, deaktivert = true))))

        assertNotEquals(forrige.id, nytt.id)
        assertEquals(Opphav.OVERSTYRING_ARBEIDSFORHOLD, nytt.opphav)
        assertEquals(listOf(false, true), nytt.arbeidsgivere.map { it.deaktivert })
        assertEquals(0, BigDecimal("300000").compareTo(nytt.arbeidsgivere[0].fastsattÅrsinntekt))
        assertEquals(0, BigDecimal.ZERO.compareTo(nytt.arbeidsgivere[1].fastsattÅrsinntekt))
        assertEquals(0, BigDecimal("240000").compareTo(nytt.arbeidsgivere[1].omregnetÅrsinntekt))
        assertEquals(0, BigDecimal("300000").compareTo(nytt.beregningsgrunnlag))
        assertEquals(0, BigDecimal("300000").compareTo(nytt.sykepengegrunnlag))
        assertEquals(
            listOf(
                EndretSykepengegrunnlag(
                    fødselsnummer = FØDSELSNUMMER,
                    skjæringstidspunkt = SKJÆRINGSTIDSPUNKT,
                    sykepengegrunnlagId = nytt.id,
                    forrigeSykepengegrunnlagId = forrige.id,
                    opphav = Opphav.OVERSTYRING_ARBEIDSFORHOLD,
                    manuellVurdering = true,
                ),
            ),
            nytt.hendelser,
        )
    }

    @Test
    fun `aktivering teller arbeidsforholdet med igjen, med inntekten saksbehandler har overstyrt`() {
        val deaktivert =
            checkNotNull(
                checkNotNull(
                    lagGrunnlag(lagArbeidsgiverinntekt(A1, månedlig = "25000"), lagArbeidsgiverinntekt(A2, månedlig = "20000"))
                        .overstyrInntekt(OVERSTYRING_ID, listOf(lagInntektsoverstyring(A2, "250000"))),
                ).overstyrArbeidsforhold(listOf(lagArbeidsforholdoverstyring(A2, deaktivert = true))),
            )

        val aktivert = checkNotNull(deaktivert.overstyrArbeidsforhold(listOf(lagArbeidsforholdoverstyring(A2, deaktivert = false))))

        assertEquals(listOf(false, false), aktivert.arbeidsgivere.map { it.deaktivert })
        assertEquals(0, BigDecimal("300000").compareTo(aktivert.arbeidsgivere[0].fastsattÅrsinntekt))
        assertEquals(0, BigDecimal("250000").compareTo(aktivert.arbeidsgivere[1].fastsattÅrsinntekt))
        assertEquals(0, BigDecimal("550000").compareTo(aktivert.beregningsgrunnlag))
    }

    @Test
    fun `overstyring som ikke endrer noe arbeidsforhold i grunnlaget gir ikke noe nytt grunnlag`() {
        val forrige = lagGrunnlag(lagArbeidsgiverinntekt(A1, månedlig = "25000"), lagArbeidsgiverinntekt(A2, månedlig = "20000"))
        val deaktivert = checkNotNull(forrige.overstyrArbeidsforhold(listOf(lagArbeidsforholdoverstyring(A2, deaktivert = true))))

        assertEquals(null, forrige.overstyrArbeidsforhold(listOf(lagArbeidsforholdoverstyring(A2, deaktivert = false))))
        assertEquals(null, deaktivert.overstyrArbeidsforhold(listOf(lagArbeidsforholdoverstyring(A2, deaktivert = true))))
        assertEquals(null, forrige.overstyrArbeidsforhold(listOf(lagArbeidsforholdoverstyring(A3, deaktivert = true))))
    }

    @Test
    fun `overstyring av arbeidsforhold nullstiller skjønnsfastsettelsen for alle`() {
        val skjønnsfastsatt =
            lagGrunnlag(lagArbeidsgiverinntekt(A1, månedlig = "25000"), lagArbeidsgiverinntekt(A2, månedlig = "20000"))
                .skjønnsfastsett(SKJØNNSFASTSETTELSE_ID, listOf(lagSkjønnsfastsettelse(A1, "350000"), lagSkjønnsfastsettelse(A2, "250000")))

        val nytt = checkNotNull(skjønnsfastsatt.overstyrArbeidsforhold(listOf(lagArbeidsforholdoverstyring(A2, deaktivert = true))))

        assertEquals(listOf(null, null), nytt.arbeidsgivere.map { it.skjønnsfastsatt })
        assertEquals(0, BigDecimal("300000").compareTo(nytt.beregningsgrunnlag))
    }

    @Test
    fun `overstyring av inntekt endrer ikke deaktiverte arbeidsforhold`() {
        val deaktivert =
            checkNotNull(
                lagGrunnlag(lagArbeidsgiverinntekt(A1, månedlig = "25000"), lagArbeidsgiverinntekt(A2, månedlig = "20000"))
                    .overstyrArbeidsforhold(listOf(lagArbeidsforholdoverstyring(A2, deaktivert = true))),
            )

        assertEquals(null, deaktivert.overstyrInntekt(OVERSTYRING_ID, listOf(lagInntektsoverstyring(A2, "250000"))))
    }

    @Test
    fun `skjønnsfastsettelse gjelder bare de aktive arbeidsforholdene`() {
        val deaktivert =
            checkNotNull(
                lagGrunnlag(lagArbeidsgiverinntekt(A1, månedlig = "25000"), lagArbeidsgiverinntekt(A2, månedlig = "20000"))
                    .overstyrArbeidsforhold(listOf(lagArbeidsforholdoverstyring(A2, deaktivert = true))),
            )

        val nytt = deaktivert.skjønnsfastsett(SKJØNNSFASTSETTELSE_ID, listOf(lagSkjønnsfastsettelse(A1, "350000")))

        assertEquals(listOf(Skjønnsfastsatt(SKJØNNSFASTSETTELSE_ID, BigDecimal("350000")), null), nytt.arbeidsgivere.map { it.skjønnsfastsatt })
        assertEquals(listOf(false, true), nytt.arbeidsgivere.map { it.deaktivert })
        assertEquals(0, BigDecimal("350000").compareTo(nytt.beregningsgrunnlag))
        assertThrows<IllegalStateException> {
            deaktivert.skjønnsfastsett(SKJØNNSFASTSETTELSE_ID, listOf(lagSkjønnsfastsettelse(A1, "350000"), lagSkjønnsfastsettelse(A2, "250000")))
        }
    }

    @Test
    fun `finner arbeidsforholdene i overstyringen som ikke er i grunnlaget`() {
        val grunnlag = lagGrunnlag(lagArbeidsgiverinntekt(A1, månedlig = "25000"))

        assertEquals(listOf(A3), grunnlag.ukjenteArbeidsforhold(listOf(lagArbeidsforholdoverstyring(A1), lagArbeidsforholdoverstyring(A3))))
        assertEquals(emptyList<Organisasjonsnummer>(), grunnlag.ukjenteArbeidsforhold(listOf(lagArbeidsforholdoverstyring(A1))))
    }

    @Test
    fun `grunnlaget gjenbrukes når behovet er det samme`() {
        val grunnlag = lagGrunnlag(lagArbeidsgiverinntekt(A1, månedlig = "25000"), lagArbeidsgiverinntekt(A2, månedlig = "20000"))

        assertTrue(grunnlag.kanGjenbrukesFor(lagBehov(grunnlag)))
    }

    @Test
    fun `rekkefølgen på arbeidsgiverne i behovet spiller ingen rolle`() {
        val grunnlag = lagGrunnlag(lagArbeidsgiverinntekt(A1, månedlig = "25000"), lagArbeidsgiverinntekt(A2, månedlig = "20000"))
        val behov = lagBehov(grunnlag)

        assertTrue(grunnlag.kanGjenbrukesFor(lagBehov(grunnlag, arbeidsgivere = behov.arbeidsgivere.reversed())))
    }

    @Test
    fun `grunnlaget gjenbrukes ikke når ett felt i behovet er ulikt`() {
        val grunnlag = lagGrunnlag(lagArbeidsgiverinntekt(A1, månedlig = "25000"), lagArbeidsgiverinntekt(A2, månedlig = "20000"))
        val arbeidsgivere = lagBehov(grunnlag).arbeidsgivere
        val (første, andre) = arbeidsgivere

        assertFalse(grunnlag.kanGjenbrukesFor(lagBehov(grunnlag, fødselsnummer = Identitetsnummer.fraString(lagIdentitetsnummer()))))
        assertFalse(grunnlag.kanGjenbrukesFor(lagBehov(grunnlag, skjæringstidspunkt = SKJÆRINGSTIDSPUNKT.plusDays(1))))
        assertFalse(grunnlag.kanGjenbrukesFor(lagBehov(grunnlag, rettighetskategoriId = RettighetskategoriId(UUID.randomUUID()))))
        assertFalse(grunnlag.kanGjenbrukesFor(lagBehov(grunnlag, arbeidsgivere = listOf(første.copy(orgnummer = A3), andre))))
        assertFalse(
            grunnlag.kanGjenbrukesFor(
                lagBehov(grunnlag, arbeidsgivere = listOf(første.copy(inntektskilde = Inntektskilde.A_ORDNINGEN, inntektsmeldingInternDokumentId = null), andre)),
            ),
        )
        assertFalse(
            grunnlag.kanGjenbrukesFor(
                lagBehov(grunnlag, arbeidsgivere = listOf(første.copy(inntektsmeldingInternDokumentId = InternDokumentId(UUID.randomUUID())), andre)),
            ),
        )
        assertFalse(grunnlag.kanGjenbrukesFor(lagBehov(grunnlag, arbeidsgivere = listOf(første.copy(årsak = Arbeidsgiverårsak.GHOST), andre))))
        assertFalse(grunnlag.kanGjenbrukesFor(lagBehov(grunnlag, arbeidsgivere = listOf(første))))
        assertFalse(
            grunnlag.kanGjenbrukesFor(
                lagBehov(grunnlag, arbeidsgivere = arbeidsgivere + Sykepengegrunnlagsbehov.Arbeidsgiver(A3, Inntektskilde.A_ORDNINGEN, null, Arbeidsgiverårsak.GHOST)),
            ),
        )
    }

    @Test
    fun `grunnlaget for selvstendig næringsdrivende gjenbrukes bare når søknaden er den samme`() {
        val grunnlag =
            Sykepengegrunnlag.fastsettForSelvstendig(
                fødselsnummer = FØDSELSNUMMER,
                skjæringstidspunkt = SKJÆRINGSTIDSPUNKT,
                rettighetskategoriId = RettighetskategoriId(UUID.randomUUID()),
                søknad = lagSøknad(),
                nå = Instant.now(),
            )

        assertTrue(grunnlag.kanGjenbrukesFor(lagBehov(grunnlag)))
        assertFalse(grunnlag.kanGjenbrukesFor(lagBehov(grunnlag, søknadInternDokumentId = InternDokumentId(UUID.randomUUID()))))
        assertFalse(
            grunnlag.kanGjenbrukesFor(
                lagBehov(
                    grunnlag,
                    arbeidsgivere = listOf(Sykepengegrunnlagsbehov.Arbeidsgiver(A1, Inntektskilde.A_ORDNINGEN, null, Arbeidsgiverårsak.SØKNAD)),
                    søknadInternDokumentId = null,
                ),
            ),
        )
    }

    @Test
    fun `bare grunnlag fra vilkårsprøving gjenbrukes`() {
        val vilkårsprøving = lagGrunnlag(lagArbeidsgiverinntekt(A1, månedlig = "25000"))
        val skjønnsfastsatt = vilkårsprøving.skjønnsfastsett(SKJØNNSFASTSETTELSE_ID, listOf(lagSkjønnsfastsettelse(A1, "350000")))

        assertFalse(skjønnsfastsatt.kanGjenbrukesFor(lagBehov(skjønnsfastsatt)))
    }

    @Test
    fun `grunnbeløpsregulering gir et nytt grunnlag med riktig grunnbeløp og 6G`() {
        val forrige = lagGrunnlagMedGammeltGrunnbeløp(lagArbeidsgiverinntekt(A1, månedlig = "50000"))
        assertEquals(BigDecimal("99858"), forrige.grunnbeløp)
        assertEquals(true, forrige.er6GBegrenset)

        val nytt = checkNotNull(forrige.grunnbeløpsreguler(nå = NÅ))

        assertNotEquals(forrige.id, nytt.id)
        assertEquals(Opphav.GRUNNBELØPSREGULERING, nytt.opphav)
        assertEquals(BigDecimal("101351"), nytt.grunnbeløp)
        assertEquals(BigDecimal("608106"), nytt.seksG)
        assertEquals(BigDecimal("600000"), nytt.beregningsgrunnlag)
        assertEquals(BigDecimal("600000"), nytt.sykepengegrunnlag)
        assertEquals(false, nytt.er6GBegrenset)
    }

    @Test
    fun `grunnbeløpsregulering gir ikke noe nytt grunnlag når grunnbeløpet allerede er riktig`() {
        val grunnlag = lagGrunnlag(lagArbeidsgiverinntekt(A1, månedlig = "50000"))

        assertEquals(null, grunnlag.grunnbeløpsreguler(nå = NÅ))
    }

    @Test
    fun `grunnbeløpsregulering beholder overstyringer, skjønnsfastsettelse og deaktiverte arbeidsforhold`() {
        val forrige =
            checkNotNull(
                lagGrunnlagMedGammeltGrunnbeløp(
                    lagArbeidsgiverinntekt(A1, månedlig = "40000"),
                    lagArbeidsgiverinntekt(A2, månedlig = "20000"),
                    lagArbeidsgiverinntekt(A3, månedlig = "10000"),
                ).overstyrInntekt(OVERSTYRING_ID, listOf(lagInntektsoverstyring(A1, "500000"))),
            ).let { checkNotNull(it.overstyrArbeidsforhold(listOf(lagArbeidsforholdoverstyring(A3)))) }
                .skjønnsfastsett(SKJØNNSFASTSETTELSE_ID, listOf(lagSkjønnsfastsettelse(A1, "450000"), lagSkjønnsfastsettelse(A2, "200000")))

        val nytt = checkNotNull(forrige.grunnbeløpsreguler(nå = NÅ))

        assertEquals(forrige.arbeidsgivere, nytt.arbeidsgivere)
        assertEquals(BigDecimal("650000"), nytt.beregningsgrunnlag)
        assertEquals(BigDecimal("608106"), nytt.sykepengegrunnlag)
        assertEquals(true, nytt.er6GBegrenset)
    }

    @Test
    fun `endringer beholder årsaken per arbeidsgiver`() {
        val forrige =
            lagGrunnlagMedGammeltGrunnbeløp(
                lagArbeidsgiverinntekt(A1, månedlig = "40000"),
                lagArbeidsgiverinntekt(A2, månedlig = "20000", årsak = Arbeidsgiverårsak.GHOST),
            )
        val forventet = mapOf(A1 to Arbeidsgiverårsak.SØKNAD, A2 to Arbeidsgiverårsak.GHOST)

        val endringer =
            listOf(
                checkNotNull(forrige.overstyrInntekt(OVERSTYRING_ID, listOf(lagInntektsoverstyring(A2, "300000")))),
                checkNotNull(forrige.overstyrArbeidsforhold(listOf(lagArbeidsforholdoverstyring(A2)))),
                forrige.skjønnsfastsett(SKJØNNSFASTSETTELSE_ID, listOf(lagSkjønnsfastsettelse(A1, "450000"), lagSkjønnsfastsettelse(A2, "200000"))),
                checkNotNull(forrige.grunnbeløpsreguler(nå = NÅ)),
            )

        endringer.forEach { assertEquals(forventet, it.arbeidsgivere.associate { arbeidsgiver -> arbeidsgiver.orgnummer to arbeidsgiver.årsak }) }
    }

    @Test
    fun `grunnbeløpsregulering er ikke en manuell vurdering`() {
        val forrige = lagGrunnlagMedGammeltGrunnbeløp(lagArbeidsgiverinntekt(A1, månedlig = "50000"))

        val nytt = checkNotNull(forrige.grunnbeløpsreguler(nå = NÅ))

        assertEquals(
            listOf(
                EndretSykepengegrunnlag(
                    fødselsnummer = FØDSELSNUMMER,
                    skjæringstidspunkt = SKJÆRINGSTIDSPUNKT_2020,
                    sykepengegrunnlagId = nytt.id,
                    forrigeSykepengegrunnlagId = forrige.id,
                    opphav = Opphav.GRUNNBELØPSREGULERING,
                    manuellVurdering = false,
                ),
            ),
            nytt.hendelser,
        )
    }

    @Test
    fun `grunnbeløpsregulering fastsetter grunnlaget for selvstendig næringsdrivende på nytt med riktig grunnbeløp`() {
        val forrige =
            Sykepengegrunnlag.fastsettForSelvstendig(
                fødselsnummer = FØDSELSNUMMER,
                skjæringstidspunkt = SKJÆRINGSTIDSPUNKT_2020,
                rettighetskategoriId = RettighetskategoriId(UUID.randomUUID()),
                søknad = lagSøknad(listOf(lagPensjonsgivendeInntekt(år = 2019))),
                nå = FØR_GRUNNBELØPET_2020_FIKK_VIRKNING,
            )
        assertEquals(BigDecimal("168338"), forrige.beregningsgrunnlag)

        val nytt = checkNotNull(forrige.grunnbeløpsreguler(nå = NÅ))

        val selvstendig = checkNotNull(nytt.selvstendig)
        assertEquals(BigDecimal("101351"), selvstendig.anvendtGrunnbeløp)
        assertEquals(BigDecimal("170855"), selvstendig.fastsattÅrsinntekt)
        assertEquals(BigDecimal("170855"), nytt.beregningsgrunnlag)
        assertEquals(BigDecimal("170855"), nytt.sykepengegrunnlag)
        assertEquals(BigDecimal("608106"), nytt.seksG)
    }

    @Test
    fun `omregnet årsinntekt fra a-ordningen er snittet av de tre månedene før skjæringstidspunktet ganget med tolv`() {
        val oppslag =
            lagAOrdningsoppslag(
                listOf(
                    lagAOrdningsinntekt(A1, YearMonth.of(2025, 10), "30000"),
                    lagAOrdningsinntekt(A1, YearMonth.of(2025, 11), "31000.50"),
                    lagAOrdningsinntekt(A1, YearMonth.of(2025, 12), "2000"),
                    lagAOrdningsinntekt(A1, YearMonth.of(2025, 12), "29000"),
                    lagAOrdningsinntekt(A2, YearMonth.of(2025, 12), "50000"),
                ),
            )

        val arbeidsgiver = Arbeidsgiverinntekt.fraAOrdningen(A1, oppslag, Arbeidsgiverårsak.SØKNAD)

        assertEquals(Inntektskilde.A_ORDNINGEN, arbeidsgiver.inntektskilde)
        assertEquals(oppslag.id, arbeidsgiver.aOrdningsoppslagId)
        assertEquals(listOf("30000", "31000.50", "2000", "29000").map(::BigDecimal), arbeidsgiver.skatteopplysninger.map { it.beløp })
        assertBeløp("368002", arbeidsgiver.omregnetÅrsinntekt)
        assertBeløp("368002", lagGrunnlag(arbeidsgiver).beregningsgrunnlag)
    }

    @Test
    fun `deler alltid på tre måneder, også når a-ordningen bare har inntekt for noen av dem`() {
        val oppslag =
            lagAOrdningsoppslag(
                listOf(
                    lagAOrdningsinntekt(A1, YearMonth.of(2025, 12), "30000"),
                    lagAOrdningsinntekt(A2, YearMonth.of(2025, 11), "10000"),
                    lagAOrdningsinntekt(A2, YearMonth.of(2025, 12), "10000.01"),
                ),
            )

        assertBeløp("120000", Arbeidsgiverinntekt.fraAOrdningen(A1, oppslag, Arbeidsgiverårsak.SØKNAD).omregnetÅrsinntekt)
        assertBeløp("80000.04", Arbeidsgiverinntekt.fraAOrdningen(A2, oppslag, Arbeidsgiverårsak.SØKNAD).omregnetÅrsinntekt)
    }

    @Test
    fun `inntekten er 0 når a-ordningen ikke har noen inntekt for arbeidsgiveren`() {
        val oppslag = lagAOrdningsoppslag()

        val arbeidsgiver = Arbeidsgiverinntekt.fraAOrdningen(A2, oppslag, Arbeidsgiverårsak.SØKNAD)

        assertBeløp("0", arbeidsgiver.omregnetÅrsinntekt)
        assertEquals(emptyList<Skatteopplysning>(), arbeidsgiver.skatteopplysninger)
        assertEquals(oppslag.id, arbeidsgiver.aOrdningsoppslagId)
    }

    @Test
    fun `det er summen fra a-ordningen som settes til 0 når den er negativ, ikke hver måned for seg`() {
        val oppslag =
            lagAOrdningsoppslag(
                listOf(
                    lagAOrdningsinntekt(A1, YearMonth.of(2025, 11), "1000"),
                    lagAOrdningsinntekt(A1, YearMonth.of(2025, 12), "-5000"),
                ),
            )

        assertBeløp("0", Arbeidsgiverinntekt.fraAOrdningen(A1, oppslag, Arbeidsgiverårsak.SØKNAD).omregnetÅrsinntekt)
    }

    @Test
    fun `teller negative beløp som 0 kr`() {
        val oppslag =
            lagAOrdningsoppslag(
                listOf(lagAOrdningsinntekt(A1, YearMonth.of(2018, 3), "-1500")),
                skjæringstidspunkt = LocalDate.of(2018, 4, 10),
            )

        assertBeløp("0", Arbeidsgiverinntekt.fraAOrdningen(A1, oppslag, Arbeidsgiverårsak.SØKNAD).omregnetÅrsinntekt)
    }

    @Test
    fun `fastsatt årsinntekt under 6G`() {
        val grunnlag = lagGrunnlagForSelvstendig(pensjonsgivendeInntekterUnder6G, skjæringstidspunkt = LocalDate.of(2018, 6, 16))

        val selvstendig = checkNotNull(grunnlag.selvstendig)
        assertBeløp("96883", selvstendig.anvendtGrunnbeløp)
        assertBeløp("478906", selvstendig.fastsattÅrsinntekt)
        assertBeløp("478906", grunnlag.beregningsgrunnlag)
        assertBeløp("478906", grunnlag.sykepengegrunnlag)
        assertFalse(grunnlag.er6GBegrenset)
    }

    @Test
    fun `hver årsinntekt for selvstendig næringsdrivende lagres med snittet av grunnbeløpet det året`() {
        val grunnlag = lagGrunnlagForSelvstendig(pensjonsgivendeInntekterUnder6G, skjæringstidspunkt = LocalDate.of(2018, 6, 16))

        assertEquals(
            listOf(
                Selvstendiginntekt.Årsinntekt(2016, 500000, gjennomsnittligG = 91740),
                Selvstendiginntekt.Årsinntekt(2015, 450000, gjennomsnittligG = 89502),
                Selvstendiginntekt.Årsinntekt(2014, 380000, gjennomsnittligG = 87328),
            ),
            checkNotNull(grunnlag.selvstendig).årsinntekter,
        )
    }

    @Test
    fun `fastsatt årsinntekt over 6G`() {
        val grunnlag =
            lagGrunnlagForSelvstendig(
                listOf(
                    lagPensjonsgivendeInntekt(2016, 670000),
                    lagPensjonsgivendeInntekt(2015, 590000),
                    lagPensjonsgivendeInntekt(2014, 490000),
                ),
                skjæringstidspunkt = LocalDate.of(2018, 5, 12),
            )

        assertBeløp("629943", checkNotNull(grunnlag.selvstendig).fastsattÅrsinntekt)
        assertBeløp("589138", grunnlag.beregningsgrunnlag)
        assertBeløp("581298", grunnlag.sykepengegrunnlag)
        assertTrue(grunnlag.er6GBegrenset)
    }

    @Test
    fun `fastsatt årsinntekt over 12G`() {
        val grunnlag =
            lagGrunnlagForSelvstendig(
                listOf(
                    lagPensjonsgivendeInntekt(2016, 1500000),
                    lagPensjonsgivendeInntekt(2015, 0),
                    lagPensjonsgivendeInntekt(2014, 0),
                ),
                skjæringstidspunkt = LocalDate.of(2018, 5, 12),
            )

        assertBeløp("528030", checkNotNull(grunnlag.selvstendig).fastsattÅrsinntekt)
        assertBeløp("258354", grunnlag.beregningsgrunnlag)
        assertBeløp("258354", grunnlag.sykepengegrunnlag)
    }

    @Test
    fun `selvstendig næringsdrivende kan ikke ha mer enn tre inntekter`() {
        assertThrows<IllegalStateException> {
            lagGrunnlagForSelvstendig(
                listOf(
                    lagPensjonsgivendeInntekt(år = 2024),
                    lagPensjonsgivendeInntekt(år = 2023),
                    lagPensjonsgivendeInntekt(år = 2022),
                    lagPensjonsgivendeInntekt(år = 2021),
                ),
            )
        }
    }

    @Test
    fun `selvstendig næringsdrivende kan ikke ha flere inntekter for samme år`() {
        assertThrows<IllegalStateException> {
            lagGrunnlagForSelvstendig(listOf(lagPensjonsgivendeInntekt(år = 2024), lagPensjonsgivendeInntekt(år = 2024)))
        }
    }

    @Test
    fun `inntektene til selvstendig næringsdrivende må være for år som kommer etter hverandre`() {
        assertThrows<IllegalStateException> {
            lagGrunnlagForSelvstendig(listOf(lagPensjonsgivendeInntekt(år = 2024), lagPensjonsgivendeInntekt(år = 2022)))
        }
    }

    @Test
    fun `grunnlaget må ha arbeidsgivere eller selvstendig næringsdrivende`() {
        assertThrows<IllegalStateException> { lagGrunnlag() }
    }

    @Test
    fun `grunnlaget kan ikke ha både arbeidsgivere og selvstendig næringsdrivende`() {
        val arbeidstaker = lagGrunnlag(lagArbeidsgiverinntekt(A1, månedlig = "30000"))
        val selvstendig = lagGrunnlagForSelvstendig()

        assertThrows<IllegalStateException> {
            Sykepengegrunnlag.fraLagring(
                id = arbeidstaker.id,
                fødselsnummer = arbeidstaker.fødselsnummer,
                skjæringstidspunkt = arbeidstaker.skjæringstidspunkt,
                rettighetskategoriId = arbeidstaker.rettighetskategoriId,
                opphav = arbeidstaker.opphav,
                arbeidsgivere = arbeidstaker.arbeidsgivere,
                selvstendig = selvstendig.selvstendig,
                grunnbeløp = arbeidstaker.grunnbeløp,
                seksG = arbeidstaker.seksG,
                beregningsgrunnlag = arbeidstaker.beregningsgrunnlag,
                sykepengegrunnlag = arbeidstaker.sykepengegrunnlag,
                er6GBegrenset = arbeidstaker.er6GBegrenset,
                lovreferanser = arbeidstaker.lovreferanser,
                fastsattTidspunkt = arbeidstaker.fastsattTidspunkt,
            )
        }
    }

    @Test
    fun `grunnlaget kan ikke ha samme arbeidsgiver to ganger`() {
        assertThrows<IllegalStateException> {
            lagGrunnlag(lagArbeidsgiverinntekt(A1, månedlig = "30000"), lagArbeidsgiverinntekt(A1, månedlig = "20000"))
        }
    }

    @Test
    fun `grunnlag fra inntektsmelding har lovreferansen til § 8-10`() {
        val grunnlag = lagGrunnlag(lagArbeidsgiverinntekt(A1, månedlig = "30000"))

        assertEquals(
            listOf(Lovreferanse("folketrygdloven", "8-10", 2, 1, null, LocalDate.of(2020, 1, 1), "VILKAR_BEREGNET")),
            grunnlag.lovreferanser,
        )
    }

    @Test
    fun `grunnlag med inntekt fra a-ordningen har også lovreferansen til § 8-28`() {
        val oppslag = lagAOrdningsoppslag(listOf(lagAOrdningsinntekt(A2)))

        val grunnlag = lagGrunnlag(lagArbeidsgiverinntekt(A1, månedlig = "30000"), Arbeidsgiverinntekt.fraAOrdningen(A2, oppslag, Arbeidsgiverårsak.SØKNAD))

        assertEquals(
            listOf(
                Lovreferanse("folketrygdloven", "8-28", 3, null, "a", LocalDate.of(2019, 1, 1), "VILKAR_BEREGNET"),
                Lovreferanse("folketrygdloven", "8-10", 2, 1, null, LocalDate.of(2020, 1, 1), "VILKAR_BEREGNET"),
            ),
            grunnlag.lovreferanser,
        )
    }

    @Test
    fun `grunnlag for selvstendig næringsdrivende har også lovreferansen til § 8-35`() {
        val grunnlag = lagGrunnlagForSelvstendig()

        assertEquals(
            listOf(
                Lovreferanse("folketrygdloven", "8-10", 2, 1, null, LocalDate.of(2020, 1, 1), "VILKAR_BEREGNET"),
                Lovreferanse("folketrygdloven", "8-35", 2, null, null, LocalDate.of(2018, 12, 20), "VILKAR_BEREGNET"),
            ),
            grunnlag.lovreferanser,
        )
    }

    @Test
    fun `ser bort fra inntekter i a-ordningen utenfor de tre månedene før skjæringstidspunktet`() {
        val oppslag =
            lagAOrdningsoppslag(
                listOf(
                    lagAOrdningsinntekt(A1, YearMonth.of(2018, 4), "10000"),
                    lagAOrdningsinntekt(A1, YearMonth.of(2018, 3), "3000"),
                    lagAOrdningsinntekt(A1, YearMonth.of(2018, 2), "1500"),
                    lagAOrdningsinntekt(A1, YearMonth.of(2018, 1), "1500"),
                    lagAOrdningsinntekt(A1, YearMonth.of(2017, 12), "10000"),
                ),
                skjæringstidspunkt = LocalDate.of(2018, 4, 10),
            )

        val arbeidsgiver = Arbeidsgiverinntekt.fraAOrdningen(A1, oppslag, Arbeidsgiverårsak.SØKNAD)

        assertBeløp("24000", arbeidsgiver.omregnetÅrsinntekt)
    }

    @Test
    fun `korrigert inntektsmelding med nytt beløp gir et nytt grunnlag med inntekten fra inntektsmeldingen`() {
        val forrige = lagGrunnlag(lagArbeidsgiverinntekt(A1, månedlig = "25000"), lagArbeidsgiverinntekt(A2, månedlig = "20000"))
        val inntektsmelding = lagInntektsmelding(A1, månedlig = "27500")

        val nytt = checkNotNull(forrige.korrigerInntektsmelding(inntektsmelding))

        assertNotEquals(forrige.id, nytt.id)
        assertEquals(Opphav.KORRIGERT_INNTEKTSMELDING, nytt.opphav)
        val a1 = nytt.arbeidsgivere.single { it.orgnummer == A1 }
        assertEquals(Inntektskilde.INNTEKTSMELDING, a1.inntektskilde)
        assertEquals(inntektsmelding.internDokumentId, a1.inntektsmeldingInternDokumentId)
        assertBeløp("330000", a1.omregnetÅrsinntekt)
        assertEquals(forrige.arbeidsgivere.single { it.orgnummer == A2 }, nytt.arbeidsgivere.single { it.orgnummer == A2 })
        assertBeløp("570000", nytt.beregningsgrunnlag)
        assertEquals(
            listOf(
                EndretSykepengegrunnlag(
                    fødselsnummer = FØDSELSNUMMER,
                    skjæringstidspunkt = SKJÆRINGSTIDSPUNKT,
                    sykepengegrunnlagId = nytt.id,
                    forrigeSykepengegrunnlagId = forrige.id,
                    opphav = Opphav.KORRIGERT_INNTEKTSMELDING,
                    manuellVurdering = false,
                ),
            ),
            nytt.hendelser,
        )
    }

    @Test
    fun `korrigert inntektsmelding med samme beløp som a-ordningen bytter kilde, nullstiller korrigert inntekt og beholder skjønnsfastsettelsen`() {
        val fraAOrdningen = Arbeidsgiverinntekt.fraAOrdningen(A1, lagAOrdningsoppslag(listOf(lagAOrdningsinntekt(A1, beløp = "90000"))), Arbeidsgiverårsak.SØKNAD)
        val forrige =
            checkNotNull(
                lagGrunnlag(fraAOrdningen, lagArbeidsgiverinntekt(A2, månedlig = "20000"))
                    .overstyrInntekt(OVERSTYRING_ID, listOf(lagInntektsoverstyring(A1, "396000"))),
            ).skjønnsfastsett(SKJØNNSFASTSETTELSE_ID, listOf(lagSkjønnsfastsettelse(A1, "400000"), lagSkjønnsfastsettelse(A2, "250000")))
        val inntektsmelding = lagInntektsmelding(A1, månedlig = "33000")

        val nytt = checkNotNull(forrige.korrigerInntektsmelding(inntektsmelding))

        val a1 = nytt.arbeidsgivere.single { it.orgnummer == A1 }
        assertEquals(Inntektskilde.INNTEKTSMELDING, a1.inntektskilde)
        assertEquals(null, a1.overstyrtInntekt)
        assertBeløp("396000", a1.omregnetÅrsinntekt)
        assertEquals(listOf(Skjønnsfastsatt(SKJØNNSFASTSETTELSE_ID, BigDecimal("400000")), Skjønnsfastsatt(SKJØNNSFASTSETTELSE_ID, BigDecimal("250000"))), nytt.arbeidsgivere.map { it.skjønnsfastsatt })
        assertBeløp("650000", nytt.beregningsgrunnlag)
    }

    @Test
    fun `korrigert inntektsmelding med nytt beløp nullstiller korrigert inntekt og skjønnsfastsettelsen for alle`() {
        val forrige =
            checkNotNull(
                lagGrunnlag(lagArbeidsgiverinntekt(A1, månedlig = "25000"), lagArbeidsgiverinntekt(A2, månedlig = "20000"))
                    .overstyrInntekt(OVERSTYRING_ID, listOf(lagInntektsoverstyring(A1, "330000"))),
            ).skjønnsfastsett(SKJØNNSFASTSETTELSE_ID, listOf(lagSkjønnsfastsettelse(A1, "400000"), lagSkjønnsfastsettelse(A2, "250000")))

        val nytt = checkNotNull(forrige.korrigerInntektsmelding(lagInntektsmelding(A1, månedlig = "28000")))

        assertEquals(listOf(null, null), nytt.arbeidsgivere.map { it.overstyrtInntekt })
        assertEquals(listOf(null, null), nytt.arbeidsgivere.map { it.skjønnsfastsatt })
        assertBeløp("576000", nytt.beregningsgrunnlag)
    }

    @Test
    fun `korrigert inntektsmelding for et ghost-arbeidsforhold beholder årsaken GHOST`() {
        val ghost = Arbeidsgiverinntekt.fraAOrdningen(A2, lagAOrdningsoppslag(listOf(lagAOrdningsinntekt(A2, beløp = "60000"))), Arbeidsgiverårsak.GHOST)
        val forrige = lagGrunnlag(lagArbeidsgiverinntekt(A1, månedlig = "25000"), ghost)

        val nytt = checkNotNull(forrige.korrigerInntektsmelding(lagInntektsmelding(A2, månedlig = "21000")))

        assertEquals(mapOf(A1 to Arbeidsgiverårsak.SØKNAD, A2 to Arbeidsgiverårsak.GHOST), nytt.arbeidsgivere.associate { it.orgnummer to it.årsak })
    }

    @Test
    fun `korrigert inntektsmelding med samme beløp når kilden allerede er inntektsmeldingen gir ikke noe nytt grunnlag`() {
        val forrige = lagGrunnlag(lagArbeidsgiverinntekt(A1, månedlig = "25000"))

        assertEquals(null, forrige.korrigerInntektsmelding(lagInntektsmelding(A1, månedlig = "25000.00")))
    }

    @Test
    fun `korrigert inntektsmelding for en arbeidsgiver som ikke er i grunnlaget eller er deaktivert, gir ikke noe nytt grunnlag`() {
        val forrige =
            checkNotNull(
                lagGrunnlag(lagArbeidsgiverinntekt(A1, månedlig = "25000"), lagArbeidsgiverinntekt(A2, månedlig = "20000"))
                    .overstyrArbeidsforhold(listOf(lagArbeidsforholdoverstyring(A2))),
            )

        assertEquals(null, forrige.korrigerInntektsmelding(lagInntektsmelding(A2, månedlig = "30000")))
        assertEquals(null, forrige.korrigerInntektsmelding(lagInntektsmelding(A3, månedlig = "30000")))
    }

    private fun lagAOrdningsoppslag(
        inntekter: List<AOrdningsinntekt> = listOf(lagAOrdningsinntekt()),
        skjæringstidspunkt: LocalDate = SKJÆRINGSTIDSPUNKT,
    ) = AOrdningsoppslag(
        id = AOrdningsoppslag.Id(UUID.randomUUID()),
        måneder = Arbeidsgiverinntekt.beregningsperiodeForAOrdningen(skjæringstidspunkt),
        ainntektsfilter = "8-28Sykepenger",
        inntekter = inntekter,
        svar = "{}",
        hentet = Instant.now(),
    )

    private fun lagAOrdningsinntekt(
        orgnummer: Organisasjonsnummer = A1,
        måned: YearMonth = YearMonth.from(SKJÆRINGSTIDSPUNKT).minusMonths(1),
        beløp: String = "30000",
    ) = AOrdningsinntekt(
        virksomhet = orgnummer.verdi,
        skatteopplysning =
            Skatteopplysning(
                måned = måned,
                beløp = BigDecimal(beløp),
                type = Skatteopplysning.Inntekttype.LØNNSINNTEKT,
                fordel = "kontantytelse",
                beskrivelse = "fastloenn",
            ),
    )

    private fun assertBeløp(
        forventet: String,
        faktisk: BigDecimal,
    ) = assertEquals(0, BigDecimal(forventet).compareTo(faktisk), "forventet $forventet, men var $faktisk")

    private fun lagGrunnlagMedGammeltGrunnbeløp(vararg arbeidsgivere: Arbeidsgiverinntekt) =
        Sykepengegrunnlag.fastsett(
            fødselsnummer = FØDSELSNUMMER,
            skjæringstidspunkt = SKJÆRINGSTIDSPUNKT_2020,
            rettighetskategoriId = RettighetskategoriId(UUID.randomUUID()),
            arbeidsgivere = arbeidsgivere.toList(),
            nå = FØR_GRUNNBELØPET_2020_FIKK_VIRKNING,
        )

    private fun lagGrunnlagForSelvstendig(
        pensjonsgivendeInntekter: List<PensjonsgivendeInntekt> = listOf(lagPensjonsgivendeInntekt()),
        skjæringstidspunkt: LocalDate = SKJÆRINGSTIDSPUNKT,
    ) = Sykepengegrunnlag.fastsettForSelvstendig(
        fødselsnummer = FØDSELSNUMMER,
        skjæringstidspunkt = skjæringstidspunkt,
        rettighetskategoriId = RettighetskategoriId(UUID.randomUUID()),
        søknad = lagSøknad(pensjonsgivendeInntekter),
        nå = NÅ,
    )

    private fun lagPensjonsgivendeInntekt(
        år: Int = 2025,
        næringsinntekt: Int = 500000,
    ) = PensjonsgivendeInntekt(
        år = år,
        erFerdigLignet = true,
        lønnsinntekt = 0,
        lønnsinntektBarePensjonsdel = 0,
        næringsinntekt = næringsinntekt,
        næringsinntektFraFiskeFangstEllerFamiliebarnehage = 0,
    )

    private fun lagSøknad(pensjonsgivendeInntekter: List<PensjonsgivendeInntekt> = listOf(lagPensjonsgivendeInntekt())) =
        Søknad(
            internDokumentId = InternDokumentId(UUID.randomUUID()),
            søknadId = SøknadId(UUID.randomUUID()),
            pensjonsgivendeInntekter = pensjonsgivendeInntekter,
            hentet = Instant.now(),
        )

    private fun lagBehov(
        grunnlag: Sykepengegrunnlag,
        fødselsnummer: Identitetsnummer = grunnlag.fødselsnummer,
        skjæringstidspunkt: LocalDate = grunnlag.skjæringstidspunkt,
        rettighetskategoriId: RettighetskategoriId = grunnlag.rettighetskategoriId,
        arbeidsgivere: List<Sykepengegrunnlagsbehov.Arbeidsgiver> = grunnlag.arbeidsgivere.map { it.tilBehovsarbeidsgiver() },
        søknadInternDokumentId: InternDokumentId? = grunnlag.selvstendig?.søknad?.internDokumentId,
    ) = Sykepengegrunnlagsbehov(fødselsnummer, skjæringstidspunkt, rettighetskategoriId, arbeidsgivere, søknadInternDokumentId)

    private fun lagGrunnlag(
        vararg arbeidsgivere: Arbeidsgiverinntekt,
        skjæringstidspunkt: LocalDate = SKJÆRINGSTIDSPUNKT,
        nå: Instant = Instant.now(),
    ) = Sykepengegrunnlag.fastsett(
        fødselsnummer = FØDSELSNUMMER,
        skjæringstidspunkt = skjæringstidspunkt,
        rettighetskategoriId = RettighetskategoriId(UUID.randomUUID()),
        arbeidsgivere = arbeidsgivere.toList(),
        nå = nå,
    )

    private fun lagArbeidsgiverinntekt(
        orgnummer: Organisasjonsnummer,
        månedlig: String,
        årsak: Arbeidsgiverårsak = Arbeidsgiverårsak.SØKNAD,
    ) = Arbeidsgiverinntekt.fraInntektsmelding(lagInntektsmelding(orgnummer, månedlig), årsak)

    private fun lagInntektsmelding(
        orgnummer: Organisasjonsnummer,
        månedlig: String,
    ) = Inntektsmelding(
        internDokumentId = InternDokumentId(UUID.randomUUID()),
        inntektsmeldingId = InntektsmeldingId(UUID.randomUUID()),
        orgnummer = orgnummer,
        beregnetInntektMånedlig = BigDecimal(månedlig),
        mottattDato = Instant.now(),
        hentet = Instant.now(),
    )

    private fun lagSkjønnsfastsettelse(
        orgnummer: Organisasjonsnummer,
        årlig: String,
    ) = Skjønnsfastsettelse(orgnummer, BigDecimal(årlig))

    private fun lagArbeidsforholdoverstyring(
        orgnummer: Organisasjonsnummer,
        deaktivert: Boolean = true,
    ) = Arbeidsforholdoverstyring(orgnummer, deaktivert)

    private fun lagInntektsoverstyring(
        orgnummer: Organisasjonsnummer,
        årlig: String,
    ) = Inntektsoverstyring(orgnummer, BigDecimal(årlig))

    private companion object {
        val A1 = Organisasjonsnummer.fraString(lagOrganisasjonsnummer())
        val A2 = Organisasjonsnummer.fraString(lagOrganisasjonsnummer())
        val A3 = Organisasjonsnummer.fraString(lagOrganisasjonsnummer())
        val FØDSELSNUMMER = Identitetsnummer.fraString(lagIdentitetsnummer())
        val SKJÆRINGSTIDSPUNKT: LocalDate = LocalDate.of(2026, 1, 1)
        val SKJØNNSFASTSETTELSE_ID = SkjønnsfastsettelseId(UUID.randomUUID())
        val OVERSTYRING_ID = OverstyringId(UUID.randomUUID())

        /** Grunnbeløpet for 2020 gjaldt fra 1. mai, men fikk virkning fra 21. september. Før det ble grunnlag fastsatt med grunnbeløpet for 2019. */
        val SKJÆRINGSTIDSPUNKT_2020: LocalDate = LocalDate.of(2020, 6, 1)
        val FØR_GRUNNBELØPET_2020_FIKK_VIRKNING: Instant = Instant.parse("2020-06-01T10:00:00Z")
        val NÅ: Instant = Instant.parse("2026-11-27T10:00:00Z")
    }
}
