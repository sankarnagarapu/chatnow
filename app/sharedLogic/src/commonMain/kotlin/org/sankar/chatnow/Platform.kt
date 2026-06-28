package org.sankar.chatnow

interface Platform {
    val name: String
    val defaultServerUrl: String
}

expect fun getPlatform(): Platform