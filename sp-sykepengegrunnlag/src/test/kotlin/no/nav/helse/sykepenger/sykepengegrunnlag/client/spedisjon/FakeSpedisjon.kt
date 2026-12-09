package no.nav.helse.sykepenger.sykepengegrunnlag.client.spedisjon

import com.github.navikt.tbd_libs.mock.MockHttpResponse
import com.github.navikt.tbd_libs.mock.bodyAsString
import com.github.navikt.tbd_libs.spedisjon.SpedisjonClient
import no.nav.helse.sykepenger.sykepengegrunnlag.FakeHttpClient
import no.nav.helse.sykepenger.sykepengegrunnlag.FakeTokenProvider
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.LocalDateTime
import java.util.UUID

internal class FakeSpedisjon {
    private val meldinger = mutableMapOf<UUID, Map<String, Any>>()
    private val hovedIdForAlias = mutableMapOf<UUID, UUID>()
    private var feiler = false
    var antallOppslag = 0
        private set

    val client =
        SpedisjonClient(
            httpClient = FakeHttpClient(::hentMeldinger),
            objectMapper = objectMapper,
            tokenProvider = FakeTokenProvider,
            baseUrl = "http://spedisjon",
            scope = "api://test.tbd.spedisjon/.default",
        )

    fun feiler() {
        feiler = true
    }

    fun lagInntektsmelding(
        fødselsnummer: String,
        orgnummer: String,
        beregnetInntekt: String = "30000",
        mottattDato: LocalDateTime = LocalDateTime.of(2026, 1, 20, 12, 0),
        inntektsmeldingId: UUID = UUID.randomUUID(),
    ): UUID {
        val internDokumentId = UUID.randomUUID()
        val eksternDokumentId = inntektsmeldingId
        val inntektsmelding =
            mapOf(
                "inntektsmeldingId" to eksternDokumentId.toString(),
                "arbeidstakerFnr" to fødselsnummer,
                "virksomhetsnummer" to orgnummer,
                "beregnetInntekt" to beregnetInntekt,
                "mottattDato" to mottattDato.toString(),
                "format" to "Inntektsmelding",
            )
        meldinger[internDokumentId] =
            mapOf(
                "type" to "inntektsmelding",
                "fnr" to fødselsnummer,
                "internDokumentId" to internDokumentId.toString(),
                "eksternDokumentId" to eksternDokumentId.toString(),
                "duplikatkontroll" to UUID.randomUUID().toString(),
                "jsonBody" to objectMapper.writeValueAsString(inntektsmelding),
            )
        return internDokumentId
    }

    /** Gir meldingen en ny alias-ID, slik Spedisjon har for meldinger som ble sendt flere ganger med ulik ID. */
    fun lagAlias(internDokumentId: UUID): UUID {
        check(internDokumentId in meldinger) { "Ukjent melding $internDokumentId" }
        return UUID.randomUUID().also { hovedIdForAlias[it] = internDokumentId }
    }

    data class InntektsÅr(
        val år: Int,
        val næringsinntekt: Int = 0,
        val lønnsinntekt: Int = 0,
        val lønnsinntektBarePensjonsdel: Int = 0,
        val næringsinntektFraFiskeFangstEllerFamiliebarnehage: Int = 0,
        val erFerdigLignet: Boolean = true,
    )

    fun lagSelvstendigSøknad(
        fødselsnummer: String,
        inntektsÅr: List<InntektsÅr>,
        søknadId: UUID = UUID.randomUUID(),
    ): UUID {
        val internDokumentId = UUID.randomUUID()
        val søknad =
            mapOf(
                "id" to søknadId.toString(),
                "fnr" to fødselsnummer,
                "arbeidssituasjon" to "SELVSTENDIG_NARINGSDRIVENDE",
                "selvstendigNaringsdrivende" to
                    mapOf(
                        "inntekt" to
                            mapOf(
                                "norskPersonidentifikator" to fødselsnummer,
                                "inntektsAar" to
                                    inntektsÅr.map {
                                        mapOf(
                                            "aar" to it.år.toString(),
                                            "erFerdigLignet" to it.erFerdigLignet,
                                            "pensjonsgivendeInntekt" to
                                                mapOf(
                                                    "pensjonsgivendeInntektAvLoennsinntekt" to it.lønnsinntekt,
                                                    "pensjonsgivendeInntektAvLoennsinntektBarePensjonsdel" to it.lønnsinntektBarePensjonsdel,
                                                    "pensjonsgivendeInntektAvNaeringsinntekt" to it.næringsinntekt,
                                                    "pensjonsgivendeInntektAvNaeringsinntektFraFiskeFangstEllerFamiliebarnehage" to
                                                        it.næringsinntektFraFiskeFangstEllerFamiliebarnehage,
                                                ),
                                        )
                                    },
                            ),
                    ),
            )
        meldinger[internDokumentId] =
            mapOf(
                "type" to "sendt_søknad_selvstendig",
                "fnr" to fødselsnummer,
                "internDokumentId" to internDokumentId.toString(),
                "eksternDokumentId" to søknadId.toString(),
                "duplikatkontroll" to UUID.randomUUID().toString(),
                "jsonBody" to objectMapper.writeValueAsString(søknad),
            )
        return internDokumentId
    }

    private fun hentMeldinger(request: HttpRequest): HttpResponse<String> {
        check(request.method() == "GET" && request.uri().path == "/api/meldinger") { "Uventet kall til Spedisjon: ${request.method()} ${request.uri()}" }
        antallOppslag++
        if (feiler) return MockHttpResponse("""{"detail":"Spedisjon er nede"}""", 503)
        val internDokumentIder =
            objectMapper
                .readTree(request.bodyAsString())
                .path("internDokumentIder")
                .toList()
                .map { UUID.fromString(it.asString()) }
        // Som i Spedisjon: treff på alias gir meldingen med hoved-ID-en, og samme melding kan komme flere ganger.
        val body =
            mapOf(
                "meldinger" to
                    internDokumentIder.mapNotNull { id ->
                        val hovedId = hovedIdForAlias[id] ?: id
                        meldinger[hovedId]?.plus("aliaser" to hovedIdForAlias.filterValues { it == hovedId }.keys.map(UUID::toString))
                    },
            )
        return MockHttpResponse(objectMapper.writeValueAsString(body), 200)
    }

    private companion object {
        val objectMapper = jacksonObjectMapper()
    }
}
