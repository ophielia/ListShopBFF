package com.listshop.bff.remote.impl

import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode

internal const val READINESS_PATH = "/actuator/health/readiness"

internal class ReadinessApi(engine: HttpClientEngine, baseUrl: String) : AutoCloseable {
    private val url = baseUrl.trimEnd('/').let {
        if ("://" in it) it else "https://$it"
    } + READINESS_PATH

    // Share the SDK engine, but never inherit authentication or follow a redirect to a login page.
    private val client = HttpClient(engine) {
        followRedirects = false
    }

    suspend fun isReady(): Boolean = client.prepareGet(url) {
        header(HttpHeaders.CacheControl, "no-cache, no-store")
    }.execute { it.status == HttpStatusCode.OK }

    override fun close() = client.close()
}
