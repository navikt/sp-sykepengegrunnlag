package no.nav.helse.sykepenger.sykepengegrunnlag.domain

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.math.BigDecimal
import java.time.LocalDate

internal class GrunnbeløpTest {
    @Test
    fun `6G endres når nytt grunnbeløp gjelder fra 1 mai`() {
        assertEquals(BigDecimal(599148), gjeldende(LocalDate.of(2019, 5, 1)) * SEKS)
        assertEquals(BigDecimal(581298), gjeldende(LocalDate.of(2019, 4, 30)) * SEKS)
    }

    @Test
    fun `snittet av grunnbeløpet for et år er vektet med antall måneder hvert grunnbeløp gjaldt`() {
        assertEquals(116239, Grunnbeløp.snitt(2023))
        assertEquals(109784, Grunnbeløp.snitt(2022))
        assertEquals(104716, Grunnbeløp.snitt(2021))
        assertEquals(33575, Grunnbeløp.snitt(1990))
    }

    @Test
    fun `grunnbeløp før virkningsdato`() {
        assertEquals(BigDecimal(99858), gjeldende(LocalDate.of(2020, 5, 1)))
        assertEquals(BigDecimal(99858), Grunnbeløp.gjeldende(LocalDate.of(2020, 4, 30), virkningFra = LocalDate.of(2020, 9, 20)))
        assertEquals(BigDecimal(99858), Grunnbeløp.gjeldende(LocalDate.of(2020, 5, 1), virkningFra = LocalDate.of(2020, 9, 20)))
    }

    @Test
    fun `grunnbeløp etter virkningsdato`() {
        assertEquals(BigDecimal(99858), Grunnbeløp.gjeldende(LocalDate.of(2020, 4, 30), virkningFra = LocalDate.of(2020, 9, 21)))
        assertEquals(BigDecimal(101351), Grunnbeløp.gjeldende(LocalDate.of(2020, 5, 1), virkningFra = LocalDate.of(2020, 9, 21)))
        assertEquals(BigDecimal(101351), gjeldende(LocalDate.of(2020, 9, 21)))
    }

    @Test
    fun `skjæringstidspunkt brukes når virkningsdato er eldre`() {
        assertEquals(BigDecimal(101351), Grunnbeløp.gjeldende(LocalDate.of(2020, 10, 10), virkningFra = LocalDate.of(2020, 9, 21)))
    }

    @Test
    fun `virkningstidspunkt for grunnbeløp`() {
        assertEquals(LocalDate.of(2019, 5, 1), Grunnbeløp.virkningstidspunktFor(gjeldende(LocalDate.of(2019, 5, 1))))
    }

    @Test
    fun `virkningstidspunkt før ny G sitt virkningstidspunkt`() {
        assertEquals(LocalDate.of(2019, 5, 1), Grunnbeløp.virkningstidspunktFor(gjeldende(LocalDate.of(2020, 4, 30))))
    }

    @Test
    fun `virkningstidspunkt etter ny G sitt virkningstidspunkt`() {
        assertEquals(LocalDate.of(2021, 5, 1), Grunnbeløp.virkningstidspunktFor(gjeldende(LocalDate.of(2021, 5, 2))))
    }

    @Test
    fun `kaster exception for beløp som ikke er gyldig grunnbeløp`() {
        assertThrows<IllegalArgumentException> { Grunnbeløp.virkningstidspunktFor(BigDecimal(123123)) }
    }

    /** Som `Grunnbeløp.beløp(dato)` i Spleis: grunnbeløpet slik det var på datoen. */
    private fun gjeldende(dato: LocalDate) = Grunnbeløp.gjeldende(dato, virkningFra = dato)

    private companion object {
        val SEKS = BigDecimal(6)
    }
}
