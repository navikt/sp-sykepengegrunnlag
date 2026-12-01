package no.nav.helse.sykepenger.sykepengegrunnlag.kafka

import com.github.navikt.tbd_libs.rapids_and_rivers.JsonMessage
import com.github.navikt.tbd_libs.rapids_and_rivers.River
import com.github.navikt.tbd_libs.rapids_and_rivers.asLocalDate
import com.github.navikt.tbd_libs.rapids_and_rivers_api.MessageContext
import com.github.navikt.tbd_libs.rapids_and_rivers_api.MessageMetadata
import com.github.navikt.tbd_libs.rapids_and_rivers_api.RapidsConnection
import io.micrometer.core.instrument.MeterRegistry
import no.nav.helse.sykepenger.sykepengegrunnlag.application.Sykepengegrunnlagsendring
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Identitetsnummer
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.InternDokumentId
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Organisasjonsnummer
import no.nav.sykepenger.libs.logging.MdcKey
import no.nav.sykepenger.libs.logging.loggError
import no.nav.sykepenger.libs.logging.medMdc
import tools.jackson.databind.JsonNode
import java.util.UUID

/** Spleis har valgt en ny inntektsmelding for en arbeidsgiver i inntektsgrunnlaget på et eksisterende vilkårsgrunnlag. */
internal class KorrigertInntektsmeldingRiver(
    rapidsConnection: RapidsConnection,
    private val sykepengegrunnlagsendring: Sykepengegrunnlagsendring,
) : River.PacketListener {
    init {
        River(rapidsConnection)
            .apply {
                precondition { it.requireValue("@event_name", EVENT) }
                validate {
                    it.require("fødselsnummer") { node -> Identitetsnummer.fraString(node.asString()) }
                    it.require("skjæringstidspunkt", JsonNode::asLocalDate)
                    it.require("orgnummer") { node -> Organisasjonsnummer.fraString(node.asString()) }
                    it.require("inntektsmeldingMeldingsreferanseId") { node -> UUID.fromString(node.asString()) }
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
        val skjæringstidspunkt = packet["skjæringstidspunkt"].asLocalDate()
        val orgnummer = Organisasjonsnummer.fraString(packet["orgnummer"].asString())
        val inntektsmeldingInternDokumentId = InternDokumentId(UUID.fromString(packet["inntektsmeldingMeldingsreferanseId"].asString()))

        medMdc(MdcKey.IDENTITETSNUMMER to fødselsnummer.verdi) {
            try {
                sykepengegrunnlagsendring
                    .korrigerInntektsmelding(fødselsnummer, skjæringstidspunkt, orgnummer, inntektsmeldingInternDokumentId)
                    .publiser(context, meterRegistry)
            } catch (ex: Exception) {
                loggError(
                    "Feil under korrigering av inntektsmelding i sykepengegrunnlaget",
                    ex,
                    "inntektsmeldingInternDokumentId" to inntektsmeldingInternDokumentId.uuid.toString(),
                    "skjæringstidspunkt" to skjæringstidspunkt.toString(),
                )
                throw ex
            }
        }
    }

    private companion object {
        const val EVENT = "korrigert_inntektsmelding"
    }
}
