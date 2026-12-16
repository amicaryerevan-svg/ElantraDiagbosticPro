package com.elantradiagnostic.pro

/**
 * Decodes the standard OBD-II Mode 01 PID 00 support bitmap.
 *
 * The response payload is 41 00 followed by four bytes. Bits announce PIDs
 * 01..20 (hex); the final bit (PID 20) is a continuation flag, not a data PID.
 */
internal object Obd2ResponseParser {

    private val pidBitmapPattern = Regex("4100([0-9A-F]{8})")

    private fun bitmap(response: String): String? {
        val compact = response.uppercase().filter { it in '0'..'9' || it in 'A'..'F' }
        return pidBitmapPattern.find(compact)?.groupValues?.get(1)
    }

    /**
     * Returns supported data PID numbers (1..31 decimal), or null if no valid
     * 41 00 response with a complete four-byte bitmap is present.
     * PID 20 (decimal 32) is deliberately excluded: it signals another bitmap.
     */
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

    /**
     * Returns true when the ECU advertises the next support bitmap, false when
     * this range is terminal, or null when the response is not a valid bitmap.
     */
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
