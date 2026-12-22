package io.github.wuttttta.coloring

/**
 * The fillable areas of a coloring page: every pixel that is not a line belongs to one region
 * (the pixels you reach from it without crossing a line).
 *
 * Plain Kotlin with no Android classes, so the unit tests run it on the JVM against the real pages.
 *
 * [labels] holds 0 for a line pixel and 1..[count] for a region. After the regions are found they are
 * grown a few pixels into the lines, so paint reaches under the soft edge of a line and leaves no
 * white halo. [area] is the size of each region before growing, [paintArea] after.
 */
class RegionMap private constructor(
    val width: Int,
    val height: Int,
    val labels: IntArray,
    val count: Int,
    val area: IntArray,
    val paintArea: IntArray,
    /** left, top, right, bottom (exclusive) of region r at index r * 4. */
    val bounds: IntArray,
) {
    fun at(x: Int, y: Int): Int =
        if (x < 0 || y < 0 || x >= width || y >= height) 0 else labels[y * width + x]

    /** The region at (x, y), or the closest one within [radius] pixels when that spot is a line. */
    fun near(x: Int, y: Int, radius: Int): Int {
        val c = at(x, y)
        if (c != 0) return c
        for (d in 1..radius) {
            for (k in -d..d) {
                var r = at(x + k, y - d)
                if (r == 0) r = at(x + k, y + d)
                if (r == 0) r = at(x - d, y + k)
                if (r == 0) r = at(x + d, y + k)
                if (r != 0) return r
            }
        }
        return 0
    }

    /**
     * True when every region big enough to matter is mostly painted.
     * [argb] is the color layer, one pixel per label; a pixel counts as painted when it is opaque.
     */
    fun isComplete(argb: IntArray): Boolean {
        val painted = IntArray(count + 1)
        for (i in labels.indices) {
            val l = labels[i]
            if (l != 0 && (argb[i] ushr 24) > 127) painted[l]++
        }
        var big = 0
        for (r in 1..count) {
            if (area[r] < MIN_AREA) continue
            big++
            if (painted[r] < paintArea[r] * 0.6f) return false
        }
        return big > 0
    }

    companion object {
        /** A pixel at least this dark (0..255) is a line. Same value as tools/make_pages.py. */
        const val BARRIER = 128

        /** Regions smaller than this (in pixels) are ignored when deciding a page is finished. */
        const val MIN_AREA = 1500

        /** [dark] is how dark each pixel of the line art is: 0 = paper, 255 = black line. */
        fun build(dark: IntArray, w: Int, h: Int, grow: Int = 3): RegionMap {
            val n = w * h
            val lab = IntArray(n)
            var parent = IntArray(1024)
            var next = 1
            // Pass 1: provisional labels, joined with the pixel to the left and the one above.
            for (y in 0 until h) {
                var i = y * w
                for (x in 0 until w) {
                    if (dark[i] < BARRIER) {
                        val left = if (x > 0) lab[i - 1] else 0
                        val up = if (y > 0) lab[i - w] else 0
                        if (left == 0 && up == 0) {
                            if (next == parent.size) parent = parent.copyOf(next * 2)
                            parent[next] = next
                            lab[i] = next
                            next++
                        } else if (left != 0 && up != 0) {
                            var a = left
                            while (parent[a] != a) a = parent[a]
                            var b = up
                            while (parent[b] != b) b = parent[b]
                            val root = if (a < b) a else b
                            parent[a] = root
                            parent[b] = root
                            parent[left] = root
                            parent[up] = root
                            lab[i] = root
                        } else {
                            lab[i] = if (left != 0) left else up
                        }
                    }
                    i++
                }
            }
            // Pass 2: final numbering 1..count. A root is always the smallest label of its set.
            val remap = IntArray(next)
            var count = 0
            for (p in 1 until next) {
                var r = p
                while (parent[r] != r) r = parent[r]
                if (remap[r] == 0) {
                    count++
                    remap[r] = count
                }
                remap[p] = remap[r]
            }
            val area = IntArray(count + 1)
            var lineCount = 0
            for (i in 0 until n) {
                val l = lab[i]
                if (l != 0) {
                    val r = remap[l]
                    lab[i] = r
                    area[r]++
                } else {
                    lineCount++
                }
            }
            // Grow each region into the line pixels next to it, one pixel per round.
            var zeros = IntArray(lineCount)
            var zc = 0
            for (i in 0 until n) if (lab[i] == 0) zeros[zc++] = i
            val pend = IntArray(zc)
            repeat(grow) {
                for (k in 0 until zc) {
                    val i = zeros[k]
                    val x = i % w
                    var l = 0
                    if (x > 0) l = lab[i - 1]
                    if (l == 0 && x < w - 1) l = lab[i + 1]
                    if (l == 0 && i >= w) l = lab[i - w]
                    if (l == 0 && i < n - w) l = lab[i + w]
                    pend[k] = l
                }
                var m = 0
                for (k in 0 until zc) {
                    if (pend[k] != 0) lab[zeros[k]] = pend[k] else zeros[m++] = zeros[k]
                }
                zc = m
            }
            val paintArea = IntArray(count + 1)
            val bounds = IntArray((count + 1) * 4)
            for (r in 0..count) {
                bounds[r * 4] = w
                bounds[r * 4 + 1] = h
            }
            for (y in 0 until h) {
                var i = y * w
                for (x in 0 until w) {
                    val l = lab[i++]
                    if (l == 0) continue
                    paintArea[l]++
                    val b = l * 4
                    if (x < bounds[b]) bounds[b] = x
                    if (y < bounds[b + 1]) bounds[b + 1] = y
                    if (x >= bounds[b + 2]) bounds[b + 2] = x + 1
                    if (y >= bounds[b + 3]) bounds[b + 3] = y + 1
                }
            }
            return RegionMap(w, h, lab, count, area, paintArea, bounds)
        }
    }
}
