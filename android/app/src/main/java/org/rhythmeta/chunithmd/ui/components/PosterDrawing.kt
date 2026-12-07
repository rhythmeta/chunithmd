package org.rhythmeta.chunithmd.ui.components

import android.graphics.Rect

internal fun centerCropSource(width: Int, height: Int): Rect = if (width > height) {
    val offset = (width - height) / 2
    Rect(offset, 0, offset + height, height)
} else {
    val offset = (height - width) / 2
    Rect(0, offset, width, offset + width)
}
