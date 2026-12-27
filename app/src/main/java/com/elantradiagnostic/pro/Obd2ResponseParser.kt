package com.elantradiagnostic.pro

/**
 * Result of a sequential Mode 01 supported-PID scan.
 * Responses are retained in request order for the diagnostic report.
 */
internal data class PidDiscoveryResult(
    val supportedPids: Set<Int>,
    val responses: List<String>,
    val completed: Boolean,
    val failedRangeStart: Int? = null
)

/**
 * Decodes Mode 01 supported-PID bitmaps (four data bytes).
 *
 * [rangeStartPid] is the queried base PID: 00, 20, 40 ... E0 (hex).
 * The bitmap's final bit announces the next range; it is not a data PID.
 */
internal object Obd2ResponseParser {

    private fun validateRangeStart(rangeStartPid: Int) {
        require(rangeStartPid in 0x00..0xE0 && rangeStartPid % 0x20 == 0) {
            "Mode 01 support range must start at 00, 20, 40 ... E0"
        }
    }

    /**
     * Finds a complete matching 41xx + four-byte bitmap on one response line.
     * Bytes from separate ELM327 lines are never concatenated.
     */
    private fun bitmap(response: String, rangeStartPid: Int): String? {
        val pattern = Regex("(?<![0-9A-F])41%02X([0-9A-F]{8})(?![0-9A-F])".format(rangeStartPid))
        for (line in response.uppercase().lineSequence()) {
            val compactLine = line.filterNot(Char::isWhitespace)
            val match = pattern.find(compactLine)
            if (match != null) return match.groupValues[1]
        }
        return null
    }

    /**
     * Performs the Mode 01 discovery handshake in order. [exchange] must return
     * only after the adapter's complete response prompt has been received.
     * A malformed or missing range stops discovery; already confirmed PIDs are
     * retained but [PidDiscoveryResult.completed] remains false.
     */
    fun discoverSupportedPids(exchange: (String) -> String): PidDiscoveryResult {
        val discovered = linkedSetOf<Int>()
        val responses = mutableListOf<String>()
        var rangeStart = 0x00

        while (true) {
            val command = "01" + rangeStart.toString(16).uppercase().padStart(2, '0')
            val response = exchange(command)
            responses += response

            val rangePids = supportedPids(response, rangeStart)
                ?: return PidDiscoveryResult(discovered, responses, false, rangeStart)
            discovered += rangePids

            val nextRange = nextRangeStart(response, rangeStart)
                ?: return PidDiscoveryResult(discovered, responses, true)

            rangeStart = nextRange
        }
    }

    /**
     * Returns absolute data PID numbers as integers, or null when a complete,
     * matching support bitmap is absent. The 32nd bit is only a continuation flag.
     */
    fun supportedPids(response: String, rangeStartPid: Int = 0x00): Set<Int>? {
        validateRangeStart(rangeStartPid)
        val bits = bitmap(response, rangeStartPid) ?: return null
        val bytes = IntArray(4) { index ->
            bits.substring(index * 2, index * 2 + 2).toInt(16)
        }

        return (1..31).filterTo(linkedSetOf()) { offset ->
            val byteIndex = (offset - 1) / 8
            val bitIndex = 7 - ((offset - 1) % 8)
            (bytes[byteIndex] and (1 shl bitIndex)) != 0
        }.mapTo(linkedSetOf()) { rangeStartPid + it }
    }

    /**
     * Returns the next support-bitmap request base only when the final bit is set.
     * The E0 range is terminal for standardized 8-bit Mode 01 PIDs.
     */
    fun nextRangeStart(response: String, rangeStartPid: Int = 0x00): Int? {
        validateRangeStart(rangeStartPid)
        if (rangeStartPid == 0xE0) return null
        val bits = bitmap(response, rangeStartPid) ?: return null
        val lastByte = bits.substring(6, 8).toInt(16)
        return (rangeStartPid + 0x20).takeIf { (lastByte and 0x01) != 0 }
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
