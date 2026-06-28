package org.sankar.chatnow

class JVMPlatform : Platform {
    override val name: String = "Java ${System.getProperty("java.version")}"
    override val defaultServerUrl: String = System.getenv("SERVER_URL") ?: "http://localhost:8080"
}

actual fun getPlatform(): Platform = JVMPlatform()