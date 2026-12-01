package org.rhythmeta.chunithmd.shared

import kotlin.math.abs
import kotlin.math.roundToInt

/** Swift-friendly pair returned by the range sliders (no Kotlin range bridging required). */
data class ConstantTableRangeValue(
    val minimum: Double,
    val maximum: Double,
)

/**
 * Slider range used by the constant-table pages.
 *
 * The two sliders can select any ten-step window inside 1.0–16.0. Keeping the span at most
 * [MaximumGroupCount] groups prevents a drag from producing a poster taller than the export budget;
 * the 15.0–16.0 default is exactly eleven buckets (15.0 … 16.0).
 */
object ChunithmConstantTableRange {
    const val MaximumGroupCount = 11
    private const val MaximumSpanTenths = MaximumGroupCount - 1

    /** Keeps the dragged endpoint and moves the other endpoint when the selection grows too wide. */
    fun adjust(
        current: ConstantTableRangeValue,
        minLevel: Double,
        maxLevel: Double,
        previous: ConstantTableRangeValue = current,
    ): ConstantTableRangeValue {
        if (!minLevel.isFinite() || !maxLevel.isFinite()) return current
        val first = minLevel.toTenths()
        val second = maxLevel.toTenths()
        var lower = minOf(first, second)
        var upper = maxOf(first, second)
        if (upper - lower > MaximumSpanTenths) {
            val lowerChange = lower - previous.minimum.toTenths()
            val upperChange = upper - previous.maximum.toTenths()
            // Some sliders repeat the same raw callback while retaining their own drag state.
            if (lowerChange == 0 && upperChange == 0) return current
            if (abs(lowerChange) >= abs(upperChange)) {
                upper = lower + MaximumSpanTenths
            } else {
                lower = upper - MaximumSpanTenths
            }
        }
        return ConstantTableRangeValue(lower / 10.0, upper / 10.0)
    }

    /** Saved/restored ranges use the lower bound as the anchor, independent of drag history. */
    fun normalized(minLevel: Double, maxLevel: Double): ConstantTableRangeValue {
        if (!minLevel.isFinite() || !maxLevel.isFinite()) return ConstantTableRangeValue(15.0, 16.0)
        val first = minLevel.toTenths()
        val second = maxLevel.toTenths()
        val lower = minOf(first, second)
        val upper = maxOf(first, second).coerceAtMost(lower + MaximumSpanTenths)
        return ConstantTableRangeValue(lower / 10.0, upper / 10.0)
    }

    private fun Double.toTenths(): Int = (coerceIn(1.0, 16.0) * 10.0).roundToInt()
}

/**
 * Poster range label: whole endpoints stay compact (`15~16`), fractional ranges keep one
 * decimal on both sides (`15.5~16.0`) so a slider drag is unambiguous.
 */
fun constantTableRangeLabel(minConstant: Double, maxConstant: Double): String {
    val first = (minOf(minConstant, maxConstant).coerceIn(1.0, 16.0) * 10.0).roundToInt()
    val second = (maxOf(minConstant, maxConstant).coerceIn(1.0, 16.0) * 10.0).roundToInt()
    val lower = minOf(first, second)
    val upper = maxOf(first, second)
    return if (lower % 10 == 0 && upper % 10 == 0) {
        "${lower / 10}~${upper / 10}"
    } else {
        "${decimalLabel(lower)}~${decimalLabel(upper)}"
    }
}

/** Every tenth group inside the inclusive constant range, strongest first. */
fun constantTableRangeSections(
    entries: List<ConstantTableEntry>,
    minConstant: Double,
    maxConstant: Double,
): List<ConstantTableSection> {
    val lower = minOf(minConstant, maxConstant).coerceIn(1.0, 16.0)
    val upper = maxOf(minConstant, maxConstant).coerceIn(1.0, 16.0)
    return entries
        .filter { it.constant + 1e-9 >= lower && it.constant - 1e-9 <= upper }
        .groupBy { constantTableLabel(it.constant) }
        .map { (label, group) -> ConstantTableSection(label, group.sortedWith(CONSTANT_TABLE_ENTRY_COMPARATOR)) }
        .sortedByDescending { it.constantLabel.toDoubleOrNull() ?: 0.0 }
}

private fun decimalLabel(tenths: Int): String =
    if (tenths % 10 == 0) "${tenths / 10}.0" else "${tenths / 10}.${abs(tenths % 10)}"
