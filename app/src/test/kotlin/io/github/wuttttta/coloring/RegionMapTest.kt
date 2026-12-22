package io.github.wuttttta.coloring

import java.io.File
import javax.imageio.ImageIO
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RegionMapTest {

    /** A 9x7 page: a frame split into two rooms by a wall, plus the outside. */
    private val w = 9
    private val h = 7
    private val art = listOf(
        ".........",
        ".#######.",
        ".#..#..#.",
        ".#..#..#.",
        ".#..#..#.",
        ".#######.",
        ".........",
    )

    private fun dark() = IntArray(w * h) { if (art[it / w][it % w] == '#') 255 else 0 }

    @Test
    fun findsRegionsAndKeepsThemApart() {
        val m = RegionMap.build(dark(), w, h, grow = 0)
        assertEquals(3, m.count)
        val outside = m.at(0, 0)
        val left = m.at(2, 3)
        val right = m.at(5, 3)
        assertTrue(outside != 0 && left != 0 && right != 0)
        assertEquals(3, setOf(outside, left, right).size)
        assertEquals(0, m.at(1, 1))
        assertEquals(0, m.at(-1, 0))
        assertEquals(6, m.area[left])
        assertEquals(6, m.area[right])
        assertEquals(left, m.near(4, 3, 1))
        assertEquals(0, m.near(4, 1, 0))
    }

    @Test
    fun growingCoversTheLinesButNotOtherRegions() {
        val plain = RegionMap.build(dark(), w, h, grow = 0)
        val grown = RegionMap.build(dark(), w, h, grow = 1)
        for (i in plain.labels.indices) {
            if (plain.labels[i] != 0) assertEquals(plain.labels[i], grown.labels[i])
        }
        val left = grown.at(2, 3)
        assertTrue(grown.paintArea[left] > grown.area[left])
        assertEquals(grown.area[left], plain.area[plain.at(2, 3)])
    }

    @Test
    fun completeOnlyWhenEveryBigRegionIsPainted() {
        // Two big squares side by side, split by a line.
        val w = 120
        val h = 60
        val d = IntArray(w * h) { if (it % w in 58..61) 255 else 0 }
        val m = RegionMap.build(d, w, h)
        assertEquals(2, m.count)
        val paint = IntArray(w * h)
        assertFalse(m.isComplete(paint))
        for (i in paint.indices) if (m.labels[i] == m.at(0, 0)) paint[i] = 0xFFFF0000.toInt()
        assertFalse(m.isComplete(paint))
        for (i in paint.indices) if (m.labels[i] != 0) paint[i] = 0xFFFF0000.toInt()
        assertTrue(m.isComplete(paint))
    }

    /** The app must find exactly the regions the page generator (tools/make_pages.py) found. */
    @Test
    fun shippedPagesHaveTheExpectedRegions() {
        val dir = File("src/main/assets/pages")
        val expected = File(dir, "regions.txt").readLines().filter { it.isNotBlank() }
            .associate { it.substringBefore(' ') to it.substringAfter(' ').trim().toInt() }
        val pages = dir.listFiles { f -> f.name.endsWith(".png") }!!.sortedBy { it.name }
        assertEquals(expected.keys.sorted(), pages.map { it.name.removeSuffix(".png") })
        for (f in pages) {
            val img = ImageIO.read(f)
            val w = img.width
            val h = img.height
            assertEquals(f.name, 1, img.raster.numBands)
            val grey = img.raster.getSamples(0, 0, w, h, 0, null as IntArray?)
            val dark = IntArray(w * h) { 255 - grey[it] }
            val m = RegionMap.build(dark, w, h)
            assertEquals(f.name, expected.getValue(f.name.removeSuffix(".png")), m.count)
            for (r in 1..m.count) {
                assertTrue(f.name, m.bounds[r * 4] < m.bounds[r * 4 + 2] && m.bounds[r * 4 + 1] < m.bounds[r * 4 + 3])
            }
        }
    }
}
