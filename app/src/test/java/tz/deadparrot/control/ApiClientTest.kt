package tz.deadparrot.control

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ApiClientTest {
    private lateinit var server: MockWebServer
    private lateinit var api: ApiClient

    @Before
    fun setUp() {
        server = MockWebServer().also { it.start() }
        api = ApiClient("${server.hostName}:${server.port}", "secret")
    }

    @After
    fun tearDown() = server.shutdown()

    private fun json(body: String, code: Int = 200) =
        MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)

    @Test
    fun statusParsesAndSendsBearerToken() {
        server.enqueue(
            json(
                """{"state":"RUNNING","active":true,"liveMonitorEnabled":true,"hostMonitorVolume":40,
                "repeaterEnabled":false,"recordingEnabled":false,"listening":true,"error":null}""",
            ),
        )
        val status = api.status()
        assertTrue(status.monitoring)
        assertEquals(40, status.hostMonitorVolume)
        assertEquals(null, status.error)
        val request = server.takeRequest()
        assertEquals("/api/status", request.path)
        assertEquals("Bearer secret", request.getHeader("Authorization"))
    }

    @Test
    fun liveMonitorSendsFormBody() {
        server.enqueue(json("""{"liveMonitorEnabled":true}"""))
        api.setLiveMonitor(true)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/audio/live-monitor", request.path)
        assertEquals("enabled=true", request.body.readUtf8())
    }

    @Test
    fun startSendsEmptyJsonObject() {
        server.enqueue(json("""{"accepted":true,"state":"STARTING"}""", 202))
        api.start()
        val request = server.takeRequest()
        assertEquals("{}", request.body.readUtf8())
        assertTrue(request.getHeader("Content-Type")!!.startsWith("application/json"))
    }

    @Test
    fun errorBodyBecomesMessage() {
        server.enqueue(MockResponse().setResponseCode(409).setBody("Stop the repeater before probing audio formats."))
        val e = assertThrows(ApiException::class.java) { api.runAudioProbe() }
        assertEquals("Stop the repeater before probing audio formats.", e.message)
        assertEquals(409, e.code)
    }

    @Test
    fun unauthorizedHasHelpfulMessage() {
        server.enqueue(MockResponse().setResponseCode(401).setBody("Authentication required."))
        val e = assertThrows(ApiException::class.java) { api.status() }
        assertTrue(e.message!!.contains("token"))
    }

    @Test
    fun saveOptionsSendsAllSevenFlags() {
        server.enqueue(json("""{"saved":true}"""))
        api.saveOptions(Options(spyMode = true))
        val form = server.takeRequest().body.readUtf8().split("&").associate { it.substringBefore("=") to it.substringAfter("=") }
        assertEquals(7, form.size)
        assertEquals("true", form["spyMode"])
        assertFalse(form["markerMode"].toBoolean())
    }

    @Test
    fun baseUrlNormalization() {
        assertEquals("http://192.168.1.5:8765/", ApiClient.normalizeBaseUrl("192.168.1.5:8765").toString())
        assertThrows(ApiException::class.java) { ApiClient.normalizeBaseUrl("  ") }
    }
}
