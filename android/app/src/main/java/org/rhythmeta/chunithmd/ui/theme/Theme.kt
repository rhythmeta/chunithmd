package org.rhythmeta.chunithmd.ui.theme

import android.annotation.SuppressLint
import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowInsetsControllerCompat
import top.yukonga.miuix.kmp.theme.defaultTextStyles
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.Colors
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

val LocalEnableBlur = staticCompositionLocalOf { true }
val LocalEnableTopBarProgressiveBlur = staticCompositionLocalOf { true }
val LocalEnableFloatingBottomBar = staticCompositionLocalOf { true }
val LocalEnableFloatingBottomBarBlur = staticCompositionLocalOf { true }
val LocalEnablePredictiveBack = staticCompositionLocalOf { true }
val LocalPageScale = staticCompositionLocalOf { 1f }

/** Light and dark MIUIX color roles generated for one seed color. */
private class MiuixColorPair(val light: Colors, val dark: Colors)

@SuppressLint("NewApi")
@Composable
fun ChunithmdTheme(
    settings: AppThemeSettings = DefaultAppThemeSettings,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val systemDark = isSystemInDarkTheme()
    val darkTheme = settings.colorMode.isDark || (settings.colorMode.isSystem && systemDark)
    val effectiveColorSpec = settings.colorSpec.effectiveFor(settings.paletteStyle)
    val seedColor: Color? = when {
        settings.keyColor != 0 -> Color(settings.keyColor)
        settings.colorMode.isMonet && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context).primary else dynamicLightColorScheme(context).primary
        }
        settings.colorMode.isMonet -> Color(0xFF3F8C8E)
        else -> null
    }
    // MIUIX generates palettes only in its Monet modes, and those modes ignore explicitly supplied
    // colors, so the app uses the plain modes for the palettes it generates itself.
    val schemeMode = settings.colorMode.toMiuixColorSchemeMode()
    // MIUIX 0.9.4 generates its Monet palettes against the 5.x material-color-utilities class
    // layout, which no longer matches the 6.x palette engine that provides the CMF style and the
    // 2026 spec. The app therefore generates every dynamic palette itself and hands the resulting
    // roles to the controller as explicit colors.
    //
    // MIUIX's own generator therefore stays unreachable at runtime: no ThemeController below is
    // given a key color or one of MIUIX's Monet ColorSchemeModes. Keep it that way until MIUIX is
    // bumped to a release built against material-color-utilities 6.x, otherwise colorsFromSeed
    // throws NoSuchMethodError; the R8 -dontwarn rule for the relocated DynamicScheme class only
    // makes the missing references legal at minification time (see proguard-rules.pro).
    val dynamicColors = if (settings.colorMode.isMonet && seedColor != null) {
        remember(seedColor, settings.paletteStyle, effectiveColorSpec) {
            MiuixColorPair(
                light = paletteColorScheme(
                    seedColor = seedColor,
                    isDark = false,
                    style = settings.paletteStyle,
                    spec = effectiveColorSpec,
                ).toMiuixColors(isDark = false),
                dark = paletteColorScheme(
                    seedColor = seedColor,
                    isDark = true,
                    style = settings.paletteStyle,
                    spec = effectiveColorSpec,
                ).toMiuixColors(isDark = true),
            )
        }
    } else {
        null
    }
    val monetController = if (dynamicColors != null) {
        remember(schemeMode, darkTheme, dynamicColors) {
            ThemeController(
                colorSchemeMode = schemeMode,
                lightColors = dynamicColors.light,
                darkColors = dynamicColors.dark,
                isDark = darkTheme,
            )
        }
    } else {
        null
    }
    // Without Monet the app keeps the brand look: the seed-less Miuix palette with the static
    // background and surface overrides.
    val baseColors = if (monetController != null) {
        monetController.currentColors()
    } else {
        remember(schemeMode, darkTheme) {
            ThemeController(
                colorSchemeMode = schemeMode,
                isDark = darkTheme,
            )
        }.currentColors()
    }
    val staticLightColors = remember(baseColors) {
        baseColors.copy(background = Color(0xFFF5F5F5), surface = Color(0xFFF5F5F5))
    }
    val staticDarkColors = remember(baseColors) {
        baseColors.copy(background = Color.Black, surface = Color.Black)
    }
    val staticController = remember(staticLightColors, staticDarkColors, schemeMode, darkTheme) {
        ThemeController(
            colorSchemeMode = schemeMode,
            lightColors = staticLightColors,
            darkColors = staticDarkColors,
            isDark = darkTheme,
        )
    }
    val resolvedController = monetController ?: staticController

    LaunchedEffect(darkTheme) {
        val window = (context as? Activity)?.window ?: return@LaunchedEffect
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = !darkTheme
            isAppearanceLightNavigationBars = !darkTheme
        }
    }

    val materialColors = if (darkTheme) {
        darkColorScheme(
            primary = Color(0xFF70D5C4), onPrimary = Color(0xFF003A34),
            background = Color.Black,
            surface = Color.Black,
        )
    } else {
        lightColorScheme(
            primary = Color(0xFF16786E), onPrimary = Color.White,
            background = Color(0xFFF5F5F5), surface = Color(0xFFF5F5F5),
        )
    }
    val locale = LocalConfiguration.current.locales[0]
    val fontRepository = remember(context) { AppFontRepository(context) }
    val fonts = AppFonts(settings.westernFont, settings.cjkFont)
    val family by produceState<FontFamily?>(null, fonts, locale, fontRepository.cacheRevision) {
        value = fontRepository.resolve(fonts, locale)
    }
    val textStyles = remember(family) {
        family?.let { defaultTextStyles().withFontFamily(it) } ?: defaultTextStyles()
    }
    MaterialTheme(colorScheme = materialColors, typography = Typography) {
        MiuixTheme(controller = resolvedController, textStyles = textStyles) {
            CompositionLocalProvider(
                LocalEnableBlur provides (settings.enableBlur && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU),
                LocalEnableTopBarProgressiveBlur provides (
                    settings.enableTopBarProgressiveBlur &&
                        settings.enableBlur &&
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                    ),
                LocalEnableFloatingBottomBar provides settings.enableFloatingBottomBar,
                LocalEnableFloatingBottomBarBlur provides (
                    settings.enableFloatingBottomBarBlur && settings.enableFloatingBottomBar &&
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                ),
                LocalEnablePredictiveBack provides settings.enablePredictiveBack,
                LocalPageScale provides settings.pageScale,
                LocalAppFontRepository provides fontRepository,
                content = content,
            )
        }
    }
}

/**
 * MIUIX color scheme mode used for one appearance mode.
 *
 * The Monet variants of [ColorMode] describe palettes the app derives itself, so every mode maps to
 * one of MIUIX's plain modes. Never map a mode to [ColorSchemeMode.MonetSystem],
 * [ColorSchemeMode.MonetLight] or [ColorSchemeMode.MonetDark]: those make MIUIX call its own palette
 * generator, which is compiled against the 5.x material-color-utilities layout this app no longer
 * ships (see [ChunithmdTheme] and the matching R8 `-dontwarn` rule in `proguard-rules.pro`).
 */
internal fun ColorMode.toMiuixColorSchemeMode(): ColorSchemeMode = when (this) {
    ColorMode.SYSTEM, ColorMode.MONET_SYSTEM -> ColorSchemeMode.System
    ColorMode.LIGHT, ColorMode.MONET_LIGHT -> ColorSchemeMode.Light
    ColorMode.DARK, ColorMode.MONET_DARK, ColorMode.DARK_AMOLED -> ColorSchemeMode.Dark
}
