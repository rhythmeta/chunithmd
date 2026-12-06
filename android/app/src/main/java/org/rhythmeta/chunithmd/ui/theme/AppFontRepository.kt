package org.rhythmeta.chunithmd.ui.theme

import android.content.Context
import android.graphics.Typeface
import android.graphics.fonts.Font as PlatformFont
import android.graphics.fonts.FontFamily as PlatformFamily
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.font.AndroidFont
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontLoadingStrategy
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal val LocalAppFontRepository = staticCompositionLocalOf<AppFontRepository> { error("Font repository is unavailable") }

internal data class AppFonts(val western: WesternFont, val cjk: CjkFont)

internal class AppFontRepository(private val context: Context) {
    var cacheRevision by mutableIntStateOf(0)
        private set

    private val directory = File(context.filesDir, "app-fonts")

    fun isCached(fonts: AppFonts, locale: Locale): Boolean =
        downloads(fonts, locale).all { it.cachedFile() != null }

    suspend fun resolve(fonts: AppFonts, locale: Locale): FontFamily? = withContext(Dispatchers.IO) {
        val nunito = if (fonts.western == WesternFont.Nunito) Nunito.cachedFile() else null
        val cjk = cjkSource(fonts.cjk, locale)?.cachedFile()
        val faces = (100..900 step 100).mapNotNull { weight ->
            // Same as maimaid: the regular (400) face renders on the 500 axis so body text is not thinner than the system font.
            val axisWeight = if (weight == 400) 500 else weight
            val western = when (fonts.western) {
                WesternFont.Default -> null
                WesternFont.Sora -> buildFamily(weight, axisWeight) { PlatformFont.Builder(context.assets, "fonts/Sora.ttf") }
                WesternFont.Nunito -> nunito?.let { buildFamily(weight, axisWeight) { PlatformFont.Builder(it) } }
            }
            val fallback = cjk?.let { buildFamily(weight, axisWeight) { PlatformFont.Builder(it) } }
            val base = western ?: fallback ?: return@mapNotNull null
            val builder = Typeface.CustomFallbackBuilder(base)
            if (western != null && fallback != null) builder.addCustomFallback(fallback)
            TypefaceFont(FontWeight(weight), builder.build())
        }
        faces.takeIf { it.isNotEmpty() }?.let(::FontFamily)
    }

    suspend fun download(fonts: AppFonts, locale: Locale, onProgress: (Float?) -> Unit) {
        withContext(Dispatchers.IO) {
            val pending = downloads(fonts, locale).filter { it.cachedFile() == null }
            if (pending.isEmpty()) return@withContext
            if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Could not create font directory")
            pending.forEachIndexed { index, source ->
                ensureActive()
                val temporary = File.createTempFile(source.name, ".part", directory)
                val connection = URI(source.url).toURL().openConnection() as HttpURLConnection
                try {
                    connection.connectTimeout = 15_000
                    connection.readTimeout = 30_000
                    val length = connection.contentLengthLong
                    onProgress(null)
                    connection.inputStream.use { input ->
                        temporary.outputStream().use { output ->
                            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                            var bytes = 0L
                            while (true) {
                                ensureActive()
                                val count = input.read(buffer)
                                if (count < 0) break
                                bytes += count
                                if (bytes > MaxFontBytes) throw IOException("Font download is too large")
                                output.write(buffer, 0, count)
                                if (length > 0) onProgress((index + (bytes.toFloat() / length).coerceIn(0f, 1f)) / pending.size)
                            }
                            if (length > 0 && bytes != length) throw IOException("Incomplete font download")
                        }
                    }
                    if (buildFamily(400) { PlatformFont.Builder(temporary) } == null ||
                        !temporary.renameTo(File(directory, source.name))) {
                        throw IOException("Could not store font")
                    }
                } finally {
                    connection.disconnect()
                    temporary.delete()
                }
            }
        }

        cacheRevision++
    }

    private fun buildFamily(weight: Int, axisWeight: Int = weight, builder: () -> PlatformFont.Builder): PlatformFamily? = runCatching {
        val font = builder().setWeight(weight).setFontVariationSettings("'wght' $axisWeight").build()
        PlatformFamily.Builder(font).build()
    }.getOrNull()

    private fun downloads(fonts: AppFonts, locale: Locale): List<FontSource> =
        listOfNotNull(Nunito.takeIf { fonts.western == WesternFont.Nunito }, cjkSource(fonts.cjk, locale))

    private fun cjkSource(font: CjkFont, locale: Locale): FontSource? {
        if (font == CjkFont.Default) return null
        return when {
            locale.language == "ja" -> NotoJP
            locale.script == "Hant" || locale.country in setOf("TW", "HK", "MO") -> NotoTC
            else -> NotoSC
        }
    }

    private fun FontSource.cachedFile(): File? =
        File(directory, name).takeIf { it.isFile && it.length() in 1..MaxFontBytes }

    private data class FontSource(val name: String, val path: String) {
        val url: String get() = "https://raw.githubusercontent.com/google/fonts/main/ofl/$path%5Bwght%5D.ttf"
    }

    private companion object {
        const val MaxFontBytes = 32L * 1024 * 1024
        val Nunito = FontSource("nunito.ttf", "nunito/Nunito")
        val NotoSC = FontSource("noto-sc.ttf", "notosanssc/NotoSansSC")
        val NotoTC = FontSource("noto-tc.ttf", "notosanstc/NotoSansTC")
        val NotoJP = FontSource("noto-jp.ttf", "notosansjp/NotoSansJP")
    }
}

private class TypefaceFont(
    override val weight: FontWeight,
    val typeface: Typeface,
) : AndroidFont(FontLoadingStrategy.Blocking, TypefaceFontLoader, FontVariation.Settings()) {
    override val style: FontStyle = FontStyle.Normal
}

private object TypefaceFontLoader : AndroidFont.TypefaceLoader {
    override fun loadBlocking(context: Context, font: AndroidFont): Typeface = (font as TypefaceFont).typeface
    override suspend fun awaitLoad(context: Context, font: AndroidFont): Typeface = loadBlocking(context, font)
}
