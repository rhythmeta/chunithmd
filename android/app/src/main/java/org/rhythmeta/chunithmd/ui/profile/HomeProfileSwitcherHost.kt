package org.rhythmeta.chunithmd.ui.profile

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.toSize
import org.rhythmeta.chunithmd.profile.ProfileRepository
import org.rhythmeta.chunithmd.shared.UserProfile

@Composable
internal fun HomeProfileSwitcherHost(
    profile: UserProfile?,
    rating: Double,
    repository: ProfileRepository,
    onEdit: () -> Unit,
    content: @Composable (card: @Composable () -> Unit, switcherVisible: Boolean) -> Unit,
) {
    val profiles by repository.profiles.collectAsState(initial = emptyList())
    val visible = remember { mutableStateOf(false) }
    val drag = remember { HomeProfileSwitcherDrag() }
    var cardCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var anchor by remember { mutableStateOf<HomeProfileSwitcherAnchor?>(null) }

    val openSwitcher: (() -> Unit)? = if (profile != null && profiles.any { it.id != profile.id }) {
        {
            val coordinates = cardCoordinates
            if (!visible.value && coordinates != null && coordinates.isAttached) {
                val bounds = Rect(coordinates.positionInRoot(), coordinates.size.toSize())
                if (!bounds.isEmpty) {
                    anchor = HomeProfileSwitcherAnchor(bounds, profile, rating)
                    visible.value = true
                }
            }
        }
    } else {
        null
    }

    content({
        HomeProfileCard(
            profile = profile,
            displayRating = rating,
            onClick = onEdit,
            modifier = Modifier
                .onGloballyPositioned { cardCoordinates = it }
                .pointerInput(drag) { trackHomeProfileSwitcherDrag(drag) { cardCoordinates } },
            onOpenSwitcher = openSwitcher,
            onLongPressSwitcher = openSwitcher?.let { open ->
                {
                    if (!visible.value) {
                        open()
                        if (visible.value) drag.start()
                    }
                }
            },
        )
    }, visible.value)

    anchor?.let {
        HomeProfileSwitcher(
            visible = visible,
            anchor = it,
            activeProfileId = profile?.id,
            activeRating = rating,
            profiles = profiles,
            drag = drag,
            onActivateProfile = repository::activate,
        )
    }
}
