package no.nav.helse.sykepenger.sykepengegrunnlag.kafka

import com.github.navikt.tbd_libs.rapids_and_rivers.JsonMessage
import com.github.navikt.tbd_libs.rapids_and_rivers.River
import com.github.navikt.tbd_libs.rapids_and_rivers_api.MessageContext
import com.github.navikt.tbd_libs.rapids_and_rivers_api.MessageMetadata
import com.github.navikt.tbd_libs.rapids_and_rivers_api.RapidsConnection
import io.micrometer.core.instrument.MeterRegistry
import no.nav.helse.sykepenger.sykepengegrunnlag.application.SykepengegrunnlagBackfill
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Identitetsnummer
import no.nav.sykepenger.libs.logging.MdcKey
import no.nav.sykepenger.libs.logging.loggError
import no.nav.sykepenger.libs.logging.loggInfo
import no.nav.sykepenger.libs.logging.medMdc

internal class PersonAvstemmingRiver(
    rapidsConnection: RapidsConnection,
    private val backfill: SykepengegrunnlagBackfill,
) : River.PacketListener {
    init {
        River(rapidsConnection)
            .apply {
                precondition { it.requireValue("@event_name", EVENT_NAME) }
                validate {
                    it.requireKey("@id")
                    it.require("fødselsnummer") { node -> Identitetsnummer.fraString(node.asString()) }
                }
            }.register(this)
    }

    override fun onPacket(
        packet: JsonMessage,
        context: MessageContext,
        metadata: MessageMetadata,
        meterRegistry: MeterRegistry,
    ) {
        val fødselsnummer = Identitetsnummer.fraString(packet["fødselsnummer"].asString())
        medMdc(
            MdcKey.IDENTITETSNUMMER to fødselsnummer.verdi,
            MdcKey.MELDING_ID to packet["@id"].asString(),
        ) {
            loggInfo("Mottatt $EVENT_NAME")
            try {
                backfill.kjør(fødselsnummer)
            } catch (ex: Exception) {
                loggError("Feil under backfill av sykepengegrunnlag ved $EVENT_NAME", ex)
            }
        }
    }

    private companion object {
        const val EVENT_NAME = "person_avstemming"
    }
}
