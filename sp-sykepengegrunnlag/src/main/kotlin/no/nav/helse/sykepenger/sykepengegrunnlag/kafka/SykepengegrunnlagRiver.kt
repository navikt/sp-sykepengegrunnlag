package no.nav.helse.sykepenger.sykepengegrunnlag.kafka

import com.github.navikt.tbd_libs.rapids_and_rivers.JsonMessage
import com.github.navikt.tbd_libs.rapids_and_rivers.River
import com.github.navikt.tbd_libs.rapids_and_rivers.asLocalDate
import com.github.navikt.tbd_libs.rapids_and_rivers_api.MessageContext
import com.github.navikt.tbd_libs.rapids_and_rivers_api.MessageMetadata
import com.github.navikt.tbd_libs.rapids_and_rivers_api.RapidsConnection
import io.micrometer.core.instrument.MeterRegistry
import no.nav.helse.sykepenger.sykepengegrunnlag.application.Sykepengegrunnlagsfastsettelse
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Arbeidsgiverårsak
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Identitetsnummer
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Inntektskilde
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.InternDokumentId
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Organisasjonsnummer
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.RettighetskategoriId
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Sykepengegrunnlagsbehov
import no.nav.sykepenger.libs.logging.MdcKey
import no.nav.sykepenger.libs.logging.loggError
import no.nav.sykepenger.libs.logging.loggInfo
import no.nav.sykepenger.libs.logging.medMdc
import tools.jackson.databind.JsonNode
import java.time.LocalDate
import java.util.UUID

internal class SykepengegrunnlagRiver(
    rapidsConnection: RapidsConnection,
    private val fastsettelse: Sykepengegrunnlagsfastsettelse,
) : River.PacketListener {
    init {
        River(rapidsConnection)
            .apply {
                precondition {
                    it.requireValue("@event_name", "behov")
                    it.requireAllOrAny("@behov", listOf(BEHOV))
                    it.forbid("@løsning")
                }
                validate {
                    it.require("fødselsnummer") { node -> Identitetsnummer.fraString(node.asString()) }
                    it.require("$BEHOV.skjæringstidspunkt", JsonNode::asLocalDate)
                    it.require("$BEHOV.rettighetskategoriId") { node -> UUID.fromString(node.asString()) }
                    it.requireArray("$BEHOV.arbeidsgivere") {
                        requireKey("orgnummer", "inntektskilde", "årsak")
                        interestedIn("inntektsmeldingMeldingsreferanseId")
                    }
                    it.interestedIn("$BEHOV.selvstendig.søknadMeldingsreferanseId") { node -> UUID.fromString(node.asString()) }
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
        val skjæringstidspunkt = packet["$BEHOV.skjæringstidspunkt"].asLocalDate()

        medMdc(MdcKey.IDENTITETSNUMMER to fødselsnummer.verdi) {
            loggInfo("Mottatt behov for $BEHOV", "skjæringstidspunkt" to skjæringstidspunkt.toString())
            try {
                val grunnlag = fastsettelse.fastsett(packet.tilBehov(fødselsnummer, skjæringstidspunkt))
                packet["@løsning"] = mapOf(BEHOV to mapOf("id" to grunnlag.id.uuid.toString()))
                loggInfo(
                    "Publiserer løsning på $BEHOV",
                    "sykepengegrunnlagId" to grunnlag.id.uuid.toString(),
                    "skjæringstidspunkt" to skjæringstidspunkt.toString(),
                )
                context.publish(packet.toJson())
            } catch (ex: Exception) {
                loggError(
                    "Feil under håndtering av behov $BEHOV",
                    ex,
                    "skjæringstidspunkt" to skjæringstidspunkt.toString(),
                    "rettighetskategoriId" to packet["$BEHOV.rettighetskategoriId"].asString(),
                )
            }
        }
    }

    private fun JsonMessage.tilBehov(
        fødselsnummer: Identitetsnummer,
        skjæringstidspunkt: LocalDate,
    ) = Sykepengegrunnlagsbehov(
        fødselsnummer = fødselsnummer,
        skjæringstidspunkt = skjæringstidspunkt,
        rettighetskategoriId = RettighetskategoriId(UUID.fromString(this["$BEHOV.rettighetskategoriId"].asString())),
        arbeidsgivere = this["$BEHOV.arbeidsgivere"].toList().map { it.tilArbeidsgiver() },
        søknadInternDokumentId =
            this["$BEHOV.selvstendig.søknadMeldingsreferanseId"]
                .takeUnless { it.isMissingNode || it.isNull }
                ?.let { InternDokumentId(UUID.fromString(it.asString())) },
    )

    private fun JsonNode.tilArbeidsgiver(): Sykepengegrunnlagsbehov.Arbeidsgiver {
        val orgnummer = Organisasjonsnummer.fraString(path("orgnummer").asString())
        val årsak = Arbeidsgiverårsak.valueOf(path("årsak").asString())
        return when (val inntektskilde = Inntektskilde.valueOf(path("inntektskilde").asString())) {
            Inntektskilde.INNTEKTSMELDING ->
                Sykepengegrunnlagsbehov.Arbeidsgiver(
                    orgnummer,
                    inntektskilde,
                    InternDokumentId(UUID.fromString(path("inntektsmeldingMeldingsreferanseId").asString())),
                    årsak,
                )
            Inntektskilde.A_ORDNINGEN -> Sykepengegrunnlagsbehov.Arbeidsgiver(orgnummer, inntektskilde, null, årsak)
            Inntektskilde.INFOTRYGD -> error("Infotrygd er ikke en inntektskilde ved fastsettelse")
        }
    }

    private companion object {
        const val BEHOV = "Sykepengegrunnlag"
    }
}
