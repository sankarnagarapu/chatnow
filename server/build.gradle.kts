plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.ktor)
    alias(libs.plugins.kotlinSerialization)
}

group = "org.sankar.chatnow"
version = "1.0.0"
application {
    mainClass = "org.sankar.chatnow.ApplicationKt"
}

dependencies {
    implementation(projects.core)
    implementation(libs.logback)
    implementation(libs.ktor.serverCore)
    implementation(libs.ktor.serverNetty)
    implementation(libs.ktor.serverContentNegotiation)
    implementation(libs.ktor.serverAuth)
    implementation(libs.ktor.serverAuthJwt)
    implementation(libs.ktor.serverWebsockets)
    implementation(libs.ktor.clientCio)
    implementation(libs.ktorClientContentNegotiation)
    implementation(libs.ktorClientSerializationKotlinJson)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.datetime)
    implementation(libs.nimbus.jose.jwt)
    implementation(libs.hikaricp)
    implementation(libs.flyway.core)
    implementation(libs.flyway.database.postgresql)
    runtimeOnly(libs.postgresql)
    implementation(libs.kotlinx.coroutines.core)
    testImplementation(libs.ktor.serverTestHost)
    testImplementation(libs.kotlin.testJunit)
    runtimeOnly(libs.h2)
}

/**
 * Gradle task that generates a random 64-character hex JWT secret
 * and writes it to the server module's .jwt_secret file if it does not already exist.
 * The secret is used by the server as a fallback when JWT_SECRET env var is not set.
 */
abstract class GenerateJwtSecretTask : DefaultTask() {
    @get:OutputFile
    abstract val secretFile: RegularFileProperty

    @TaskAction
    fun generate() {
        val file = secretFile.get().asFile
        if (!file.exists()) {
            val chars = "0123456789abcdef"
            val secret = buildString {
                repeat(64) {
                    val idx = (Math.random() * chars.length).toInt()
                    append(chars[idx])
                }
            }
            file.writeText(secret)
            logger.lifecycle("Generated new JWT secret: ${file.absolutePath}")
        } else {
            logger.info("JWT secret already exists: ${file.absolutePath}")
        }
    }
}

tasks.register<GenerateJwtSecretTask>("generateJwtSecret") {
    secretFile.set(layout.buildDirectory.file("../.jwt_secret"))
}

// Generate JWT secret before classes task runs
// so it's available when the server starts
tasks.named("classes") {
    dependsOn("generateJwtSecret")
}