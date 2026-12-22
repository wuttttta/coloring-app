package io.github.wuttttta.coloring

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream

/** The coloring pages shipped in assets/pages, and the child's progress on each of them. */
object Pages {

    /** A page ready for the editor. */
    class Loaded(val lines: Bitmap, val regions: RegionMap, val color: Bitmap)

    /** Page ids in gallery order: the family's own pictures (newest first), then the built-in ones, e.g. "01_cat". */
    fun list(ctx: Context): List<String> {
        val own = (importsDir(ctx).list() ?: emptyArray())
            .filter { it.endsWith(".png") }
            .map { it.removeSuffix(".png") }
            .sortedDescending()
        val builtIn = (ctx.assets.list("pages") ?: emptyArray())
            .filter { it.endsWith(".png") }
            .map { it.removeSuffix(".png") }
            .sorted()
        return own + builtIn
    }

    /** True for a page made from the family's own picture (those can be deleted). */
    fun isImported(id: String) = id.startsWith(IMPORT_PREFIX)

    private const val IMPORT_PREFIX = "u_"

    private fun importsDir(ctx: Context) = File(ctx.filesDir, "imports")

    /** The line art of a page: grey, white paper and dark lines. */
    private fun openLines(ctx: Context, id: String): InputStream =
        if (isImported(id)) FileInputStream(File(importsDir(ctx), "$id.png")) else ctx.assets.open("pages/$id.png")

    /**
     * Makes a new page from a picture the user chose: scales it onto a page, turns it into lines
     * (see [LineArt]) and stores it. Returns the new page id. Slow: call off the UI thread.
     */
    fun importPicture(ctx: Context, uri: Uri): String {
        val w = 1600
        val h = 1200
        // ImageDecoder turns photos the right way up (EXIF) by itself.
        val src = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val big = maxOf(info.size.width, info.size.height)
            if (big > 2400) decoder.setTargetSampleSize(big / 1600)
        }
        val page = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(page)
        c.drawColor(Color.WHITE)
        val s = minOf(w.toFloat() / src.width, h.toFloat() / src.height)
        val dw = (src.width * s).toInt()
        val dh = (src.height * s).toInt()
        c.drawBitmap(src, null, Rect((w - dw) / 2, (h - dh) / 2, (w + dw) / 2, (h + dh) / 2), Paint(Paint.FILTER_BITMAP_FLAG))
        src.recycle()
        val px = IntArray(w * h)
        page.getPixels(px, 0, w, 0, 0, w, h)
        for (i in px.indices) {
            val p = px[i]
            px[i] = (((p shr 16) and 0xFF) * 77 + ((p shr 8) and 0xFF) * 150 + (p and 0xFF) * 29) shr 8
        }
        val dark = LineArt.fromGrey(px, w, h)
        for (i in dark.indices) {
            val g = 255 - dark[i]
            dark[i] = (0xFF shl 24) or (g shl 16) or (g shl 8) or g
        }
        page.setPixels(dark, 0, w, 0, 0, w, h)
        val id = IMPORT_PREFIX + System.currentTimeMillis()
        val dir = importsDir(ctx)
        dir.mkdirs()
        val tmp = File(dir, "$id.tmp")
        FileOutputStream(tmp).use { page.compress(Bitmap.CompressFormat.PNG, 100, it) }
        page.recycle()
        if (!tmp.renameTo(File(dir, "$id.png"))) {
            tmp.delete()
            throw IllegalStateException("cannot store the imported page")
        }
        return id
    }

    /** Removes an imported page and its colors. */
    fun delete(ctx: Context, id: String) {
        if (!isImported(id)) return
        File(importsDir(ctx), "$id.png").delete()
        progressFile(ctx, id).delete()
    }

    private fun progressFile(ctx: Context, id: String) = File(File(ctx.filesDir, "art"), "$id.png")

    fun hasProgress(ctx: Context, id: String) = progressFile(ctx, id).exists()

    /** Decodes the line art, finds its regions and loads the saved coloring. Slow: call off the UI thread. */
    fun load(ctx: Context, id: String): Loaded {
        val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
        val src = openLines(ctx, id).use { BitmapFactory.decodeStream(it, null, opts) }
            ?: throw IllegalStateException("cannot decode page $id")
        val w = src.width
        val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        src.recycle()
        // The asset is grey: white paper, black lines. Turn it into "how dark" (0..255).
        for (i in px.indices) px[i] = 255 - (px[i] and 0xFF)
        val regions = RegionMap.build(px, w, h)
        // Black lines whose opacity is the darkness, to draw on top of the colors.
        for (i in px.indices) px[i] = px[i] shl 24
        val lines = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)

        var color: Bitmap? = null
        val f = progressFile(ctx, id)
        if (f.exists()) {
            val o = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
                inMutable = true
            }
            val saved = BitmapFactory.decodeFile(f.path, o)
            if (saved != null && saved.width == w && saved.height == h && saved.isMutable &&
                saved.config == Bitmap.Config.ARGB_8888
            ) {
                color = saved
            }
        }
        return Loaded(lines, regions, color ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888))
    }

    /** Stores the color layer of a page. Written to a temp file first so a crash can't leave half a file. */
    fun saveProgress(ctx: Context, id: String, color: Bitmap) {
        val f = progressFile(ctx, id)
        f.parentFile?.mkdirs()
        val tmp = File(f.path + ".tmp")
        FileOutputStream(tmp).use { color.compress(Bitmap.CompressFormat.PNG, 100, it) }
        if (!tmp.renameTo(f)) tmp.delete()
    }

    /** A small picture of the page as the child left it, for the gallery. */
    fun thumb(ctx: Context, id: String, emptyHint: Drawable?): Bitmap {
        val o = BitmapFactory.Options().apply { inSampleSize = 4 }
        val lines = openLines(ctx, id).use { BitmapFactory.decodeStream(it, null, o) }
            ?: throw IllegalStateException("cannot decode page $id")
        val w = lines.width
        val h = lines.height
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(Color.WHITE)
        val f = progressFile(ctx, id)
        val saved = if (f.exists()) BitmapFactory.decodeFile(f.path, o) else null
        if (saved != null) {
            c.drawBitmap(saved, null, Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG))
            saved.recycle()
        } else if (emptyHint != null) {
            val s = h / 3
            emptyHint.setBounds(w / 2 - s / 2, h / 2 - s / 2, w / 2 + s / 2, h / 2 + s / 2)
            emptyHint.draw(c)
        }
        // The small line art is white with dark lines: multiplying keeps the colors and adds the lines.
        c.drawBitmap(lines, 0f, 0f, Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.MULTIPLY) })
        lines.recycle()
        return out
    }

    /** Puts a finished picture in the phone's gallery (Pictures/Colora). No permission needed on Android 10+. */
    fun saveToGallery(ctx: Context, picture: Bitmap): Boolean {
        val resolver = ctx.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "colora_${System.currentTimeMillis()}.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Colora")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
            ?: return false
        return try {
            val out = resolver.openOutputStream(uri) ?: throw IllegalStateException("no stream")
            out.use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            true
        } catch (e: Exception) {
            try {
                resolver.delete(uri, null, null)
            } catch (ignored: Exception) {
            }
            false
        }
    }
}
