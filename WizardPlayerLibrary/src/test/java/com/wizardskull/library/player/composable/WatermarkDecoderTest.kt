package com.wizardskull.library.player.composable

import org.junit.Assert.assertEquals
import org.junit.Test

/** The watermark is decoded no bigger than it is drawn (2026-10-24): it was 25 MB on a TV. */
class WatermarkDecoderTest {

    @Test
    fun theLogoIsSampledDownToTheWatermarksSize() {
        // 512 px logo drawn at 32 dp on a TV (64 px): 512 / 8 = 64
        assertEquals(8, WatermarkDecoder.sampleSize(512, 512, 64))
        // Never below the size drawn: 512 / 4 = 128 ≥ 100, 512 / 8 = 64 < 100
        assertEquals(4, WatermarkDecoder.sampleSize(512, 512, 100))
        // The old 1280 px logo at 64 px: 1280 / 16 = 80
        assertEquals(16, WatermarkDecoder.sampleSize(1280, 1280, 64))
    }

    @Test
    fun theLongestSideDecides() {
        assertEquals(4, WatermarkDecoder.sampleSize(1024, 256, 200))
        assertEquals(4, WatermarkDecoder.sampleSize(256, 1024, 200))
    }

    @Test
    fun aPictureSmallerThanTheWatermarkOrNoSizeIsDecodedWhole() {
        assertEquals(1, WatermarkDecoder.sampleSize(48, 48, 64))
        assertEquals(1, WatermarkDecoder.sampleSize(0, 0, 64))
        assertEquals(1, WatermarkDecoder.sampleSize(512, 512, 0))
    }
}
