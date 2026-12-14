package com.elantradiagnostic.pro

/**
 * Decodes the standard OBD-II Mode 01 PID 00 support bitmap.
 *
 * A valid response contains 41 00 and four bitmap bytes on the same ELM327
 * response line. Keeping line boundaries prevents unrelated lines from being
 * concatenated into a false-positive bitmap.
 */
internal object Obd2ResponseParser {

    private val pidBitmapPattern = Regex("4100([0-9A-F]{8})")

    /**
     * Returns supported decimal PID numbers (1..32), or null if no complete
     * 41 00 response with a four-byte bitmap is present on one response line.
     */
    fun supportedPids(response: String): Set<Int>? {
        for (line in response.uppercase().lineSequence()) {
            val compactLine = line.filterNot(Char::isWhitespace)
            val bitmap = pidBitmapPattern.find(compactLine)?.groupValues?.get(1)
                ?: continue
            val bytes = IntArray(4) { index ->
                bitmap.substring(index * 2, index * 2 + 2).toInt(16)
            }

            return (1..32).filterTo(linkedSetOf()) { pid ->
                val byteIndex = (pid - 1) / 8
                val bitIndex = 7 - ((pid - 1) % 8)
                (bytes[byteIndex] and (1 shl bitIndex)) != 0
            }
        }
        return null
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

        return "Поддерживаемые PID 01–20: $pidList\n" +
            "Обороты двигателя (010C): $rpm\n" +
            "Температура охлаждающей жидкости (0105): $coolant"
    }
}
