package org.sankar.chatnow.chat

import kotlinx.datetime.Clock
import kotlin.random.Random

private const val ULID_ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"

fun generateUlid(
    timestampMillis: Long = Clock.System.now().toEpochMilliseconds(),
    random: Random = Random.Default,
): String {
    val chars = CharArray(26)
    var time = timestampMillis
    for (index in 9 downTo 0) {
        chars[index] = ULID_ALPHABET[(time and 31L).toInt()]
        time = time shr 5
    }
    repeat(16) { offset ->
        chars[10 + offset] = ULID_ALPHABET[random.nextInt(ULID_ALPHABET.length)]
    }
    return chars.concatToString()
}

/**
 * Convenience overload for iOS/Swift callers where SKIE cannot bridge
 * Kotlin's [Random.Default] singleton. Generates a ULID with the current
 * timestamp and the default random source.
 */
fun generateUlidDefault(): String = generateUlid()
