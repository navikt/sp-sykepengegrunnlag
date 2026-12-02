package no.nav.helse.sykepenger.sykepengegrunnlag.kafka

import io.micrometer.core.instrument.MeterRegistry
import no.nav.helse.sykepenger.sykepengegrunnlag.application.Endringsutfall

private const val METRIKK_UTEN_GRUNNLAG = "sykepengegrunnlag_endring_uten_grunnlag"
private const val METRIKK_UTEN_ENDRING = "sykepengegrunnlag_endring_uten_endring"

/** `endret_sykepengegrunnlag` for et nytt grunnlag går gjennom outboxen, så riverne publiserer ikke noe selv. */
internal fun Endringsutfall.tell(meterRegistry: MeterRegistry) {
    when (this) {
        is Endringsutfall.IngenGrunnlag -> meterRegistry.counter(METRIKK_UTEN_GRUNNLAG, "opphav", opphav.iMeldinger).increment()
        is Endringsutfall.IngenEndring -> meterRegistry.counter(METRIKK_UTEN_ENDRING, "opphav", opphav.iMeldinger).increment()
        is Endringsutfall.NyttGrunnlag -> Unit
    }
}
