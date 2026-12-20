package dev.stringdeck.data

import java.util.Locale

fun gb(bytes: Double): String = String.format(Locale.US, "%.1f", bytes / 1_073_741_824.0)

fun bytesShort(bytes: Double): String = when {
    bytes >= 1_073_741_824 -> String.format(Locale.US, "%.1f GB", bytes / 1_073_741_824.0)
    bytes >= 1_048_576 -> String.format(Locale.US, "%.0f MB", bytes / 1_048_576.0)
    else -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
}

/** Network rate as (number, unit). */
fun rate(bytesPerSec: Double): Pair<String, String> = when {
    bytesPerSec >= 1_048_576 -> String.format(Locale.US, "%.1f", bytesPerSec / 1_048_576.0) to "MB/s"
    bytesPerSec >= 1024 -> String.format(Locale.US, "%.0f", bytesPerSec / 1024.0) to "KB/s"
    else -> "0" to "KB/s"
}

fun uptime(sec: Long): String {
    val d = sec / 86_400
    val h = (sec % 86_400) / 3600
    val m = (sec % 3600) / 60
    return when {
        d > 0 -> "${d}d ${h}h"
        h > 0 -> "${h}h ${m}m"
        else -> "${m}m"
    }
}

fun ghz(mhz: Double?): String = if (mhz == null) "—" else String.format(Locale.US, "%.1f", mhz / 1000.0)
