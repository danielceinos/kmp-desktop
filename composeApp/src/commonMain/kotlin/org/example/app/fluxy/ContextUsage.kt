package org.example.app.fluxy

/** Pure helpers for the context usage indicator. */
object ContextUsage {
    /** Fraction of context used, in 0..1. Returns 0 when total is unknown or zero. */
    fun fraction(used: Int?, total: Int?): Float {
        if (total == null || total <= 0) return 0f
        val u = used ?: 0
        return u.toFloat() / total.toFloat()
    }

    /** Percentage of context used, truncated to an integer. */
    fun percentage(used: Int?, total: Int?): Int = (fraction(used, total) * 100).toInt()

    /** True when usage is at or above the 80% warning threshold. */
    fun isHighUsage(fraction: Float): Boolean = fraction >= 0.8f
}