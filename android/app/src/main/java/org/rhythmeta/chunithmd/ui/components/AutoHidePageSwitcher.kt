package org.rhythmeta.chunithmd.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.TabRowWithContour

@Composable
internal fun AutoHidePageSwitcher(
    tabs: List<String>, selectedPage: Int, visible: Boolean, onSelectedPageChange: (Int) -> Unit,
) {
    AnimatedVisibility(
        visible = visible,
        enter = expandVertically(expandFrom = Alignment.Top) + fadeIn(),
        exit = shrinkVertically(shrinkTowards = Alignment.Top) + fadeOut(),
    ) {
        TabRowWithContour(
            tabs = tabs, selectedTabIndex = selectedPage, onTabSelected = onSelectedPageChange,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            minWidth = 112.dp, maxWidth = 180.dp,
        )
    }
}

@Composable
internal fun rememberPageSwitcherScroll(visible: Boolean, onVisibleChange: (Boolean) -> Unit): NestedScrollConnection {
    val update by rememberUpdatedState(onVisibleChange)
    val threshold = with(LocalDensity.current) { (if (visible) 36.dp else 56.dp).toPx() }
    return remember(visible, threshold) {
        VisibilityScroll(threshold, threshold, { visible }) { update(it) }
    }
}

internal class VisibilityScroll(
    private val showPx: Float,
    private val hidePx: Float,
    private val visible: (() -> Boolean)? = null,
    private val onChange: (Boolean) -> Unit,
) : NestedScrollConnection {
    private var distance = 0f

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        val dy = available.y
        if (source != NestedScrollSource.UserInput || dy == 0f) return Offset.Zero
        val show = dy > 0f
        // Only consecutive motion in one direction counts toward the threshold.
        if (visible?.invoke() == show) {
            distance = 0f
            return Offset.Zero
        }
        distance = if (show == (distance > 0f)) distance + dy else dy
        if (distance >= showPx || distance <= -hidePx) {
            distance = 0f
            onChange(show)
        }
        return Offset.Zero
    }
}
