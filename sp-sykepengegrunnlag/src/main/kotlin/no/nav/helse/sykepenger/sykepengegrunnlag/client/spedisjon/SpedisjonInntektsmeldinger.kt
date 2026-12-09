package no.nav.helse.sykepenger.sykepengegrunnlag.client.spedisjon

import com.github.navikt.tbd_libs.result_object.getOrThrow
import com.github.navikt.tbd_libs.spedisjon.HentMeldingResponse
import com.github.navikt.tbd_libs.spedisjon.SpedisjonClient
import no.nav.helse.sykepenger.sykepengegrunnlag.application.Inntektsmeldinger
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Inntektsmelding
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.InntektsmeldingId
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.InternDokumentId
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.Organisasjonsnummer
import no.nav.helse.sykepenger.sykepengegrunnlag.domain.finnMedId
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID

internal class SpedisjonInntektsmeldinger(
    private val spedisjonClient: SpedisjonClient,
) : Inntektsmeldinger {
    override fun hent(internDokumentIder: List<InternDokumentId>): List<Inntektsmelding> {
        val uuider = internDokumentIder.map { it.uuid }
        val meldinger = spedisjonClient.hentMeldinger(uuider).getOrThrow().meldinger
        val hentet = Instant.now()
        val inntektsmeldinger = meldinger.map { it.inntektsmelding(hentet) }
        val mangler = internDokumentIder.filter { id -> inntektsmeldinger.none { it.harId(id) } }
        check(mangler.isEmpty()) { "Spedisjon mangler inntektsmeldinger: ${mangler.map { it.uuid }}" }
        return internDokumentIder.map(inntektsmeldinger::finnMedId)
    }

    private fun HentMeldingResponse.inntektsmelding(hentet: Instant): Inntektsmelding {
        val body = objectMapper.readTree(jsonBody)
        return Inntektsmelding(
            internDokumentId = InternDokumentId(internDokumentId),
            inntektsmeldingId = InntektsmeldingId(UUID.fromString(body.path("inntektsmeldingId").asString())),
            orgnummer = Organisasjonsnummer.fraString(body.path("virksomhetsnummer").asString()),
            beregnetInntektMånedlig = BigDecimal(body.path("beregnetInntekt").asString()),
            mottattDato = LocalDateTime.parse(body.path("mottattDato").asString()).atZone(OSLO).toInstant(),
            hentet = hentet,
            aliaser = aliaser.map(::InternDokumentId),
        )
    }

    private companion object {
        val objectMapper = jacksonObjectMapper()
        val OSLO: ZoneId = ZoneId.of("Europe/Oslo")
    }
}
