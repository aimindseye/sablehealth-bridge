package io.github.aimindseye.sablehealthbridge

import android.graphics.Bitmap
import android.graphics.Color

/** Reject empty or wrong-theme display captures. This is not a pixel golden comparator. */
internal object R12RenderedFrame {
    private const val SIDE = 720
    private const val TITAN_WIDTH = 1436
    private const val TITAN_HEIGHT = 1440
    private const val S25_WIDTH = 1080
    private const val S25_HEIGHT = 2340
    private const val STEP = 3
    private const val DARK_LIMIT = 110
    private const val LIGHT_LIMIT = 175

    fun valid(
        image: Bitmap,
        light: Boolean,
    ): Boolean {
        if (!supported(image)) return false
        val upper = sample(image, 60, 300)
        val lower = sample(image, 300, 590)
        val status = sample(image, 5, 35)
        return upper.matches(light) && lower.matches(light) && status.statusMatches(light)
    }

    fun describe(image: Bitmap): String {
        if (!supported(image)) return "geometry=${image.width}x${image.height}"
        return "upper=${sample(image, 60, 300)} lower=${sample(image, 300, 590)} status=${sample(image, 5, 35)}"
    }

    fun sameBody(
        first: Bitmap,
        second: Bitmap,
    ): Boolean {
        if (!supported(first) || first.width != second.width || first.height != second.height) return false
        for (y in 60 until 590 step STEP) {
            for (x in 12 until SIDE - 12 step STEP) {
                if (pixel(first, x, y) != pixel(second, x, y)) return false
            }
        }
        return true
    }

    private fun supported(image: Bitmap): Boolean =
        (image.width == S25_WIDTH && image.height == S25_HEIGHT) ||
            (image.width == TITAN_WIDTH && image.height == TITAN_HEIGHT)

    private fun pixel(
        image: Bitmap,
        x: Int,
        y: Int,
    ): Int = image.getPixel(x * image.width / SIDE, y * image.height / SIDE)

    private fun sample(
        image: Bitmap,
        top: Int,
        bottom: Int,
    ): Ink {
        var dark = 0
        var light = 0
        for (y in top until bottom step STEP) {
            for (x in 12 until SIDE - 12 step STEP) {
                val inkHeight = if (image.width == S25_WIDTH) image.width else image.height
                val pixel = image.getPixel(x * image.width / SIDE, y * inkHeight / SIDE)
                val value = (Color.red(pixel) * 3 + Color.green(pixel) * 6 + Color.blue(pixel)) / 10
                if (value < DARK_LIMIT) dark++
                if (value > LIGHT_LIMIT) light++
            }
        }
        return Ink(dark, light)
    }

    private data class Ink(
        val dark: Int,
        val light: Int,
    ) {
        fun statusMatches(lightTheme: Boolean): Boolean =
            if (lightTheme) {
                light >= 500 && dark >= 15
            } else {
                dark >= 500 && light >= 15
            }

        fun matches(lightTheme: Boolean): Boolean =
            if (lightTheme) {
                light >= 2000 && dark >= 25
            } else {
                dark >= 2000 && light >= 25
            }
    }
}
