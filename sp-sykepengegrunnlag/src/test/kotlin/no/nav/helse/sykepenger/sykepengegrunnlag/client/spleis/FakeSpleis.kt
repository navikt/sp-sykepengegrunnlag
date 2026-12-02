package no.nav.helse.sykepenger.sykepengegrunnlag.client.spleis

import com.github.navikt.tbd_libs.mock.MockHttpResponse
import com.github.navikt.tbd_libs.mock.bodyAsString
import no.nav.helse.sykepenger.sykepengegrunnlag.FakeHttpClient
import no.nav.helse.sykepenger.sykepengegrunnlag.FakeTokenProvider
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.util.UUID

internal class FakeSpleis {
    private val grunnlag = mutableMapOf<String, MutableMap<UUID, Map<String, Any?>>>()
    var antallOppslag = 0
        private set

    val client =
        SpleisClient(
            baseUrl = "http://spleis-api",
            scope = "api://test.tbd.spleis-api/.default",
            tokenProvider = FakeTokenProvider,
            httpClient =
                FakeHttpClient { request ->
                    check(request.method() == "POST" && request.uri().path == "/api/sykepengegrunnlag")
                    val fødselsnummer = objectMapper.readTree(request.bodyAsString()).path("fødselsnummer").asString()
                    antallOppslag++
                    MockHttpResponse(objectMapper.writeValueAsString(mapOf("sykepengegrunnlag" to grunnlag[fødselsnummer]?.values.orEmpty())), 200)
                },
        )

    fun lagInfotrygdgrunnlag(
        fødselsnummer: String,
        vilkårsgrunnlagId: UUID = UUID.randomUUID(),
        felt: Map<String, Any?> = emptyMap(),
    ): UUID = lagGrunnlag(fødselsnummer, vilkårsgrunnlagId, mapOf("opphav" to "BACKFILL_INFOTRYGD") + felt)

    fun lagGrunnlag(
        fødselsnummer: String,
        vilkårsgrunnlagId: UUID = UUID.randomUUID(),
        felt: Map<String, Any?> = emptyMap(),
    ): UUID {
        val id = UUID.nameUUIDFromBytes("$vilkårsgrunnlagId:Sykepengegrunnlag".toByteArray())
        grunnlag.getOrPut(fødselsnummer, ::mutableMapOf)[id] =
            mapOf(
                "vilkårsgrunnlagId" to vilkårsgrunnlagId,
                "sykepengegrunnlagId" to id,
                "skjæringstidspunkt" to "2026-01-01",
                "opprettet" to "2026-02-01T10:00:00",
                "opphav" to "BACKFILL_SPLEIS",
                "rettighetskategoriId" to UUID.randomUUID(),
                "vurdertInfotrygd" to false,
                "beregningsgrunnlag" to 420000,
                "totalOmregnetÅrsinntekt" to 420000,
                "sykepengegrunnlag" to 420000,
                "seksG" to 780960,
                "er6GBegrenset" to false,
                "grunnbeløp" to 130160,
                "arbeidsgivere" to emptyList<Any>(),
                "selvstendig" to null,
            ) + felt
        return id
    }

    private companion object {
        val objectMapper = jacksonObjectMapper()
    }
}
