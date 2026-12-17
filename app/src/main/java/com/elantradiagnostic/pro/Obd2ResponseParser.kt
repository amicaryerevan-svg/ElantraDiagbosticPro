package com.elantradiagnostic.pro

/**
 * Decodes the standard OBD-II Mode 01 PID 00 support bitmap.
 *
 * The 41 00 header and all four bitmap bytes must occur on one ELM327 line.
 * PID 20 (hex) is a continuation flag, not a data PID.
 */
internal object Obd2ResponseParser {

    private val pidBitmapPattern = Regex("4100([0-9A-F]{8})")

    private fun bitmap(response: String): String? {
        for (line in response.uppercase().lineSequence()) {
            val compactLine = line.filterNot(Char::isWhitespace)
            val match = pidBitmapPattern.find(compactLine)
            if (match != null) return match.groupValues[1]
        }
        return null
    }

    /** Returns supported data PID numbers (1..31 decimal), or null for an invalid response. */
    fun supportedPids(response: String): Set<Int>? {
        val bits = bitmap(response) ?: return null
        val bytes = IntArray(4) { index ->
            bits.substring(index * 2, index * 2 + 2).toInt(16)
        }

        return (1..31).filterTo(linkedSetOf()) { pid ->
            val byteIndex = (pid - 1) / 8
            val bitIndex = 7 - ((pid - 1) % 8)
            (bytes[byteIndex] and (1 shl bitIndex)) != 0
        }
    }

    /** True when the next support bitmap is advertised, false when terminal, null on invalid data. */
    fun hasNextSupportRange(response: String): Boolean? {
        val bits = bitmap(response) ?: return null
        val lastByte = bits.substring(6, 8).toInt(16)
        return (lastByte and 0x01) != 0
    }

    fun describeSupportedPids(supportedPids: Set<Int>): String {
        val pidList = if (supportedPids.isEmpty()) {
            "не перечислены"
        } else {
            supportedPids.sorted().joinToString(", ") {
                it.toString(16).uppercase().padStart(2, '0')
            }
        }
        val rpm = if (12 in supportedPids) "поддерживается" else "не заявлен"
        val coolant = if (5 in supportedPids) "поддерживается" else "не заявлен"

        return "Поддерживаемые PID 01–1F: $pidList\n" +
            "Обороты двигателя (010C): $rpm\n" +
            "Температура охлаждающей жидкости (0105): $coolant"
    }
}
