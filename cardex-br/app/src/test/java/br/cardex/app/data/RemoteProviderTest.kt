package br.cardex.app.data

import br.cardex.app.data.recognition.remote.RemoteVehicleRecognitionProvider
import br.cardex.app.domain.model.RecognitionOutcome
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.SocketEffect
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.concurrent.TimeUnit

class RemoteProviderTest {
    private lateinit var server: MockWebServer
    private val image = File.createTempFile("safe", ".jpg").apply { writeBytes(ByteArray(64) { it.toByte() }); deleteOnExit() }
    private val client = OkHttpClient.Builder().readTimeout(1, TimeUnit.SECONDS).callTimeout(2, TimeUnit.SECONDS).build()

    @Before fun setUp() { server = MockWebServer(); server.start() }
    @After fun tearDown() { server.close() }

    private fun provider(online: Boolean = true) =
        RemoteVehicleRecognitionProvider(server.url("/").toString(), isOnline = { online }, client = client)

    @Test fun `envia multipart e interpreta sucesso`() = runTest {
        server.enqueue(MockResponse.Builder().code(200).body(
            """{"scan_id":"x","is_vehicle":true,"make":"Fiat","model":"Toro","confidence":0.4,"rarity":"INCOMUM",
               "alternatives":[{"make":"Fiat","model":"Strada","confidence":0.3}]}"""
        ).build())
        val outcome = provider().recognize(image, "client-123")
        val r = (outcome as RecognitionOutcome.Success).recognition
        assertEquals("Toro", r.model)
        assertTrue(r.isLowConfidence)

        val req = server.takeRequest()
        assertEquals("/v1/vehicles/recognize", req.url.encodedPath)
        assertTrue(req.headers["Content-Type"]!!.startsWith("multipart/form-data"))
        val body = req.body!!.utf8()
        assertTrue(body.contains("name=\"image\""))
        assertTrue(body.contains("pt-BR"))
        assertTrue(body.contains("name=\"country\""))
        assertTrue(body.contains("client-123"))
    }

    @Test fun `erro 500 vira ServerError`() = runTest {
        server.enqueue(MockResponse.Builder().code(500).body("{}").build())
        assertEquals(RecognitionOutcome.ServerError(500, null), provider().recognize(image, "c"))
    }

    @Test fun `erro com codigo multiple_vehicles`() = runTest {
        server.enqueue(MockResponse.Builder().code(422).body("""{"error":"multiple_vehicles"}""").build())
        assertEquals(RecognitionOutcome.MultipleVehicles, provider().recognize(image, "c"))
    }

    @Test fun `resposta que nunca chega vira Timeout`() = runTest {
        server.enqueue(MockResponse.Builder().onResponseStart(SocketEffect.Stall).build())
        assertEquals(RecognitionOutcome.Timeout, provider().recognize(image, "c"))
    }

    @Test fun `sem rede nem tenta enviar`() = runTest {
        assertEquals(RecognitionOutcome.Offline, provider(online = false).recognize(image, "c"))
        assertEquals(0, server.requestCount)
    }

    @Test fun `json invalido vira ServerError`() = runTest {
        server.enqueue(MockResponse.Builder().code(200).body("isto não é json").build())
        assertTrue(provider().recognize(image, "c") is RecognitionOutcome.ServerError)
    }

    @Test fun `envia token do cliente e repassa mensagem do servidor`() = runTest {
        server.enqueue(MockResponse.Builder().code(503).body(
            """{"error":"not_configured","message":"Servidor sem credencial configurada."}"""
        ).build())
        val withToken = RemoteVehicleRecognitionProvider(
            server.url("/").toString(), isOnline = { true },
            client = RemoteVehicleRecognitionProvider.defaultClient("tok-123"),
        )
        assertEquals(
            RecognitionOutcome.ServerError(503, "Servidor sem credencial configurada."),
            withToken.recognize(image, "c"),
        )
        assertEquals("tok-123", server.takeRequest().headers[RemoteVehicleRecognitionProvider.CLIENT_TOKEN_HEADER])
    }

    @Test fun `sem token nenhum cabecalho extra`() = runTest {
        server.enqueue(MockResponse.Builder().code(500).build())
        RemoteVehicleRecognitionProvider(server.url("/").toString(), isOnline = { true },
            client = RemoteVehicleRecognitionProvider.defaultClient()).recognize(image, "c")
        assertEquals(null, server.takeRequest().headers[RemoteVehicleRecognitionProvider.CLIENT_TOKEN_HEADER])
    }
}
