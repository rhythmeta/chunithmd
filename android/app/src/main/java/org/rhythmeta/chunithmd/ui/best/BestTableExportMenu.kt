package org.rhythmeta.chunithmd.ui.best

import org.rhythmeta.chunithmd.shared.localization.tr

import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.DropdownImpl
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.ListPopupColumn
import top.yukonga.miuix.kmp.basic.PopupPositionProvider
import top.yukonga.miuix.kmp.window.WindowListPopup

enum class BestTableExportAction {
    SaveToGallery,
    Share,
}

@Composable
internal fun BestTableExportMenu(
    exporting: Boolean,
    onActionSelected: (BestTableExportAction) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(
            onClick = { expanded = true },
            enabled = !exporting,
            modifier = Modifier.semantics(mergeDescendants = true) {
                contentDescription = tr("分享")
                if (exporting) {
                    disabled()
                    stateDescription = tr("正在生成图片")
                }
            },
        ) {
            if (exporting) {
                CircularProgressIndicator(size = 20.dp, strokeWidth = 2.dp)
            } else {
                Icon(imageVector = Icons.Rounded.IosShare, contentDescription = null)
            }
        }
        WindowListPopup(
            show = expanded && !exporting,
            alignment = PopupPositionProvider.Align.End,
            enableWindowDim = true,
            onDismissRequest = { expanded = false },
        ) {
            ListPopupColumn {
                DropdownImpl(
                    text = tr("保存到相册"),
                    optionSize = 2,
                    isSelected = false,
                    index = 0,
                    onSelectedIndexChange = {
                        expanded = false
                        onActionSelected(BestTableExportAction.SaveToGallery)
                    },
                )
                DropdownImpl(
                    text = tr("分享"),
                    optionSize = 2,
                    isSelected = false,
                    index = 1,
                    onSelectedIndexChange = {
                        expanded = false
                        onActionSelected(BestTableExportAction.Share)
                    },
                )
            }
        }
    }
}
