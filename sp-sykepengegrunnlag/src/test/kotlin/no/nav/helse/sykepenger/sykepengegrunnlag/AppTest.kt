package no.nav.helse.sykepenger.sykepengegrunnlag

import com.github.navikt.tbd_libs.kafka.Config
import no.nav.helse.sykepenger.sykepengegrunnlag.api.FakePersonProvider
import no.nav.helse.sykepenger.sykepengegrunnlag.api.FakeTilgangskontroll
import no.nav.helse.sykepenger.sykepengegrunnlag.client.inntektskomponenten.FakeInntektskomponenten
import no.nav.helse.sykepenger.sykepengegrunnlag.client.rettighetskategori.FakeRettighetskategori
import no.nav.helse.sykepenger.sykepengegrunnlag.client.spedisjon.FakeSpedisjon
import no.nav.helse.sykepenger.sykepengegrunnlag.client.spleis.FakeSpleis
import no.nav.sykepenger.libs.kafka.test.TestKafka
import org.apache.kafka.clients.CommonClientConfigs.BOOTSTRAP_SERVERS_CONFIG
import org.apache.kafka.clients.CommonClientConfigs.SECURITY_PROTOCOL_CONFIG
import org.apache.kafka.clients.consumer.ConsumerConfig
import org.apache.kafka.clients.consumer.KafkaConsumer
import org.apache.kafka.clients.producer.KafkaProducer
import org.apache.kafka.clients.producer.ProducerConfig
import org.apache.kafka.clients.producer.ProducerRecord
import org.apache.kafka.common.TopicPartition
import org.apache.kafka.common.security.auth.SecurityProtocol
import org.apache.kafka.common.serialization.StringDeserializer
import org.apache.kafka.common.serialization.StringSerializer
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import java.net.ServerSocket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.util.*
import kotlin.concurrent.thread
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail
import no.nav.sykepenger.libs.postgres.TestDatabase as PostgresTestDatabase

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
internal class AppTest {
    private val rapidTopic = "tbd.rapid.v1"
    private val testDatabase = PostgresTestDatabase.start()
    private val kafka = TestKafka.start()
    private val kafkaConfig = TestKafkaConfig(kafka.bootstrapServers)
    private val httpPort = ServerSocket(0).use { it.localPort }
    private val httpClient = HttpClient.newHttpClient()

    @BeforeAll
    fun startApplikasjonen() {
        kafka.opprettTopics(rapidTopic)
        thread(name = "applikasjon", isDaemon = true) {
            launchApplication(
                env =
                    testDatabase.env() +
                        mapOf(
                            "DB_POOL_SIZE" to "2",
                            "HTTP_PORT" to httpPort.toString(),
                            "NAIS_APP_NAME" to "sp-sykepengegrunnlag",
                            "RAPID_APP_NAME" to "sp-sykepengegrunnlag",
                            "KAFKA_CONSUMER_GROUP_ID" to "sp-sykepengegrunnlag-test",
                            "KAFKA_RAPID_TOPIC" to rapidTopic,
                            "KAFKA_RESET_POLICY" to "earliest",
                            "AZURE_APP_CLIENT_ID" to "sp-sykepengegrunnlag",
                            "AZURE_OPENID_CONFIG_ISSUER" to "http://localhost/azure",
                            "AZURE_OPENID_CONFIG_JWKS_URI" to "http://localhost/azure/jwks",
                            "TILGANG_LES" to "les",
                            "ELECTOR_SSE_URL" to "http://localhost:${ServerSocket(0).use { it.localPort }}/sse",
                            "HOSTNAME" to "test-pod",
                        ),
                kafkaConfig = kafkaConfig,
                spedisjonClient = FakeSpedisjon().client,
                rettighetskategoriClient = FakeRettighetskategori().client,
                inntektskomponentenClient = FakeInntektskomponenten().client,
                personProvider = FakePersonProvider(),
                tilgangskontroll = FakeTilgangskontroll(),
                spleis = FakeSpleis().client,
            )
        }
        ventTil("applikasjonen er klar") { statuskode("/isready") == 200 }
    }

    @Test
    fun `svarer på helsesjekker`() {
        assertEquals(200, statuskode("/isalive"))
        assertEquals(200, statuskode("/isready"))
    }

    @Test
    fun `krever innlogging for API-et og viser OpenAPI-specen`() {
        assertEquals(401, statuskode("/api/personer/${UUID.randomUUID()}/sykepengegrunnlag?skjaeringstidspunkt=2026-01-01"))
        assertEquals(200, statuskode("/api/openapi.json"))
    }

    @Test
    fun `svarer på ping med pong`() {
        val pingId = UUID.randomUUID().toString()
        val partition = TopicPartition(rapidTopic, 0)
        KafkaConsumer(
            kafkaConfig.consumerConfig("test-${UUID.randomUUID()}", Properties()),
            StringDeserializer(),
            StringDeserializer(),
        ).use { consumer ->
            consumer.assign(listOf(partition))
            consumer.seekToEnd(listOf(partition))
            consumer.position(partition)

            KafkaProducer(kafkaConfig.producerConfig(Properties()), StringSerializer(), StringSerializer()).use { producer ->
                producer
                    .send(
                        ProducerRecord(
                            rapidTopic,
                            """{"@event_name":"ping","@id":"$pingId","ping_time":"${LocalDateTime.now()}"}""",
                        ),
                    ).get()
            }

            val frist = Instant.now().plusSeconds(15)
            while (Instant.now() < frist) {
                val pong =
                    consumer
                        .poll(Duration.ofMillis(250))
                        .map { it.value() }
                        .firstOrNull { it.contains("\"pong\"") && it.contains(pingId) }
                if (pong != null) {
                    assertTrue(pong.contains("\"app_name\":\"sp-sykepengegrunnlag\""), pong)
                    return
                }
            }
            fail("Fikk ikke pong på ping $pingId")
        }
    }

    private fun statuskode(path: String): Int? =
        runCatching {
            httpClient
                .send(
                    HttpRequest.newBuilder(URI("http://localhost:$httpPort$path")).GET().build(),
                    HttpResponse.BodyHandlers.discarding(),
                ).statusCode()
        }.getOrNull()

    private fun ventTil(
        beskrivelse: String,
        betingelse: () -> Boolean,
    ) {
        val frist = Instant.now().plusSeconds(60)
        while (Instant.now() < frist) {
            if (betingelse()) return
            Thread.sleep(100)
        }
        fail("Ventet for lenge på at $beskrivelse")
    }

    private class TestKafkaConfig(
        private val bootstrapServers: String,
    ) : Config {
        override fun producerConfig(properties: Properties) =
            Properties().apply {
                put(BOOTSTRAP_SERVERS_CONFIG, bootstrapServers)
                put(SECURITY_PROTOCOL_CONFIG, SecurityProtocol.PLAINTEXT.name)
                put(ProducerConfig.ACKS_CONFIG, "all")
                put(ProducerConfig.LINGER_MS_CONFIG, "0")
                putAll(properties)
            }

        override fun consumerConfig(
            groupId: String,
            properties: Properties,
        ) = Properties().apply {
            put(BOOTSTRAP_SERVERS_CONFIG, bootstrapServers)
            put(SECURITY_PROTOCOL_CONFIG, SecurityProtocol.PLAINTEXT.name)
            put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, "false")
            putAll(properties)
            put(ConsumerConfig.GROUP_ID_CONFIG, groupId)
        }

        override fun adminConfig(properties: Properties) =
            Properties().apply {
                put(BOOTSTRAP_SERVERS_CONFIG, bootstrapServers)
                put(SECURITY_PROTOCOL_CONFIG, SecurityProtocol.PLAINTEXT.name)
                putAll(properties)
            }
    }
}
