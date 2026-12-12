package com.elantradiagnostic.pro

/**
 * Decodes SAE J1979 Mode 01 supported-PID bitmaps.
 * The least-significant bit of the fourth byte is a continuation flag, not a PID.
 */
internal object Obd2ResponseParser {
    private val bitmapPattern = Regex("(?i)(?<![0-9A-F])41\\s*([0-9A-F]{2})\\s*([0-9A-F]{8})(?![0-9A-F])")

    fun supportedPids(response: String, requestedBasePid: Int = 0): Set<Int>? {
        require(requestedBasePid in 0..0xE0 && requestedBasePid % 0x20 == 0) {
            "PID support base must be one of 00, 20, 40, 60, 80, A0, C0 or E0"
        }
        val expectedHeader = requestedBasePid.toString(16).uppercase().padStart(2, '0')
        val match = bitmapPattern.find(response) ?: return null
        if (!match.groupValues[1].equals(expectedHeader, ignoreCase = true)) return null
        val bitmap = match.groupValues[2]
        val bytes = IntArray(4) { index -> bitmap.substring(index * 2, index * 2 + 2).toInt(16) }

        // Bits 1..31 announce actual PIDs. Bit 32 only announces another range.
        return (1..31).filter { index ->
            val byteIndex = (index - 1) / 8
            val bitIndex = 7 - ((index - 1) % 8)
            (bytes[byteIndex] and (1 shl bitIndex)) != 0
        }.mapTo(linkedSetOf()) { requestedBasePid + it }
    }

    /** Returns the next support query only when the separate continuation flag is set. */
    fun nextRangeCommand(response: String, requestedBasePid: Int = 0): String? {
        val expectedHeader = requestedBasePid.toString(16).uppercase().padStart(2, '0')
        val match = bitmapPattern.find(response) ?: return null
        if (!match.groupValues[1].equals(expectedHeader, ignoreCase = true)) return null
        val bitmap = match.groupValues[2]
        val continuationSet = (bitmap.takeLast(2).toInt(16) and 0x01) != 0
        val nextBase = requestedBasePid + 32
        if (!continuationSet || nextBase > 0xE0) return null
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
