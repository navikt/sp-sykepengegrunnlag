package no.nav.helse.sykepenger.sykepengegrunnlag.domain

import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

@JvmInline
internal value class HendelseId(
    val uuid: UUID,
)

internal data class InntektsdataFraSpleis(
    val hendelseId: HendelseId,
    val dato: LocalDate,
    val beløp: BigDecimal,
    val tidsstempel: Instant,
)

internal enum class Arbeidsgiverårsak { SØKNAD, GHOST }

internal data class PensjonsgivendeInntektFraSpleis(
    val år: Int,
    val beløp: BigDecimal,
)
