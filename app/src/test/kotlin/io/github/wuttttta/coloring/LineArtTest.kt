package io.github.wuttttta.coloring

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LineArtTest {

    /** A pencil-grey square outline on paper that is lit unevenly (bright left, dim right). */
    @Test
    fun findsTheDrawingNotTheShadow() {
        val w = 300
        val h = 200
        val grey = IntArray(w * h) { 235 - (it % w) * 90 / w }
        fun line(x: Int, y: Int) { grey[y * w + x] = grey[y * w + x] * 4 / 10 }
        for (x in 80..220) for (t in 0..2) { line(x, 50 + t); line(x, 150 + t) }
        for (y in 50..152) for (t in 0..2) { line(80 + t, y); line(220 + t, y) }

        val dark = LineArt.fromGrey(grey, w, h)
        assertTrue(dark[51 * w + 150] >= RegionMap.BARRIER)
        assertTrue(dark[100 * w + 221] >= RegionMap.BARRIER)
        assertEquals(0, dark[100 * w + 150])
        assertEquals(0, dark[20 * w + 280])
        assertEquals(0, dark[20 * w + 10])

        // The square is closed: inside and outside are different regions.
        val m = RegionMap.build(dark, w, h)
        assertEquals(2, m.count)
        assertTrue(m.at(150, 100) != m.at(10, 10))
    }
}
