package org.sankar.chatnow.auth

/**
 * Pure Kotlin TOTP (RFC 6238) implementation shared by server and client.
 *
 * Both sides use the same [generate] and [verify] functions, guaranteeing
 * the algorithm and step tolerance cannot drift out of sync.
 */
object Totp {

    /**
     * Generate a 6-digit TOTP code for [base32Secret] at [epochSeconds].
     *
     * [epochSeconds] is the Unix timestamp in seconds, usually obtained from the
     * platform clock (e.g. `System.currentTimeMillis() / 1000L` on JVM or
     * `Clock.System.now().epochSeconds` via kotlinx-datetime).
     */
    fun generate(base32Secret: String, epochSeconds: Long): String {
        val key = decodeBase32(base32Secret)
        val counter = epochSeconds / 30L
        val message = counter.toBigEndianBytes()
        val hmac = hmacSha1(key, message)
        return truncateHmac(hmac)
    }

    /**
     * Verify a TOTP code with a ±[tolerance] step window (default ±1 = ±30 seconds).
     * [epochSeconds] should be the verifier's current Unix timestamp.
     */
    fun verify(base32Secret: String, code: String, tolerance: Int = 1, epochSeconds: Long): Boolean {
        for (i in -tolerance..tolerance) {
            if (generate(base32Secret, epochSeconds + i * 30L) == code) return true
        }
        return false
    }

    // ─── Base32 (RFC 4648) ───────────────────────────────────────────────────

    private const val BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"

    /** Encode bytes to Base32 (no padding). */
    fun encodeBase32(data: ByteArray): String {
        val sb = StringBuilder()
        var buffer = 0
        var bitsLeft = 0
        for (b in data) {
            buffer = (buffer shl 8) or (b.toInt() and 0xFF)
            bitsLeft += 8
            while (bitsLeft >= 5) {
                bitsLeft -= 5
                sb.append(BASE32_ALPHABET[(buffer shr bitsLeft) and 0x1F])
            }
        }
        if (bitsLeft > 0) sb.append(BASE32_ALPHABET[(buffer shl (5 - bitsLeft)) and 0x1F])
        return sb.toString()
    }

    /** Decode Base32 string (case-insensitive, padding optional) to raw bytes. */
    fun decodeBase32(input: String): ByteArray {
        val cleaned = input.uppercase().trimEnd('=')
        var buffer = 0L
        var bitsLeft = 0
        val result = mutableListOf<Byte>()
        for (char in cleaned) {
            val value = BASE32_ALPHABET.indexOf(char)
            if (value < 0) continue
            buffer = (buffer shl 5) or value.toLong()
            bitsLeft += 5
            if (bitsLeft >= 8) {
                bitsLeft -= 8
                result.add(((buffer shr bitsLeft) and 0xFF).toByte())
            }
        }
        return result.toByteArray()
    }

    // ─── HMAC-SHA1 (RFC 2104) ────────────────────────────────────────────────

    private fun hmacSha1(key: ByteArray, data: ByteArray): ByteArray {
        val blockSize = 64
        val normalizedKey = if (key.size > blockSize) sha1(key) else key
        val paddedKey = normalizedKey.copyOf(blockSize)
        val ipad = ByteArray(blockSize) { (paddedKey[it].toInt() xor 0x36).toByte() }
        val opad = ByteArray(blockSize) { (paddedKey[it].toInt() xor 0x5C).toByte() }
        val inner = sha1(ipad + data)
        return sha1(opad + inner)
    }

    /** Pure Kotlin SHA-1 (RFC 3174). */
    private fun sha1(input: ByteArray): ByteArray {
        var h0 = 0x67452301
        var h1 = 0xEFCDAB89.toInt()
        var h2 = 0x98BADCFE.toInt()
        var h3 = 0x10325476
        var h4 = 0xC3D2E1F0.toInt()

        val msgLen = input.size
        val bitLen = msgLen.toLong() * 8
        val padded = input.copyOf(((msgLen + 8) / 64 + 1) * 64).also { arr ->
            arr[msgLen] = 0x80.toByte()
            for (i in 0 until 8) arr[arr.size - 8 + i] = ((bitLen shr (56 - 8 * i)) and 0xFF).toByte()
        }

        for (chunkStart in padded.indices step 64) {
            val w = IntArray(80)
            for (i in 0 until 16) {
                w[i] = ((padded[chunkStart + i * 4].toInt() and 0xFF) shl 24) or
                        ((padded[chunkStart + i * 4 + 1].toInt() and 0xFF) shl 16) or
                        ((padded[chunkStart + i * 4 + 2].toInt() and 0xFF) shl 8) or
                        (padded[chunkStart + i * 4 + 3].toInt() and 0xFF)
            }
            for (i in 16 until 80) {
                val v = w[i - 3] xor w[i - 8] xor w[i - 14] xor w[i - 16]
                w[i] = (v shl 1) or (v ushr 31)
            }
            var a = h0; var b = h1; var c = h2; var d = h3; var e = h4
            for (i in 0 until 80) {
                val (f, k) = when {
                    i < 20 -> ((b and c) or (b.inv() and d)) to 0x5A827999
                    i < 40 -> (b xor c xor d) to 0x6ED9EBA1
                    i < 60 -> ((b and c) or (b and d) or (c and d)) to 0x8F1BBCDC.toInt()
                    else   -> (b xor c xor d) to 0xCA62C1D6.toInt()
                }
                val temp = ((a shl 5) or (a ushr 27)) + f + e + k + w[i]
                e = d; d = c; c = (b shl 30) or (b ushr 2); b = a; a = temp
            }
            h0 += a; h1 += b; h2 += c; h3 += d; h4 += e
        }

        return ByteArray(20) { i ->
            val word = when (i / 4) { 0 -> h0; 1 -> h1; 2 -> h2; 3 -> h3; else -> h4 }
            ((word shr (24 - 8 * (i % 4))) and 0xFF).toByte()
        }
    }

    // ─── Helpers ─────────────────────────────────────────────────────────────

    /** Long → 8-byte big-endian (HOTP message format). */
    private fun Long.toBigEndianBytes(): ByteArray =
        ByteArray(8) { i -> ((this shr (56 - 8 * i)) and 0xFF).toByte() }

    /** RFC 4226 dynamic truncation → 6-digit OTP string. */
    private fun truncateHmac(hmac: ByteArray): String {
        val offset = hmac[hmac.size - 1].toInt() and 0x0F
        val code = ((hmac[offset].toInt() and 0x7F) shl 24) or
                ((hmac[offset + 1].toInt() and 0xFF) shl 16) or
                ((hmac[offset + 2].toInt() and 0xFF) shl 8) or
                (hmac[offset + 3].toInt() and 0xFF)
        return (code % 1_000_000).toString().padStart(6, '0')
    }
}
