package org.sankar.chatnow

import web.navigator.navigator

class JsPlatform : Platform {
    private val userAgent = navigator.userAgent
    private val browserList = listOf("Chrome", "Firefox", "Safari", "Edge")

    override val name: String = userAgent.findAnyOf(browserList, ignoreCase = true)
        ?.let { (startIndex) -> userAgent.substring(startIndex).substringBefore(" ").substringBefore("/") }
        ?: "Unknown"
    override val defaultServerUrl: String = "http://localhost:8080"
}

actual fun getPlatform(): Platform = JsPlatform()