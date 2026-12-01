package no.nav.helse.sykepenger.sykepengegrunnlag.kafka

import com.github.navikt.tbd_libs.rapids_and_rivers.JsonMessage
import com.github.navikt.tbd_libs.rapids_and_rivers_api.MessageContext
import io.micrometer.core.instrument.MeterRegistry
import no.nav.helse.sykepenger.sykepengegrunnlag.application.Endringsutfall
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.EndretSykepengegrunnlag

private const val METRIKK_UTEN_GRUNNLAG = "sykepengegrunnlag_endring_uten_grunnlag"
private const val METRIKK_UTEN_ENDRING = "sykepengegrunnlag_endring_uten_endring"

internal fun Endringsutfall.publiser(
    context: MessageContext,
    meterRegistry: MeterRegistry,
) {
    when (this) {
        is Endringsutfall.IngenGrunnlag -> meterRegistry.counter(METRIKK_UTEN_GRUNNLAG, "opphav", opphav.iMeldinger).increment()
        is Endringsutfall.IngenEndring -> meterRegistry.counter(METRIKK_UTEN_ENDRING, "opphav", opphav.iMeldinger).increment()
        is Endringsutfall.NyttGrunnlag -> grunnlag.hendelser.forEach { context.publish(it.fødselsnummer.verdi, it.tilMelding()) }
    }
}

private fun EndretSykepengegrunnlag.tilMelding() =
    JsonMessage
        .newMessage(
            "endret_sykepengegrunnlag",
            mapOf(
                "fødselsnummer" to fødselsnummer.verdi,
                "skjæringstidspunkt" to skjæringstidspunkt,
                "sykepengegrunnlagId" to sykepengegrunnlagId.uuid,
                "forrigeSykepengegrunnlagId" to forrigeSykepengegrunnlagId.uuid,
                "opphav" to opphav.iMeldinger,
                "manuellVurdering" to manuellVurdering,
            ),
        ).toJson()
