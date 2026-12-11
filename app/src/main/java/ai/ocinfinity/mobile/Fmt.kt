package ai.ocinfinity.mobile

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Fmt {
    fun relative(epochMs: Long): String {
        if (epochMs <= 0L) return ""
        val delta = System.currentTimeMillis() - epochMs
        return when {
            delta < 60_000L -> "now"
            delta < 3_600_000L -> "${delta / 60_000L}m"
            delta < 86_400_000L -> "${delta / 3_600_000L}h"
            delta < 7 * 86_400_000L -> "${delta / 86_400_000L}d"
            else -> SimpleDateFormat("d MMM", Locale.getDefault()).format(Date(epochMs))
        }
    }

    fun clock(epochMs: Long): String =
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(epochMs))

    fun money(usd: Double): String = when {
        usd <= 0.0 -> ""
        usd < 0.01 -> "<\$0.01"
        else -> String.format(Locale.US, "$%.2f", usd)
    }

    fun tokens(count: Long): String = when {
        count <= 0L -> ""
        count < 1_000L -> "$count"
        count < 1_000_000L -> String.format(Locale.US, "%.1fk", count / 1000.0)
        else -> String.format(Locale.US, "%.1fM", count / 1_000_000.0)
    }

    fun duration(ms: Long): String = when {
        ms < 1_000L -> "${ms}ms"
        ms < 60_000L -> String.format(Locale.US, "%.1fs", ms / 1000.0)
        else -> "${ms / 60_000L}m ${(ms % 60_000L) / 1000}s"
    }
}
