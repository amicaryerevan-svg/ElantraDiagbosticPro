package com.elantradiagnostic.pro

/**
 * Decodes SAE J1979 Mode 01 supported-PID bitmaps.
 * Each 41 xx response contains four bitmap bytes; bit 32 signals continuation.
 */
internal object Obd2ResponseParser {
    private val bitmapPattern = Regex("(?i)(?<![0-9A-F])41\\s*([0-9A-F]{2})\\s*([0-9A-F]{8})(?![0-9A-F])")

    /**
     * Returns actual decimal PID numbers for a support range, or null when the
     * response is incomplete or does not match [requestedBasePid].
     * Valid bases are 00, 20, 40, 60, 80, A0, C0 and E0.
     */
    fun supportedPids(response: String, requestedBasePid: Int = 0): Set<Int>? {
        require(requestedBasePid in 0..0xE0 && requestedBasePid % 0x20 == 0) {
            "PID support base must be one of 00, 20, 40, 60, 80, A0, C0 or E0"
        }
        val expectedHeader = requestedBasePid.toString(16).uppercase().padStart(2, '0')
        val match = bitmapPattern.find(response) ?: return null
        if (!match.groupValues[1].equals(expectedHeader, ignoreCase = true)) return null

        val bitmap = match.groupValues[2]
        val bytes = IntArray(4) { index ->
            bitmap.substring(index * 2, index * 2 + 2).toInt(16)
        }
        return (1..32).filter { index ->
            val byteIndex = (index - 1) / 8
            val bitIndex = 7 - ((index - 1) % 8)
            (bytes[byteIndex] and (1 shl bitIndex)) != 0
        }.mapTo(linkedSetOf()) { requestedBasePid + it }
    }

    /** Returns the next support query only when the range continuation bit is set. */
    fun nextRangeCommand(response: String, requestedBasePid: Int = 0): String? {
        val supported = supportedPids(response, requestedBasePid) ?: return null
        val nextBase = requestedBasePid + 32
        if (nextBase > 0xE0 || nextBase !in supported) return null
        return "01" + nextBase.toString(16).uppercase().padStart(2, '0')
    }

    fun describeSupportedPids(supportedPids: Set<Int>): String {
        val pidList = if (supportedPids.isEmpty()) "не перечислены" else
            supportedPids.sorted().joinToString(", ") {
                it.toString(16).uppercase().padStart(2, '0')
            }
        val rpm = if (12 in supportedPids) "поддерживается" else "не заявлен"
        val coolant = if (5 in supportedPids) "поддерживается" else "не заявлен"
        return "Поддерживаемые стандартные PID: $pidList\\n" +
            "Обороты двигателя (010C): $rpm\\n" +
            "Температура охлаждающей жидкости (0105): $coolant"
    }
}
