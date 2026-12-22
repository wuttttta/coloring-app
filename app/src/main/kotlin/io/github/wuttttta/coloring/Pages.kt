package io.github.wuttttta.coloring

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.FileOutputStream

/** The coloring pages shipped in assets/pages, and the child's progress on each of them. */
object Pages {

    /** A page ready for the editor. */
    class Loaded(val lines: Bitmap, val regions: RegionMap, val color: Bitmap)

    /** Page ids in gallery order, e.g. "01_cat". */
    fun list(ctx: Context): List<String> =
        (ctx.assets.list("pages") ?: emptyArray())
            .filter { it.endsWith(".png") }
            .map { it.removeSuffix(".png") }
            .sorted()

    private fun progressFile(ctx: Context, id: String) = File(File(ctx.filesDir, "art"), "$id.png")

    fun hasProgress(ctx: Context, id: String) = progressFile(ctx, id).exists()

    /** Decodes the line art, finds its regions and loads the saved coloring. Slow: call off the UI thread. */
    fun load(ctx: Context, id: String): Loaded {
        val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
        val src = ctx.assets.open("pages/$id.png").use { BitmapFactory.decodeStream(it, null, opts) }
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
        val lines = ctx.assets.open("pages/$id.png").use { BitmapFactory.decodeStream(it, null, o) }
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
