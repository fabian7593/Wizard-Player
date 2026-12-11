package com.wizardskull.library.player.composable

import android.content.res.Resources
import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.wizardskull.library.player.config.PlayerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun WatermarkBranding(
    modifier: Modifier = Modifier,
    config: PlayerConfig,
    showControls: Boolean
) {
    val context = LocalContext.current
    val sizeDp = (config.brandingSize ?: 48).dp
    val sizePx = with(LocalDensity.current) { sizeDp.roundToPx() }
    // Decoded once per player, off the main thread and sampled to the size it is drawn at
    // (2026-10-24): it was decoded at full size on the main thread each time it faded in, and
    // a 1280 px logo is 25 MB on a TV — the OOM a basic Fire TV Stick hit with the cards' logo
    val watermark by produceState<ImageBitmap?>(null, config.watermarkResId, sizePx) {
        val resId = config.watermarkResId ?: return@produceState
        value = withContext(Dispatchers.IO) { WatermarkDecoder.decode(context.resources, resId, sizePx) }
    }

    AnimatedVisibility(
        visible = !showControls && config.showWatermark,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier
            .padding(end = 12.dp, bottom = 12.dp)
    ) {
        watermark?.let { imageBitmap ->
            Image(
                bitmap = imageBitmap,
                contentDescription = "App branding",
                modifier = Modifier
                    .size(sizeDp)
                    .graphicsLayer(alpha = 0.8f),
                contentScale = ContentScale.Fit,
                filterQuality = FilterQuality.High
            )
        }
    }
}

/** The watermark's picture, decoded no bigger than it is drawn. */
internal object WatermarkDecoder {

    /**
     * The largest power of two that keeps the longest side at least [targetPx]: what
     * BitmapFactory's inSampleSize takes (1 = full size).
     */
    fun sampleSize(width: Int, height: Int, targetPx: Int): Int {
        if (width <= 0 || height <= 0 || targetPx <= 0) return 1
        val longest = maxOf(width, height)
        var sample = 1
        while (longest / (sample * 2) >= targetPx) sample *= 2
        return sample
    }

    /**
     * The file's own pixels (openRawResource: no density scaling), sampled to [targetPx]; null when
     * it is not a picture (a vector drawable) or cannot be read.
     */
    fun decode(resources: Resources, resId: Int, targetPx: Int): ImageBitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resources.openRawResource(resId).use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, targetPx)
        }
        resources.openRawResource(resId).use { BitmapFactory.decodeStream(it, null, options) }?.asImageBitmap()
    }.getOrNull()
}
