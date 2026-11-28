package com.audioread.app.ui.player

import android.content.Context
import android.util.LruCache
import androidx.compose.ui.graphics.Color
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.drawable.toBitmap
import androidx.palette.graphics.Palette
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class CoverPaletteColors(
    val glowPrimary: Color,
    val glowSecondary: Color,
    val waveAccent: Color
)

object CoverPaletteExtractor {
    private val cache = LruCache<String, CoverPaletteColors>(32)

    suspend fun extract(
        context: Context,
        coverUrl: String?
    ): CoverPaletteColors? {
        if (coverUrl.isNullOrBlank()) return null
        cache.get(coverUrl)?.let { return it }

        val bitmap = withContext(Dispatchers.IO) {
            runCatching {
                val request = ImageRequest.Builder(context)
                    .data(coverUrl)
                    .allowHardware(false)
                    .size(128)
                    .build()
                val result = context.imageLoader.execute(request)
                (result as? SuccessResult)?.drawable?.toBitmap()
            }.getOrNull()
        } ?: return null

        val colors = withContext(Dispatchers.Default) {
            val palette = Palette.from(bitmap).maximumColorCount(12).generate()
            val primaryInt = palette.mutedSwatch?.rgb
                ?: palette.darkVibrantSwatch?.rgb
                ?: palette.dominantSwatch?.rgb
                ?: 0xFF2B2420.toInt()
            val secondaryInt = palette.darkMutedSwatch?.rgb
                ?: palette.vibrantSwatch?.rgb
                ?: primaryInt
            val rawAccentInt = palette.vibrantSwatch?.rgb
                ?: palette.lightVibrantSwatch?.rgb
                ?: palette.darkVibrantSwatch?.rgb
                ?: palette.mutedSwatch?.rgb
                ?: primaryInt
            val hsl = FloatArray(3)
            ColorUtils.colorToHSL(rawAccentInt, hsl)
            val luminousAccentInt = if (hsl[1] >= 0.14f) {
                hsl[1] = hsl[1].coerceIn(0.48f, 0.88f)
                hsl[2] = hsl[2].coerceIn(0.58f, 0.76f)
                ColorUtils.HSLToColor(hsl)
            } else {
                hsl[1] = 0.08f
                hsl[2] = 0.84f
                ColorUtils.HSLToColor(hsl)
            }
            CoverPaletteColors(
                glowPrimary = Color(primaryInt),
                glowSecondary = Color(secondaryInt),
                waveAccent = Color(luminousAccentInt)
            )
        }
        cache.put(coverUrl, colors)
        return colors
    }
}
