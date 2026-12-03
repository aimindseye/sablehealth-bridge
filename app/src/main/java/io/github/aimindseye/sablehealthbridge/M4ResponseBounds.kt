package io.github.aimindseye.sablehealthbridge

import java.time.Instant
import java.time.ZoneId

private const val M4_RESPONSE_BYTES = 8 * 1024 * 1024
private const val M4_BUFFER = 8192

internal fun m4ReadBounded(stream: java.io.InputStream): ByteArray {
    val output = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(M4_BUFFER)
    while (true) {
        val count = stream.read(buffer)
        if (count < 0) break
        require(output.size() + count <= M4_RESPONSE_BYTES) { "M4 response limit" }
        output.write(buffer, 0, count)
    }
    return output.toByteArray()
}

internal fun m4CivilFilterTime(
    instant: Instant,
    zone: ZoneId,
): String = instant.atZone(zone).toLocalDateTime().format(java.time.format.DateTimeFormatter.ISO_LOCAL_DATE_TIME)
