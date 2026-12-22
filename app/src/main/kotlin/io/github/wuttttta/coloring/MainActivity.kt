package io.github.wuttttta.coloring

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
import java.util.concurrent.Executors

/**
 * The whole app: a gallery of pages, and the coloring screen.
 *
 * Made for children who can't read yet, so there is no text anywhere: only pictures and big buttons.
 */
class MainActivity : Activity() {

    /** One background thread for everything slow (decoding, saving), so those jobs run in order. */
    private val io = Executors.newSingleThreadExecutor()

    private lateinit var root: FrameLayout
    private lateinit var gallery: View
    private lateinit var editor: View
    private lateinit var canvas: CanvasView
    private lateinit var undoButton: View
    private lateinit var fitButton: View
    private lateinit var saveButton: View
    private lateinit var grid: TileGrid

    private val cards = HashMap<String, ImageView>()
    private val swatches = ArrayList<Swatch>()
    private val toolButtons = ArrayList<Pair<CanvasView.Tool, View>>()
    private val sizeDots = ArrayList<SizeDot>()

    /** The page open in the editor, or null in the gallery. */
    private var current: String? = null
    private var loadToken = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        root = FrameLayout(this)
        gallery = buildGallery()
        editor = buildEditor()
        editor.visibility = View.GONE
        root.addView(gallery, MATCH, MATCH)
        root.addView(editor, MATCH, MATCH)
        setContentView(root)
        // Keep clear of the camera cutout, which sits on a side edge in landscape.
        root.setOnApplyWindowInsetsListener { v, insets ->
            val c = insets.displayCutout
            v.setPadding(c?.safeInsetLeft ?: 0, c?.safeInsetTop ?: 0, c?.safeInsetRight ?: 0, c?.safeInsetBottom ?: 0)
            insets
        }
        hideSystemBars()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    /** Full screen, so small hands don't hit the home or back buttons by accident. */
    @Suppress("DEPRECATION")
    private fun hideSystemBars() {
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.let {
                it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                it.hide(WindowInsets.Type.systemBars())
            }
        } else {
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
    }

    override fun onPause() {
        super.onPause()
        // The app may never come back: store the page being colored.
        val id = current ?: return
        if (!canvas.dirty) return
        val copy = canvas.colorForSaving()?.copy(android.graphics.Bitmap.Config.ARGB_8888, false) ?: return
        io.execute {
            try {
                Pages.saveProgress(this, id, copy)
            } catch (e: Throwable) {
                Log.w(TAG, "saving progress failed", e)
            }
            copy.recycle()
        }
    }

    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (current != null) closeEditor() else super.onBackPressed()
    }

    private fun dp(v: Float): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

    // ------------------------------------------------------------------ gallery

    private fun buildGallery(): View {
        val heightDp = resources.displayMetrics.heightPixels / resources.displayMetrics.density
        grid = TileGrid(this, if (heightDp > 700) 3 else 2, dp(14f)).apply {
            setPadding(dp(18f), dp(16f), dp(18f), dp(20f))
            clipToPadding = false
            clipChildren = false
        }
        // First card: add your own picture.
        grid.addView(card().apply {
            setImageResource(R.drawable.ic_add)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setOnClickListener { choosePicture() }
        })
        for (id in Pages.list(this)) addCard(id, -1)
        return HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = false
            clipToPadding = false
            clipChildren = false
            addView(grid, ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, MATCH))
        }
    }

    private fun card() = ImageView(this).apply {
        scaleType = ImageView.ScaleType.FIT_XY
        background = rounded(Color.WHITE, dp(18f).toFloat())
        outlineProvider = ViewOutlineProvider.BACKGROUND
        clipToOutline = true
        elevation = dp(4f).toFloat()
        foreground = RippleDrawable(ColorStateList.valueOf(0x30000000), null, rounded(Color.WHITE, dp(18f).toFloat()))
    }

    /** Adds a page to the gallery at child position [at] (-1 = at the end) and draws its card. */
    private fun addCard(id: String, at: Int) {
        val card = card()
        card.setOnClickListener { openEditor(id) }
        if (Pages.isImported(id)) {
            // Holding an own picture offers to delete it. The question is text: it is for a grown-up.
            card.setOnLongClickListener {
                AlertDialog.Builder(this)
                    .setMessage(R.string.delete_question)
                    .setPositiveButton(R.string.delete) { _, _ ->
                        grid.removeView(card)
                        cards.remove(id)
                        io.execute { Pages.delete(this, id) }
                    }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
                true
            }
        }
        cards[id] = card
        grid.addView(card, at)
        refreshCard(id)
    }

    /** The "+" card: pick a picture from the phone; it becomes a page to color. */
    @Suppress("DEPRECATION")
    private fun choosePicture() {
        try {
            startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE), PICK)
        } catch (e: Exception) {
            Toast.makeText(this, R.string.import_failed, Toast.LENGTH_SHORT).show()
        }
    }

    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (requestCode != PICK || resultCode != RESULT_OK || uri == null) return
        io.execute {
            val id = try {
                Pages.importPicture(this, uri)
            } catch (e: Throwable) {
                Log.w(TAG, "import failed", e)
                null
            }
            runOnUiThread {
                if (id == null) {
                    Toast.makeText(this, R.string.import_failed, Toast.LENGTH_SHORT).show()
                } else {
                    addCard(id, 1) // right after the "+" card
                    openEditor(id)
                }
            }
        }
    }

    /** Redraws a page's card from its line art and saved colors (on the background thread). */
    private fun refreshCard(id: String) {
        io.execute {
            try {
                // The blank page shows a marker until something is drawn on it.
                val hint = if (id.endsWith("_blank")) getDrawable(R.drawable.ic_marker) else null
                val bmp = Pages.thumb(this, id, hint)
                runOnUiThread { cards[id]?.setImageBitmap(bmp) }
            } catch (e: Throwable) {
                Log.w(TAG, "thumbnail of $id failed", e)
            }
        }
    }

    // ------------------------------------------------------------------ editor

    private fun buildEditor(): View {
        val m = resources.displayMetrics
        val shortSideDp = minOf(m.widthPixels, m.heightPixels) / m.density
        val maxCell = dp(if (shortSideDp > 600) 96f else 76f)
        val gap = dp(8f)

        val palette = CellGrid(this, 3, 7, maxCell).apply {
            background = rounded(0xD9FFFFFF.toInt(), dp(22f).toFloat())
            setPadding(dp(4f), dp(4f), dp(4f), dp(4f))
        }
        for ((i, c) in COLORS.withIndex()) {
            val s = Swatch(this, c, i == COLORS.size - 1)
            s.foreground = ripple()
            s.setOnClickListener { pick(s) }
            swatches.add(s)
            palette.addView(s)
        }

        canvas = CanvasView(this)
        canvas.onUndoChanged = { can -> undoButton.alpha = if (can) 1f else 0.3f }
        canvas.onZoomChanged = { zoomed -> fitButton.alpha = if (zoomed) 1f else 0.3f }

        val tools = CellGrid(this, 2, 6, maxCell).apply {
            background = rounded(0xD9FFFFFF.toInt(), dp(22f).toFloat())
            setPadding(dp(4f), dp(4f), dp(4f), dp(4f))
        }
        tools.addView(button(R.drawable.ic_home) { closeEditor() })
        undoButton = button(R.drawable.ic_undo) { canvas.undo() }
        tools.addView(undoButton)
        for ((tool, icon) in listOf(
            CanvasView.Tool.FILL to R.drawable.ic_fill,
            CanvasView.Tool.BRUSH to R.drawable.ic_brush,
            CanvasView.Tool.MARKER to R.drawable.ic_marker,
            CanvasView.Tool.ERASER to R.drawable.ic_eraser,
        )) {
            val b = button(icon) { useTool(tool) }
            toolButtons.add(tool to b)
            tools.addView(b)
        }
        for ((i, f) in floatArrayOf(0.22f, 0.40f, 0.66f).withIndex()) {
            val d = SizeDot(this, f)
            d.foreground = ripple()
            d.setOnClickListener { useSize(i) }
            sizeDots.add(d)
            tools.addView(d)
        }
        fitButton = button(R.drawable.ic_fit) { canvas.resetZoom() }
        tools.addView(fitButton)
        tools.addView(button(R.drawable.ic_trash) { canvas.clearAll() })
        saveButton = button(R.drawable.ic_save) { savePicture() }
        tools.addView(saveButton)

        undoButton.alpha = 0.3f
        fitButton.alpha = 0.3f
        pick(swatches[0])
        useTool(CanvasView.Tool.FILL)
        useSize(1)

        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            isBaselineAligned = false
            setPadding(gap, gap, gap, gap)
            addView(palette, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, MATCH))
            addView(canvas, LinearLayout.LayoutParams(0, MATCH, 1f))
            addView(tools, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, MATCH))
        }
    }

    private fun button(icon: Int, action: () -> Unit): ImageView = ImageView(this).apply {
        setImageResource(icon)
        scaleType = ImageView.ScaleType.FIT_CENTER
        val p = dp(11f)
        setPadding(p, p, p, p)
        foreground = ripple()
        setOnClickListener { action() }
    }

    /** A soft circle that spreads from the finger, so a tap visibly lands. */
    private fun ripple() = RippleDrawable(ColorStateList.valueOf(0x30000000), null, null)

    private fun mark(v: View, on: Boolean) {
        v.isSelected = on
        v.background = if (on) rounded(0xFFFFE082.toInt(), dp(16f).toFloat()) else null
    }

    private fun pick(s: Swatch) {
        for (o in swatches) o.isSelected = o === s
        canvas.color = s.color
        canvas.rainbow = s.rainbow
        // Choosing a color while erasing means "I want to paint again".
        if (canvas.tool == CanvasView.Tool.ERASER) useTool(CanvasView.Tool.BRUSH)
        for (d in sizeDots) d.show(s.color, s.rainbow)
    }

    private fun useTool(t: CanvasView.Tool) {
        canvas.tool = t
        for ((tool, b) in toolButtons) mark(b, tool == t)
    }

    private fun useSize(i: Int) {
        canvas.sizeIndex = i
        for ((k, d) in sizeDots.withIndex()) mark(d, k == i)
        // A size only matters when drawing: leave the bucket for the brush.
        if (canvas.tool == CanvasView.Tool.FILL && toolButtons.isNotEmpty() && sizeChosenByHand) useTool(CanvasView.Tool.BRUSH)
        sizeChosenByHand = true
    }

    private var sizeChosenByHand = false

    private fun openEditor(id: String) {
        if (current != null) return
        current = id
        val token = ++loadToken
        canvas.setPage(null)
        gallery.visibility = View.GONE
        editor.visibility = View.VISIBLE
        io.execute {
            val page = try {
                Pages.load(this, id)
            } catch (e: Throwable) {
                Log.e(TAG, "loading $id failed", e)
                null
            }
            runOnUiThread {
                if (token != loadToken || current != id) return@runOnUiThread
                if (page == null) {
                    current = null
                    showGallery()
                } else {
                    canvas.setPage(page)
                }
            }
        }
    }

    private fun closeEditor() {
        val id = current ?: return
        current = null
        loadToken++
        val color = if (canvas.dirty) canvas.colorForSaving() else null
        canvas.setPage(null)
        showGallery()
        if (color != null) {
            io.execute {
                try {
                    Pages.saveProgress(this, id, color)
                } catch (e: Throwable) {
                    Log.w(TAG, "saving progress failed", e)
                }
            }
            refreshCard(id)
        }
    }

    private fun showGallery() {
        editor.visibility = View.GONE
        gallery.visibility = View.VISIBLE
    }

    /** The camera button: a copy of the picture goes to the phone's gallery. */
    private fun savePicture() {
        val picture = canvas.snapshot() ?: return
        saveButton.isEnabled = false
        saveButton.alpha = 0.3f
        io.execute {
            val ok = try {
                Pages.saveToGallery(this, picture)
            } catch (e: Throwable) {
                Log.w(TAG, "saving to gallery failed", e)
                false
            }
            picture.recycle()
            runOnUiThread {
                saveButton.isEnabled = true
                saveButton.alpha = 1f
                if (ok) canvas.celebrate()
                Toast.makeText(this, if (ok) R.string.saved else R.string.save_failed, Toast.LENGTH_SHORT)
                    .apply { setGravity(Gravity.CENTER, 0, 0) }
                    .show()
            }
        }
    }

    private fun rounded(color: Int, radius: Float) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radius
    }

    private companion object {
        const val TAG = "Colora"
        const val PICK = 1
        const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT

        /** The palette, row by row (3 per row). The last one is the rainbow. */
        val COLORS = intArrayOf(
            0xFFE53935.toInt(), 0xFFFB8C00.toInt(), 0xFFFDD835.toInt(),
            0xFF8BC34A.toInt(), 0xFF43A047.toInt(), 0xFF00897B.toInt(),
            0xFF4FC3F7.toInt(), 0xFF1E88E5.toInt(), 0xFF283593.toInt(),
            0xFF8E24AA.toInt(), 0xFFB39DDB.toInt(), 0xFFEC407A.toInt(),
            0xFFF8BBD0.toInt(), 0xFFFFCC9A.toInt(), 0xFFD7A26C.toInt(),
            0xFF795548.toInt(), 0xFF9E9E9E.toInt(), 0xFF212121.toInt(),
            0xFFFFFFFF.toInt(), 0xFF26C6DA.toInt(), 0xFF000000.toInt(),
        )
    }
}
