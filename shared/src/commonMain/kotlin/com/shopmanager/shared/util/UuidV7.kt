package com.shopmanager.shared.util

import kotlinx.datetime.Clock
import kotlin.random.Random

/**
 * Pure Kotlin Multiplatform RFC 9562 UUIDv7 generator.
 */
object UuidV7 {
    fun generate(timestampMs: Long = Clock.System.now().toEpochMilliseconds()): String {
        val bytes = Random.nextBytes(16)

        // 48-bit big-endian Unix epoch milliseconds
        bytes[0] = ((timestampMs ushr 40) and 0xFF).toByte()
        bytes[1] = ((timestampMs ushr 32) and 0xFF).toByte()
        bytes[2] = ((timestampMs ushr 24) and 0xFF).toByte()
        bytes[3] = ((timestampMs ushr 16) and 0xFF).toByte()
        bytes[4] = ((timestampMs ushr 8) and 0xFF).toByte()
        bytes[5] = (timestampMs and 0xFF).toByte()

        // Version 7 (0111) in top 4 bits of byte 6
        bytes[6] = ((bytes[6].toInt() and 0x0F) or 0x70).toByte()
        // Variant RFC 4122/9562 (10xx) in top 2 bits of byte 8
        bytes[8] = ((bytes[8].toInt() and 0x3F) or 0x80).toByte()

        val hex = CharArray(36)
        var out = 0
        for (i in 0 until 16) {
            if (i == 4 || i == 6 || i == 8 || i == 10) {
                hex[out++] = '-'
            }
            val v = bytes[i].toInt() and 0xFF
            hex[out++] = HEX_DIGITS[v ushr 4]
            hex[out++] = HEX_DIGITS[v and 0x0F]
        }
        return hex.concatToString()
    }

    private val HEX_DIGITS = charArrayOf(
        '0', '1', '2', '3', '4', '5', '6', '7',
        '8', '9', 'a', 'b', 'c', 'd', 'e', 'f',
    )
}
