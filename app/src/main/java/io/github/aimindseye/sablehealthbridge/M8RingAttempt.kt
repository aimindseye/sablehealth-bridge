package io.github.aimindseye.sablehealthbridge

import android.content.Context
import io.github.aimindseye.sablehealthbridge.core.M8_RING_DAYS
import java.time.Instant

/** Diagnostic only. No consent, account binding, or measurement is exported by this label. */
internal fun m8RingDisplayStatus(context: Context): String =
    synchronized(m8RingLock) {
        val prefs = context.getSharedPreferences(M8_RING_PREFS, Context.MODE_PRIVATE)
        val status = prefs.getString("status", "Off").orEmpty()
        val time = prefs.getLong("last_attempt_ms", 0L)
        val day = prefs.getInt("last_attempt_day", 0)
        if (prefs.contains("generation") && time > 0 && day in 1..M8_RING_DAYS) {
            "$status\nLast automatic attempt: ${Instant.ofEpochMilli(time)} · $day day(s) ago"
        } else {
            status
        }
    }
