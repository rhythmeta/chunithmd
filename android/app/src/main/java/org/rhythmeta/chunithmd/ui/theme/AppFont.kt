package org.rhythmeta.chunithmd.ui.theme

import androidx.compose.ui.text.font.FontFamily
import top.yukonga.miuix.kmp.theme.TextStyles

enum class WesternFont(val value: String) {
    Default("default"),
    Sora("sora"),
    Nunito("nunito"),
    ;

    companion object {
        fun fromValue(value: String?): WesternFont = entries.firstOrNull { it.value == value } ?: Default
    }
}

enum class CjkFont(val value: String) {
    Default("default"),
    Noto("noto"),
    ;

    companion object {
        fun fromValue(value: String?): CjkFont = entries.firstOrNull { it.value == value } ?: Default
    }
}

fun TextStyles.withFontFamily(family: FontFamily): TextStyles = copy(
    main = main.copy(fontFamily = family),
    paragraph = paragraph.copy(fontFamily = family),
    body1 = body1.copy(fontFamily = family),
    body2 = body2.copy(fontFamily = family),
    button = button.copy(fontFamily = family),
    footnote1 = footnote1.copy(fontFamily = family),
    footnote2 = footnote2.copy(fontFamily = family),
    headline1 = headline1.copy(fontFamily = family),
    headline2 = headline2.copy(fontFamily = family),
    subtitle = subtitle.copy(fontFamily = family),
    title1 = title1.copy(fontFamily = family),
    title2 = title2.copy(fontFamily = family),
    title3 = title3.copy(fontFamily = family),
    title4 = title4.copy(fontFamily = family),
)
