package org.rhythmeta.chunithmd.shared

import org.rhythmeta.chunithmd.shared.localization.tr

fun DanCourse.damageLabel(): String {
    val condition = when (damage) {
        "attackOrWorse" -> tr("{0}及以下", "ATTACK")
        "justiceOrWorse" -> tr("{0}及以下", "JUSTICE")
        "exceptJustice" -> tr("JUSTICE 以外")
        "miss" -> "MISS"
        else -> damage
    }
    return if (loss == null) condition else "$condition −$loss"
}

fun DanCourse.recoveryLabel(): String? {
    val heal = recovery ?: return null
    val amount = "+${heal.amount}"
    return when (heal.trigger) {
        "betweenTracks" -> tr("曲间{0}", amount)
        "combo1000" -> tr("每 1000 连击 {0}", amount)
        "attackOrBetter" -> tr("ATTACK 以上 {0}", amount)
        "justiceCritical" -> "JUSTICE CRITICAL $amount"
        "justice" -> "JUSTICE $amount"
        else -> "${heal.trigger} $amount"
    }
}

fun DanPool.poolTitle() = if (label.startsWith("Lv ")) tr("随机 {0}", label) else tr("随机曲池")

fun DanPool.poolSummary() = tr("{0} 张谱面", charts.size) + when (status) {
    "estimated" -> tr("（估算）")
    "provisional" -> tr("（暂定）")
    else -> ""
}
