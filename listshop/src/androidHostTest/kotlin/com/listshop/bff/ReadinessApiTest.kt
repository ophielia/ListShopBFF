package com.listshop.bff

import com.listshop.bff.remote.impl.ReadinessApi
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import kotlin.test.*

class ReadinessApiTest {
    @Test
    fun readinessRequiresAnUncachedUnauthenticated200() = runBlocking {
        val server = MockWebServer()
        val engine = OkHttp.create()
        val api = ReadinessApi(engine, server.url("/api/").toString())
        try {
            for (status in listOf(200, 503, 404, 204, 302)) {
                val response = MockResponse().setResponseCode(status)
                if (status == 302) response.setHeader("Location", "/login")
                server.enqueue(response)
                assertEquals(status == 200, api.isReady())
                val request = server.takeRequest()
                assertEquals("GET", request.method)
                assertEquals("/api/health/ready", request.path)
                assertNull(request.getHeader("Authorization"))
                assertEquals("no-cache, no-store", request.getHeader("Cache-Control"))
            }
        } finally {
            api.close()
            engine.close()
            server.shutdown()
        }
    }
}
