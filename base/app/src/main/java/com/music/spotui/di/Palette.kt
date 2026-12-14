package com.music.spotui.di

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.palette.graphics.Palette
import com.bumptech.glide.Glide
import com.bumptech.glide.request.target.CustomTarget
import com.bumptech.glide.request.transition.Transition
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/**
 * Side of the cover decode for colours and the mesh gradient. Glide keys its decodes on the size,
 * so one size means the cover is decoded once for both.
 */
const val COVER_DECODE_PX = 128

class Palette {
    companion object {
        /** The tint when a cover gives none (none loaded). */
        val NEUTRAL = Color(0xFF2A2A2A)
        private val mainHandler = Handler(Looper.getMainLooper())
        private val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        // Cover colours already computed (process-wide): a screen opening on a known
        // cover gets its colour in the first frame instead of popping in afterwards.
        private val colors = java.util.Collections.synchronizedMap(object : java.util.LinkedHashMap<String, Color>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Color>?) = size > 200
        })

        fun cachedSecond(imageUrl: String): Color? = colors["2|$imageUrl"]
        fun cachedFirst(imageUrl: String): Color? = colors["1|$imageUrl"]

        /**
         * The first colour carries white text and icons (the mini player, the player's gradient). A
         * cover with no dark swatch gave its dominant colour, a pale yellow or pink the white text
         * vanished on: darkened, same hue, until white reads on it.
         */
        internal fun readableUnderWhite(c: Color): Color {
            var out = c
            var t = 0f
            while (out.luminance() > MAX_TINT_LUMINANCE && t < 0.8f) {
                t += 0.05f
                out = androidx.compose.ui.graphics.lerp(c, Color.Black, t)
            }
            return out
        }

        /** White on a colour of this luminance has a contrast ratio of about 5.5:1. */
        private const val MAX_TINT_LUMINANCE = 0.14f

        /**
         * Cancelable cover color extraction for Compose `LaunchedEffect`s: decodes once with
         * Glide, scales and quantizes off the main thread, and clears stale Glide targets when
         * cancelled (so rapid song skips never overwrite the current track's tint).
         */
        suspend fun warm(context: Context, imageUrl: String): Pair<Color, Color?> {
            if (imageUrl.isBlank()) return NEUTRAL to null
            val firstCached = colors["1|$imageUrl"]
            val secondCached = colors["2|$imageUrl"]
            if (firstCached != null && secondCached != null) return firstCached to secondCached
            return extract(context, imageUrl, wantFirst = true, wantSecond = true).let {
                (it.first ?: NEUTRAL) to it.second
            }
        }

        suspend fun firstColor(context: Context, imageUrl: String): Color {
            if (imageUrl.isBlank()) return NEUTRAL
            colors["1|$imageUrl"]?.let { return it }
            return extract(context, imageUrl, wantFirst = true, wantSecond = false).first ?: NEUTRAL
        }

        suspend fun secondColor(context: Context, imageUrl: String): Color? {
            if (imageUrl.isBlank()) return null
            colors["2|$imageUrl"]?.let { return it }
            return extract(context, imageUrl, wantFirst = false, wantSecond = true).second
        }

        private suspend fun extract(
            context: Context,
            imageUrl: String,
            wantFirst: Boolean,
            wantSecond: Boolean,
        ): Pair<Color?, Color?> {
            var first = if (wantFirst) colors["1|$imageUrl"] else null
            var second = if (wantSecond) colors["2|$imageUrl"] else null
            if ((!wantFirst || first != null) && (!wantSecond || second != null)) return first to second

            val loaded = loadBitmap(context, imageUrl) ?: return (if (wantFirst) first ?: NEUTRAL else null) to second
            val (app, target, bitmap) = loaded
            try {
                val computed = withContext(Dispatchers.Default) {
                    val needFirst = wantFirst && first == null
                    val needSecond = wantSecond && second == null
                    if (needFirst && needSecond) {
                        computeBoth(bitmap)
                    } else {
                        (if (needFirst) computeBoth(bitmap).first else first) to
                            (if (needSecond) computeBoth(bitmap).second else second)
                    }
                }
                first = computed.first
                second = computed.second
                first?.let { colors["1|$imageUrl"] = it }
                second?.let { colors["2|$imageUrl"] = it }
                return first to second
            } finally {
                withContext(NonCancellable + Dispatchers.Main.immediate) {
                    runCatching { Glide.with(app).clear(target) }
                }
            }
        }

        /** Single 64x64 pass produces both reader-safe dark swatch (first) and backdrop swatch (second). */
        private fun computeBoth(bitmap: Bitmap): Pair<Color?, Color?> {
            val scaled = Bitmap.createScaledBitmap(bitmap, 64, 64, true)
            return try {
                val palette = Palette.from(scaled).generate()
                val firstRgb = (palette.darkVibrantSwatch ?: palette.darkMutedSwatch ?: palette.dominantSwatch ?: palette.vibrantSwatch)?.rgb
                val secondRgb = (palette.mutedSwatch ?: palette.darkMutedSwatch ?: palette.dominantSwatch ?: palette.vibrantSwatch)?.rgb
                firstRgb?.let { readableUnderWhite(Color(it or (0xFF shl 24))) } to
                    secondRgb?.let { Color(it or (0xFF shl 24)) }
            } finally {
                if (scaled !== bitmap) scaled.recycle()
            }
        }

        private suspend fun loadBitmap(context: Context, imageUrl: String): Triple<Context, CustomTarget<Bitmap>, Bitmap>? {
            val app = context.applicationContext
            val glide = Glide.with(app)
            var target: CustomTarget<Bitmap>? = null
            return try {
                suspendCancellableCoroutine { cont ->
                    val t = object : CustomTarget<Bitmap>() {
                        override fun onResourceReady(resource: Bitmap, transition: Transition<in Bitmap>?) {
                            if (cont.isActive) cont.resume(Triple(app, this, resource))
                        }

                        override fun onLoadCleared(placeholder: Drawable?) = Unit

                        override fun onLoadFailed(errorDrawable: Drawable?) {
                            if (cont.isActive) cont.resume(null)
                        }
                    }
                    target = t
                    cont.invokeOnCancellation { mainHandler.post { runCatching { glide.clear(t) } } }
                    val startLoad = Runnable {
                        if (!cont.isActive) return@Runnable
                        glide.asBitmap()
                            .load(imageUrl)
                            .override(COVER_DECODE_PX, COVER_DECODE_PX)
                            .disallowHardwareConfig()
                            .into(t)
                    }
                    if (Looper.myLooper() == Looper.getMainLooper()) startLoad.run() else mainHandler.post(startLoad)
                }
            } catch (e: CancellationException) {
                target?.let { t -> mainHandler.post { runCatching { glide.clear(t) } } }
                throw e
            }
        }
    }

    fun extractFirstColorFromImageUrl(context: Context, imageUrl: String, onColorExtracted: (Color) -> Unit) {
        val key = "1|$imageUrl"
        colors[key]?.let { onColorExtracted(it); return }
        bgScope.launch {
            val color = firstColor(context, imageUrl)
            withContext(Dispatchers.Main.immediate) { onColorExtracted(color) }
        }
    }

    fun extractSecondColorFromCoverUrl(context: Context, imageUrl: String, onColorExtracted: (Color) -> Unit) {
        val key = "2|$imageUrl"
        colors[key]?.let { onColorExtracted(it); return }
        bgScope.launch {
            val color = secondColor(context, imageUrl) ?: return@launch
            withContext(Dispatchers.Main.immediate) { onColorExtracted(color) }
        }
    }
}
