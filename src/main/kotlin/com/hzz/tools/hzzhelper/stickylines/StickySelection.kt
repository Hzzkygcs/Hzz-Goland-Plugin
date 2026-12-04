package com.hzz.tools.hzzhelper.stickylines

/** Declared from the first to be evicted to the last. */
enum class StickyPriority { MEDIUM, HIGH, SUPER_HIGH }

/** Rows are relative to the topmost visible editor row, so scopes opened above the viewport have a negative [headerRow]. */
data class StickyScope(val headerRow: Int, val endRow: Int, val priority: StickyPriority)

/**
 * @property hiddenHeaders rows that would be pinned but lost their place to a higher priority
 * @property gapAbove pinned rows with hidden rows directly before them
 * @property gapBelow the last pinned row, if hidden rows follow it
 */
data class StickySelection(
    val keptHeaders: Set<Int>,
    val hiddenHeaders: Set<Int>,
    val gapAbove: Set<Int>,
    val gapBelow: Int?,
)

/** Returns null when everything fits into [limit] rows and nothing has to be evicted. */
fun selectStickyRows(scopes: List<StickyScope>, limit: Int): StickySelection? {
    if (limit <= 0) return null

    // Scopes whose header is covered by (or above) a full panel and which still continue right below it.
    // Several scopes may share a header row; the row is as important as its most important active scope.
    val active = scopes
        .filter { it.headerRow < limit && it.endRow >= limit }
        .groupBy { it.headerRow }
        .mapValues { (_, sameRow) -> sameRow.maxOf { it.priority } }
    if (active.size <= limit) return null

    val hidden = active.entries
        .sortedWith(compareBy({ it.value }, { it.key })) // lowest priority first, then outermost first
        .take(active.size - limit)
        .mapTo(HashSet()) { it.key }
    val kept = active.keys - hidden

    val gapAbove = HashSet<Int>()
    var pendingGap = false
    for (row in active.keys.sorted()) {
        if (row in hidden) {
            pendingGap = true
        } else {
            if (pendingGap) gapAbove += row
            pendingGap = false
        }
    }
    return StickySelection(kept, hidden, gapAbove, if (pendingGap) kept.max() else null)
}
