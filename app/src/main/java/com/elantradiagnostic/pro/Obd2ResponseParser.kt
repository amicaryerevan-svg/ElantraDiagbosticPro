package com.elantradiagnostic.pro

/**
 * Decodes Mode 01 supported-PID bitmaps (four data bytes).
 *
 * [rangeStartPid] is the queried base PID: 00, 20, 40 ... E0 (hex).
 * The bitmap advertises the following 32 PIDs, most-significant bit first.
 */
internal object Obd2ResponseParser {

    private fun validateRangeStart(rangeStartPid: Int) {
        require(rangeStartPid in 0x00..0xE0 && rangeStartPid % 0x20 == 0) {
            "Mode 01 support range must start at 00, 20, 40 ... E0"
        }
    }

    /**
     * Returns absolute hexadecimal PID numbers as integers (for example 0x0C),
     * or null when a complete, matching 41xx response is not present.
     */
    fun supportedPids(response: String, rangeStartPid: Int = 0x00): Set<Int>? {
        validateRangeStart(rangeStartPid)
        val header = "41%02X".format(rangeStartPid)
        val compact = response.uppercase().filter { it in '0'..'9' || it in 'A'..'F' }
        val bitmap = Regex(header + "([0-9A-F]{8})").find(compact)
            ?.groupValues?.get(1) ?: return null
        val bytes = IntArray(4) { index ->
            bitmap.substring(index * 2, index * 2 + 2).toInt(16)
        }

        return (1..32).map { offset -> rangeStartPid + offset }
            .filter { pid ->
                // PID 100 is outside the standardized 8-bit PID space; the
                // final bit of the E0 bitmap is reserved and must not be exposed.
                if (pid > 0xFF) return@filter false
                val offset = pid - rangeStartPid
                val byteIndex = (offset - 1) / 8
                val bitIndex = 7 - ((offset - 1) % 8)
                (bytes[byteIndex] and (1 shl bitIndex)) != 0
            }.toSet()
    }

    /**
     * Returns the next support-bitmap request base (00 -> 20 -> 40 ...),
     * but only when the current bitmap's continuation bit is set.
     */
    fun nextRangeStart(response: String, rangeStartPid: Int = 0x00): Int? {
        validateRangeStart(rangeStartPid)
        if (rangeStartPid == 0xE0) return null
        val supported = supportedPids(response, rangeStartPid) ?: return null
        val continuationPid = rangeStartPid + 0x20
        return continuationPid.takeIf { it in supported }
    }

    fun describeSupportedPids(supportedPids: Set<Int>): String {
        val pidList = if (supportedPids.isEmpty()) {
            "не перечислены"
        } else {
            supportedPids.sorted().joinToString(", ") {
                it.toString(16).uppercase().padStart(2, '0')
            }
        }
        val rpm = if (0x0C in supportedPids) "поддерживается" else "не заявлен"
        val coolant = if (0x05 in supportedPids) "поддерживается" else "не заявлен"

        return "Поддерживаемые PID: $pidList\n" +
            "Обороты двигателя (010C): $rpm\n" +
            "Температура охлаждающей жидкости (0105): $coolant"
    }
}
