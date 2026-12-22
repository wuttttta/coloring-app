package io.github.wuttttta.coloring

import kotlin.math.max
import kotlin.math.min

/**
 * Turns a picture (a photo of a drawing on paper, a scan, a digital sketch) into line art to color.
 * Plain Kotlin, unit-tested on the JVM.
 */
object LineArt {

    /**
     * [grey] is the picture, 0 = black .. 255 = white. Returns how dark each pixel of the line art is
     * (0 = paper, 255 = line), the input [RegionMap.build] takes.
     *
     * A pixel is a line when it is clearly darker than its surroundings, so shadows and uneven light
     * on a photographed sheet of paper don't turn into lines. Lines are then thickened by one pixel,
     * which closes hairline gaps that would let a fill leak out.
     */
    fun fromGrey(grey: IntArray, w: Int, h: Int): IntArray {
        // Summed-area table: the sum of any rectangle in four lookups.
        val sw = w + 1
        val sum = IntArray(sw * (h + 1))
        for (y in 0 until h) {
            var row = 0
            for (x in 0 until w) {
                row += grey[y * w + x]
                sum[(y + 1) * sw + x + 1] = sum[y * sw + x + 1] + row
            }
        }
        val r = max(8, min(w, h) / 40)
        val dark = IntArray(w * h)
        for (y in 0 until h) {
            val y0 = max(0, y - r)
            val y1 = min(h, y + r + 1)
            for (x in 0 until w) {
                val x0 = max(0, x - r)
                val x1 = min(w, x + r + 1)
                val total = sum[y1 * sw + x1] - sum[y0 * sw + x1] - sum[y1 * sw + x0] + sum[y0 * sw + x0]
                val mean = total / ((x1 - x0) * (y1 - y0))
                val d = ((mean * 0.86f - grey[y * w + x]) * 6f).toInt()
                dark[y * w + x] = if (d < 0) 0 else if (d > 255) 255 else d
            }
        }
        val out = IntArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                var m = dark[y * w + x]
                if (x > 0) m = max(m, dark[y * w + x - 1])
                if (x < w - 1) m = max(m, dark[y * w + x + 1])
                if (y > 0) m = max(m, dark[(y - 1) * w + x])
                if (y < h - 1) m = max(m, dark[(y + 1) * w + x])
                out[y * w + x] = m
            }
        }
        return out
    }
}
