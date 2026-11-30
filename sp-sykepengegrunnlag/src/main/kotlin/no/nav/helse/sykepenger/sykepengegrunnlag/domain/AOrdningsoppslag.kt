package no.nav.helse.sykepenger.sykepengegrunnlag.domain

import java.time.Instant
import java.time.YearMonth
import java.util.UUID

internal data class AOrdningsoppslag(
    val id: Id,
    val måneder: ClosedRange<YearMonth>,
    val ainntektsfilter: String,
    val inntekter: List<AOrdningsinntekt>,
    val svar: String,
    val hentet: Instant,
) {
    @JvmInline
    value class Id(
        val uuid: UUID,
    )
}

internal data class AOrdningsinntekt(
    val virksomhet: String,
    val skatteopplysning: Skatteopplysning,
)
