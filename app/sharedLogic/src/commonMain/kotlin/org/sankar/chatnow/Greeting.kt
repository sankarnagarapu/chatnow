package org.sankar.chatnow

import kotlin.js.JsExport
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.serialization.kotlinx.json.json
import kotlin.js.ExperimentalJsExport

@OptIn(ExperimentalJsExport::class)
@JsExport
class Greeting {
    private val platform = getPlatform()
    val defaultServerUrl: String = platform.defaultServerUrl

    private companion object {
        val client = HttpClient {
            install(HttpTimeout) {
                requestTimeoutMillis = 10_000
                connectTimeoutMillis = 5_000
            }
            install(ContentNegotiation) {
                json()
            }
        }
    }

    fun greet(): String {
        return sayHello(platform.name)
    }

    suspend fun fetchServerGreeting(serverUrl: String = platform.defaultServerUrl): String {
        return client.get(serverUrl).bodyAsText()
    }
}