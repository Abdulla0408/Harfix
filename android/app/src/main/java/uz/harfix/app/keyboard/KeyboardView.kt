package uz.harfix.app.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Path
import android.graphics.RectF
import android.graphics.RenderNode
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import java.util.Locale
import kotlin.math.abs

/**
 * Keyboard looks. [style]: 0 light and 1 dark frosted glass; 2 Lojuvard, 3 Shafaq, 4 Tun and
 * 5 the user's photo are "vivid": a rich background behind see-through glass keys and white
 * letters.
 */
class KeyboardTheme(val style: Int) {
    val vivid = style >= 2
    private val dark = style == 1

    val backgroundTop = when (style) {
        0 -> 0xFFEDF1F7
        1 -> 0xFF1C222B
        2 -> 0xFF2A4C8F
        3 -> 0xFF3B1F5C
        4 -> 0xFF0F2027
        else -> 0xFF14181E
    }.toInt()
    val backgroundBottom = when (style) {
        0 -> 0xFFD6DEE9
        1 -> 0xFF0E1116
        2 -> 0xFF0B1630
        3 -> 0xFFC2570C
        4 -> 0xFF2C5364
        else -> 0xFF14181E
    }.toInt()
    val key = if (vivid) 0x33FFFFFF else if (dark) 0x38FFFFFF else 0xD9FFFFFF.toInt()
    val keyPressed = if (vivid) 0x66FFFFFF else if (dark) 0x66FFFFFF else 0xFFFFFFFF.toInt()
    val func = if (vivid) 0x1AFFFFFF else if (dark) 0x1FFFFFFF else 0x73FFFFFF
    val funcPressed = if (vivid) 0x47FFFFFF else if (dark) 0x40FFFFFF else 0xB3FFFFFF.toInt()
    val newLetter = if (vivid) 0x4DF2C14E else if (dark) 0x66C9A23A else 0xCCFFE3A0.toInt()
    val newLetterPressed = if (vivid) 0x80F2C14E.toInt() else if (dark) 0x99C9A23A.toInt() else 0xFFFFD36B.toInt()
    /** The bright rim of the glass and its top highlight. */
    val edge = if (vivid) 0x24FFFFFF else if (dark) 0x2EFFFFFF else 0xB3FFFFFF.toInt()
    val highlight = if (vivid) 0x38FFFFFF else if (dark) 0x40FFFFFF else 0xFFFFFFFF.toInt()
    val text = if (vivid || dark) 0xFFF4F6F8.toInt() else 0xFF10141A.toInt()
    val hint = if (vivid) 0xB3FFFFFF.toInt() else if (dark) 0xFF8B96A3.toInt() else 0xFF6D7885.toInt()
    val shadow = if (vivid) 0 else if (dark) 0x40000000 else 0x1F1B2F5E
    val popup = if (vivid) 0xF0263040.toInt() else if (dark) 0xF22C323B.toInt() else 0xF7FFFFFF.toInt()
    val popupBorder = if (vivid || dark) 0x40FFFFFF else 0x33000000
    val strip = if (vivid || dark) 0xFFF4F6F8.toInt() else 0xFF1B2F5E.toInt()
    val separator = if (vivid || dark) 0x33FFFFFF else 0x261B2F5E

    companion object {
        const val ACCENT = 0xFF1C6EF2.toInt()
        const val ACCENT_PRESSED = 0xFF1557C4.toInt()
        const val TRAIL = 0xCC1C6EF2.toInt()

        /** Names of the menu's theme steps (the "theme" preference). */
        val NAMES = listOf("Avto", "Yoruğ", "Qoronği", "Lojuvard", "Şafaq", "Tun", "Rasm")
    }
}

/** What the keyboard view reports to the input method service. */
interface KeyboardListener {
    fun onText(text: String)
    fun onKey(kind: KeyKind)
    fun onPress(kind: KeyKind)
    fun onSpaceLongPress()

    /** A word in the suggestion strip was tapped. */
    fun onSuggestion(text: String) {}

    /** A word was drawn over the letters: the [path], the letter key centres and a key's width. */
    fun onGlide(path: List<Glide.P>, centers: Map<Char, Glide.P>, keyWidth: Float) {}

    /** A toolbar button or a panel key ("menu", "edit:left", "paste:0"...). */
    fun onAction(action: String) {}

    /** An emoji from the emoji panel. */
    fun onEmoji(text: String) = onText(text)
}

/** The Harfix keyboard, drawn by hand: no XML keyboards, works the same on every phone. */
@SuppressLint("ViewConstructor")
class KeyboardView(context: Context) : View(context) {
    var listener: KeyboardListener? = null

    private var shift = Shift.OFF
    private var enterIcon = EnterIcon.NEWLINE
    /** Key preview bubbles (off in password fields). */
    private var showPreview = true
    private var spaceLabel = "Harfix"
    private var layout: Layout = Layouts.latin(null, false)

    private val density = resources.displayMetrics.density
    @Suppress("DEPRECATION")
    private val sp = resources.displayMetrics.scaledDensity
    private var navInset = 0
    private val keys = ArrayList<Pair<Key, RectF>>()
    private var theme = KeyboardTheme(
        if (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES) 1 else 0,
    )

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()

    /**
     * The long-press popup of alternative letters. [rightToLeft]: the first item sits at the right,
     * over a key on the right half of the keyboard, and the rest run to the left.
     */
    private class Alts(val items: List<String>, val rect: RectF, val cell: Float, val rightToLeft: Boolean = false) {
        var selected = 0

        /** The cell (from the left) where item [i] is drawn. */
        fun slot(i: Int) = if (rightToLeft) items.size - 1 - i else i

        /** The item under [x]. */
        fun itemAt(x: Float): Int {
            val cellIndex = ((x - rect.left) / cell).toInt().coerceIn(0, items.size - 1)
            return if (rightToLeft) items.size - 1 - cellIndex else cellIndex
        }
    }

    /** One finger on the keyboard. */
    private class Touch(var key: Key, var rect: RectF) {
        /** Already handled (shift, backspace, long press...): nothing to do on release. */
        var consumed = false
        var alts: Alts? = null
    }

    private val touches = HashMap<Int, Touch>()
    private val handler = Handler(Looper.getMainLooper())
    private val timers = HashMap<Int, Runnable>()

    // emoji panel: a scrolling grid in the top part of the "emoji" layout
    private val emojiArea = RectF()
    /** Each emoji with its row and column in the grid; groups start on a new row. */
    private var emojiCells: List<Triple<String, Int, Int>> = emptyList()
    /** The first row of each group. */
    private var emojiGroupRows: IntArray = IntArray(0)
    private var emojiGroupSizes: IntArray = IntArray(0)
    private var emojiRows = 0
    private var emojiScroll = 0f
    private var emojiGroup = 0
    private var emojiPointer = -1
    private var emojiDownY = 0f
    private var emojiDownScroll = 0f
    private var emojiPressed = -1
    private var emojiMoved = false
    private val emojiPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }

    // suggestion strip (on top, for Latin letters in ordinary text fields)
    private var strip = false
    private var suggestions: List<String> = emptyList()
    private var stripPointer = -1
    private var stripCell = -1

    // glide typing: one finger drawing over the letters
    private var glideOn = false
    private var glidePointer = -1
    private var gliding = false
    private val glidePath = ArrayList<Glide.P>()
    private var downX = 0f
    private var downY = 0f
    /** Width of a letter key, measured in [computeKeys]. */
    private var letterWidth = 0f

    /** One-handed: 0 off, 1 keys on the left, 2 on the right. */
    private var oneHand = 0
    /** Key height: 1 normal, below or above for small and large keyboards. */
    private var scale = 1f
    /** 0 follows the phone, 1 light, 2 dark. */
    private var themeMode = 0
    private val gutterSwitch = RectF()
    private val gutterOff = RectF()
    private val bgPaint = Paint()
    /** The background gradient is made once per size and theme, not on every frame. */
    private var bgKey: Pair<Int, KeyboardTheme>? = null
    private val pressedRect = RectF()
    /** The keys at rest, recorded once (API 29+); [baseDirty] when they must be recorded again. */
    private var baseNode: Any? = null // a RenderNode; typed loosely so API 26-28 never loads the class
    private var baseDirty = true

    private fun systemDark() =
        resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    /** The menu's theme step (0 auto ... 6 photo) as a [KeyboardTheme] style. */
    private fun style(): Int = when (themeMode) {
        0 -> if (systemDark()) 1 else 0
        1 -> 0
        2 -> 1
        3 -> 2
        4 -> 3
        5 -> 4
        else -> if (photo != null) 5 else 2
    }

    /** The user's background picture (theme step 6), or null. */
    private var photo: android.graphics.Bitmap? = null
    private val photoPaint = Paint(Paint.FILTER_BITMAP_FLAG)

    /** Thumbnails for the clipboard panel's picture keys ("img:N"). */
    private var thumbs: Map<String, android.graphics.Bitmap> = emptyMap()
    private val thumbRect = RectF()
    private val thumbDst = RectF()
    private val thumbPath = Path()

    fun setThumbs(map: Map<String, android.graphics.Bitmap>) {
        if (map == thumbs) return
        thumbs = map
        baseDirty = true
        invalidate()
    }

    fun setPhoto(bitmap: android.graphics.Bitmap?) {
        if (bitmap === photo) return
        photo = bitmap
        theme = KeyboardTheme(style())
        baseDirty = true
        invalidate()
    }

    /** One-handed mode, size and theme (from the menu). */
    fun setLook(oneHand: Int, scale: Float, themeMode: Int) {
        val changed = oneHand != this.oneHand || scale != this.scale || themeMode != this.themeMode
        this.oneHand = oneHand
        this.scale = scale
        this.themeMode = themeMode
        if (!changed) return
        theme = KeyboardTheme(style())
        baseDirty = true
        requestLayout()
        computeKeys()
        invalidate()
    }

    private val padTop get() = 6 * density
    private val padX get() = 3 * density
    private val padBottom get() = 4 * density + navInset
    private val stripHeight get() = if (strip) 40 * density else 0f

    /** Normal key height: 54dp, 40dp in landscape. */
    private fun keyHeight(): Float =
        (if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) 40f else 54f) * density * scale

    fun setLayout(l: Layout) {
        layout = l
        baseDirty = true
        emojiPointer = -1
        emojiPressed = -1
        cancelAll()
        requestLayout()
        computeKeys()
        invalidate()
    }

    fun setShift(s: Shift) {
        if (s != shift) baseDirty = true
        shift = s
        invalidate()
    }

    fun setEnterIcon(icon: EnterIcon) {
        if (icon != enterIcon) baseDirty = true
        enterIcon = icon
        invalidate()
    }

    fun setShowPreview(show: Boolean) {
        showPreview = show
    }

    fun setSpaceLabel(text: String) {
        if (text != spaceLabel) baseDirty = true
        spaceLabel = text
        invalidate()
    }

    /** Shows or hides the suggestion strip above the keys. */
    fun setStrip(on: Boolean) {
        if (on == strip) return
        strip = on
        baseDirty = true
        if (!on) suggestions = emptyList()
        requestLayout()
        computeKeys()
        invalidate()
    }

    /** Up to three words: the first is shown in the middle. */
    fun setSuggestions(words: List<String>) {
        if (words == suggestions) return
        suggestions = words
        if (strip) invalidate()
    }

    /** The picture shown in the strip's "just copied" chip. */
    private var chipThumb: android.graphics.Bitmap? = null

    fun setChipThumb(bitmap: android.graphics.Bitmap?) {
        chipThumb = bitmap
        if (strip) invalidate()
    }

    /** The strip offers what was just copied (a single [Suggest.CLIP] entry). */
    private val chipShown get() = suggestions.size == 1 && suggestions[0].startsWith(Suggest.CLIP)

    /** The chip: a pill on the left of the strip. */
    private fun chipRect(): RectF {
        val top = padTop / 2 + 3 * density
        val bottom = padTop + stripHeight - 5 * density
        return RectF(padX + 4 * density, top, padX + (width - padX * 2) * 0.72f, bottom)
    }

    private fun drawChip(c: Canvas) {
        val t = theme
        val r = chipRect()
        val radius = r.height() / 2
        fill.color = if (stripPointer >= 0) t.keyPressed else t.key
        c.drawRoundRect(r, radius, radius, fill)
        val entry = suggestions[0].removePrefix(Suggest.CLIP)
        var x = r.left + radius * 0.9f
        val cy = r.centerY()
        // a small clipboard, as on the toolbar
        val s = r.height() * 0.22f
        stroke.color = t.strip
        stroke.strokeWidth = 1.5f * density
        c.drawRoundRect(x - s * 0.7f, cy - s * 0.85f, x + s * 0.7f, cy + s * 0.95f, s * 0.2f, s * 0.2f, stroke)
        c.drawLine(x - s * 0.35f, cy, x + s * 0.35f, cy, stroke)
        x += s * 1.6f
        val pic = chipThumb
        if (entry == Suggest.CLIP_PICTURE) {
            if (pic != null) {
                val h = r.height() - 6 * density
                val w = h * pic.width / pic.height.coerceAtLeast(1)
                val dst = RectF(x, cy - h / 2, x + minOf(w, h * 1.6f), cy + h / 2)
                c.save()
                thumbPath.reset()
                thumbPath.addRoundRect(dst, 4 * density, 4 * density, Path.Direction.CW)
                c.clipPath(thumbPath)
                c.drawBitmap(pic, null, dst, photoPaint)
                c.restore()
                x = dst.right + 8 * density
            }
            label.textAlign = Paint.Align.LEFT
            label.typeface = Typeface.DEFAULT
            label.textSize = 14 * sp
            label.color = t.strip
            c.drawText("Rasm", x, cy - (label.descent() + label.ascent()) / 2, label)
            label.textAlign = Paint.Align.CENTER
            return
        }
        label.textAlign = Paint.Align.LEFT
        label.typeface = Typeface.DEFAULT
        label.textSize = 14 * sp
        label.color = t.strip
        val room = r.right - radius * 0.6f - x
        var shown = entry
        while (shown.length > 1 && label.measureText(shown) > room) shown = shown.dropLast(2) + "…"
        c.drawText(shown, x, cy - (label.descent() + label.ascent()) / 2, label)
        label.textAlign = Paint.Align.CENTER
    }

    fun setGlide(on: Boolean) {
        glideOn = on
    }

    private val emojiColumns get() = if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) 12 else 8
    private val emojiCell get() = if (emojiArea.isEmpty) 1f else emojiArea.width() / emojiColumns
    private val emojiRowHeight get() = minOf(emojiCell, keyHeight() * 0.85f)

    /** The emoji panel's groups (the first is "recent"), already left without emoji the font cannot draw. */
    fun setEmoji(groups: List<List<String>>) {
        val cols = emojiColumns
        val cells = ArrayList<Triple<String, Int, Int>>()
        val starts = IntArray(groups.size)
        val sizes = IntArray(groups.size)
        var row = 0
        groups.forEachIndexed { g, list ->
            starts[g] = row
            var col = 0
            for (e in list) {
                cells.add(Triple(e, row, col))
                sizes[g]++
                if (++col == cols) {
                    col = 0
                    row++
                }
            }
            if (col != 0) row++
        }
        emojiCells = cells
        emojiGroupRows = starts
        emojiGroupSizes = sizes
        emojiRows = row
        // start with the recent emoji, or the smileys when there are none yet
        scrollEmojiTo(if (groups.firstOrNull().isNullOrEmpty()) 1 else 0)
    }

    private fun maxEmojiScroll() = maxOf(0f, emojiRows * emojiRowHeight - emojiArea.height())

    /** Scrolls the grid to group [g]. */
    fun scrollEmojiTo(g: Int) {
        val row = emojiGroupRows.getOrNull(g) ?: return
        emojiScroll = (row * emojiRowHeight).coerceIn(0f, maxEmojiScroll())
        updateEmojiGroup()
        invalidate()
    }

    /** The tab of the group at the top of the grid is lit. */
    private fun updateEmojiGroup() {
        val topRow = ((emojiScroll + emojiRowHeight / 2) / emojiRowHeight).toInt()
        val shown = emojiGroupRows.indices.filter { emojiGroupSizes[it] > 0 }
        var g = shown.lastOrNull { emojiGroupRows[it] <= topRow } ?: shown.firstOrNull() ?: 0
        // at the very end the last group cannot reach the top: light it
        if (emojiScroll >= maxEmojiScroll() - 1f && emojiScroll > 0f) g = shown.lastOrNull() ?: g
        if (g != emojiGroup) {
            emojiGroup = g
            baseDirty = true
        }
    }

    private fun emojiAt(x: Float, y: Float): Int {
        if (!emojiArea.contains(x, y)) return -1
        val col = ((x - emojiArea.left) / emojiCell).toInt()
        val row = ((y - emojiArea.top + emojiScroll) / emojiRowHeight).toInt()
        return emojiCells.indexOfFirst { it.second == row && it.third == col }
    }

    private fun drawEmoji(c: Canvas) {
        if (layout.name != "emoji" || emojiArea.isEmpty) return
        val h = emojiRowHeight
        val w = emojiCell
        emojiPaint.textSize = minOf(h, w) * 0.62f
        val baseline = (emojiPaint.descent() + emojiPaint.ascent()) / 2
        c.save()
        c.clipRect(emojiArea)
        val first = (emojiScroll / h).toInt()
        val last = ((emojiScroll + emojiArea.height()) / h).toInt()
        for ((i, cell) in emojiCells.withIndex()) {
            val (e, row, col) = cell
            if (row > last) break // cells run row by row
            if (row < first) continue
            val cx = emojiArea.left + w * (col + 0.5f)
            val cy = emojiArea.top + h * (row + 0.5f) - emojiScroll
            if (i == emojiPressed) {
                fill.color = theme.keyPressed
                c.drawCircle(cx, cy, minOf(w, h) * 0.48f, fill)
            }
            c.drawText(e, cx, cy - baseline, emojiPaint)
        }
        c.restore()
    }

    private val shifted get() = shift != Shift.OFF

    /** The text a key types now (upper case while shifted). */
    private fun shiftText(text: String): String =
        if (shifted && text.any { it.isLetter() }) text.uppercase(Locale.ROOT) else text

    // --- geometry ----------------------------------------------------------------------------

    private fun computeKeys() {
        keys.clear()
        if (width == 0) return
        if (layout.name == "numpad") {
            computeNumpad()
            return
        }
        val gapX = 3 * density
        val gapY = 5 * density
        var y = padTop + stripHeight
        letterWidth = 0f
        // one-handed: the keys take 84% of the width, the rest holds two buttons
        val usable = if (oneHand == 0) width.toFloat() else width * 0.84f
        val left = if (oneHand == 2) width - usable else 0f
        val gutterLeft = if (oneHand == 1) usable else 0f
        val gutterRight = if (oneHand == 1) width.toFloat() else width - usable
        val rowsTop = y
        emojiArea.setEmpty()
        for ((rowIndex, row) in layout.rows.withIndex()) {
            val h = keyHeight() * row.height
            if (layout.name == "emoji" && rowIndex == 0) emojiArea.set(left + padX, y, left + usable - padX, y + h)
            val unit = (usable - padX * 2) / row.keys.sumOf { it.width.toDouble() }.toFloat()
            var x = left + padX
            for (k in row.keys) {
                val w = k.width * unit
                if (k.kind != KeyKind.SPACER) {
                    keys.add(k to RectF(x + gapX / 2, y + gapY / 2, x + w - gapX / 2, y + h - gapY / 2))
                    if (k.kind == KeyKind.CHAR && letterWidth == 0f) letterWidth = w
                }
                x += w
            }
            y += h
        }
        if (oneHand != 0) {
            val mid = (rowsTop + y) / 2
            gutterSwitch.set(gutterLeft, rowsTop, gutterRight, mid)
            gutterOff.set(gutterLeft, mid, gutterRight, y)
        } else {
            gutterSwitch.setEmpty()
            gutterOff.setEmpty()
        }
    }

    /**
     * The number pad (Layouts.numpad): a narrow arithmetic column, big digits, % ␣ ⌫ on the right
     * and a bottom row, all in the letters' height.
     */
    private fun computeNumpad() {
        letterWidth = 0f
        gutterSwitch.setEmpty()
        gutterOff.setEmpty()
        val rows = layout.rows
        if (rows.size < 4) return
        val gapX = 3 * density
        val gapY = 5 * density
        val usable = width - padX * 2
        val x0 = padX
        val top = padTop + stripHeight
        val kh = keyHeight()
        val digitsH = 3.9f * kh
        val u = usable / (0.75f + 3 * 1.35f + 0.9f)
        fun add(k: Key, l: Float, t: Float, r: Float, b: Float) {
            keys.add(k to RectF(l + gapX / 2, t + gapY / 2, r - gapX / 2, b - gapY / 2))
        }
        val ops = rows[0].keys
        ops.forEachIndexed { i, k -> add(k, x0, top + digitsH * i / ops.size, x0 + 0.75f * u, top + digitsH * (i + 1) / ops.size) }
        val dx = x0 + 0.75f * u
        rows[1].keys.forEachIndexed { i, k ->
            val col = i % 3
            val row = i / 3
            add(k, dx + col * 1.35f * u, top + row * digitsH / 3, dx + (col + 1) * 1.35f * u, top + (row + 1) * digitsH / 3)
        }
        val rx = dx + 3 * 1.35f * u
        val side = rows[2].keys
        side.forEachIndexed { i, k -> add(k, rx, top + digitsH * i / side.size, x0 + usable, top + digitsH * (i + 1) / side.size) }
        val bottom = rows[3].keys
        val widths = floatArrayOf(0.9f, 0.6f, 0.8f, 1.35f, 0.8f, 0.6f, 0.9f)
        val total = bottom.indices.sumOf { widths.getOrElse(it) { 1f }.toDouble() }.toFloat()
        var x = x0
        val by = top + digitsH
        bottom.forEachIndexed { i, k ->
            val w = usable * widths.getOrElse(i) { 1f } / total
            add(k, x, by, x + w, by + rows[3].height * kh)
            x += w
        }
    }

    /** Centres of the single-letter keys (lower case), for glide typing. */
    private fun letterCenters(): Map<Char, Glide.P> {
        val out = HashMap<Char, Glide.P>()
        for ((k, r) in keys) {
            if (k.kind == KeyKind.CHAR && k.label.length == 1 && k.label[0].isLetter()) {
                out[k.label[0].lowercaseChar()] = Glide.P(r.centerX(), r.centerY())
            }
        }
        return out
    }

    /** The three strip cells: left, middle (the best word), right. */
    private fun stripCells(): List<Pair<String, RectF>> {
        val top = padTop / 2
        val bottom = padTop + stripHeight - 2 * density
        val w = (width - padX * 2) / 3f
        val order = listOf(1, 0, 2)
        return order.mapIndexed { i, idx ->
            (suggestions.getOrNull(idx) ?: "") to RectF(padX + i * w, top, padX + (i + 1) * w, bottom)
        }
    }

    private fun stripCellAt(x: Float): Int {
        val w = (width - padX * 2) / 3f
        return ((x - padX) / w).toInt().coerceIn(0, 2)
    }

    /** The strip shows the toolbar when there is nothing to suggest, and always over a panel. */
    private val toolbarShown get() = suggestions.isEmpty() || layout.name in Layouts.PANELS

    private fun toolbarActions(): List<String> =
        listOf(if (layout.name in Layouts.PANELS) "back" else "menu", "clipboard", "convert", "settings", "voice")

    private fun toolbarCellAt(x: Float): Int {
        val w = (width - padX * 2) / TOOLBAR_CELLS
        return ((x - padX) / w).toInt().coerceIn(0, TOOLBAR_CELLS - 1)
    }

    private fun drawToolbar(c: Canvas) {
        val t = theme
        val actions = toolbarActions()
        val w = (width - padX * 2) / TOOLBAR_CELLS
        val top = padTop / 2
        val bottom = padTop + stripHeight - 2 * density
        val cy = (top + bottom) / 2
        val s = minOf(w, bottom - top) * 0.26f
        actions.forEachIndexed { i, action ->
            val cx = padX + w * (i + 0.5f)
            if (i == stripCell && stripPointer >= 0) {
                fill.color = t.keyPressed
                val r = (bottom - top) / 2
                c.drawCircle(cx, cy, r, fill)
            }
            stroke.color = t.strip
            stroke.strokeWidth = 1.8f * density
            fill.color = t.strip
            when (action) {
                "menu" -> {
                    val g = s * 0.42f
                    val rr = s * 0.18f
                    for (dx in listOf(-1, 1)) for (dy in listOf(-1, 1)) {
                        val x0 = cx + dx * g - s * 0.32f
                        val y0 = cy + dy * g - s * 0.32f
                        c.drawRoundRect(x0, y0, x0 + s * 0.64f, y0 + s * 0.64f, rr, rr, fill)
                    }
                }
                "back" -> {
                    c.drawLine(cx - s * 0.7f, cy - s * 0.7f, cx + s * 0.7f, cy + s * 0.7f, stroke)
                    c.drawLine(cx + s * 0.7f, cy - s * 0.7f, cx - s * 0.7f, cy + s * 0.7f, stroke)
                }
                "clipboard" -> {
                    c.drawRoundRect(cx - s * 0.7f, cy - s * 0.8f, cx + s * 0.7f, cy + s * 0.95f, s * 0.18f, s * 0.18f, stroke)
                    c.drawRoundRect(cx - s * 0.32f, cy - s * 1.0f, cx + s * 0.32f, cy - s * 0.62f, s * 0.12f, s * 0.12f, fill)
                    c.drawLine(cx - s * 0.36f, cy - s * 0.1f, cx + s * 0.36f, cy - s * 0.1f, stroke)
                    c.drawLine(cx - s * 0.36f, cy + s * 0.35f, cx + s * 0.2f, cy + s * 0.35f, stroke)
                }
                "convert" -> text(c, "oʻ→ö", cx, cy, 15 * sp, t.strip, true)
                "settings" -> {
                    c.drawCircle(cx, cy, s * 0.42f, stroke)
                    for (k in 0 until 8) {
                        val a = Math.PI * k / 4
                        val cos = Math.cos(a).toFloat()
                        val sin = Math.sin(a).toFloat()
                        c.drawLine(cx + cos * s * 0.62f, cy + sin * s * 0.62f, cx + cos * s * 0.92f, cy + sin * s * 0.92f, stroke)
                    }
                }
                "voice" -> {
                    c.drawRoundRect(cx - s * 0.3f, cy - s * 0.95f, cx + s * 0.3f, cy + s * 0.2f, s * 0.3f, s * 0.3f, fill)
                    c.drawArc(cx - s * 0.6f, cy - s * 0.55f, cx + s * 0.6f, cy + s * 0.45f, 0f, 180f, false, stroke)
                    c.drawLine(cx, cy + s * 0.45f, cx, cy + s * 0.9f, stroke)
                }
            }
        }
    }

    /** One-handed mode: switch side (top half of the gap) and back to full width (bottom half). */
    private fun drawGutter(c: Canvas) {
        if (oneHand == 0) return
        val t = theme
        text(c, "⇆", gutterSwitch.centerX(), gutterSwitch.centerY(), 24 * sp, t.text, false)
        text(c, "⤢", gutterOff.centerX(), gutterOff.centerY(), 24 * sp, t.text, false)
    }

    /** The key under (x, y), or the nearest one within 12dp. */
    private fun keyAt(x: Float, y: Float): Pair<Key, RectF>? {
        var best: Pair<Key, RectF>? = null
        var bestD = Float.MAX_VALUE
        for (kr in keys) {
            val r = kr.second
            val dx = maxOf(0f, r.left - x, x - r.right)
            val dy = maxOf(0f, r.top - y, y - r.bottom)
            val d = dx * dx + dy * dy
            if (d < bestD) {
                bestD = d
                best = kr
            }
        }
        val max = 12 * density
        return if (bestD < max * max) best else null
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val rows = layout.rows.sumOf { (keyHeight() * it.height).toDouble() }.toFloat()
        setMeasuredDimension(w, (padTop + stripHeight + rows + padBottom).toInt())
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        baseDirty = true
        computeKeys()
    }

    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        val bottom = if (Build.VERSION.SDK_INT >= 30) {
            insets.getInsets(WindowInsets.Type.navigationBars()).bottom
        } else {
            @Suppress("DEPRECATION")
            insets.systemWindowInsetBottom
        }
        if (bottom != navInset) {
            navInset = bottom
            requestLayout()
        }
        return insets
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        theme = KeyboardTheme(style())
        baseDirty = true
        requestLayout()
    }

    override fun onDetachedFromWindow() {
        cancelAll()
        super.onDetachedFromWindow()
    }

    // --- drawing -----------------------------------------------------------------------------

    private fun textSize(k: Key, r: RectF): Float = when (k.kind) {
        KeyKind.CHAR -> if (k.label.length <= 1) minOf(23 * sp, r.height() * 0.46f) else minOf(16 * sp, r.height() * 0.32f)
        KeyKind.NEW_LETTER -> minOf(22 * sp, r.height() * 0.52f)
        KeyKind.SPACE -> minOf(12 * sp, r.height() * 0.26f)
        else -> minOf(15 * sp, r.height() * 0.32f)
    }

    private fun text(c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int, bold: Boolean) {
        label.textSize = size
        label.color = color
        label.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        c.drawText(s, x, y - (label.ascent() + label.descent()) / 2, label)
    }

    /** A rounded glass pane: soft shadow, translucent fill, bright rim and a highlight on top. */
    private fun glass(c: Canvas, r: RectF, radius: Float, color: Int, shadow: Boolean) {
        val t = theme
        if (shadow && t.shadow != 0) {
            fill.color = t.shadow
            val off = 1.5f * density
            c.drawRoundRect(r.left, r.top + off, r.right, r.bottom + off, radius, radius, fill)
        }
        fill.color = color
        c.drawRoundRect(r, radius, radius, fill)
        stroke.color = t.edge
        stroke.strokeWidth = density
        c.drawRoundRect(r.left + density / 2, r.top + density / 2, r.right - density / 2, r.bottom - density / 2, radius, radius, stroke)
        stroke.color = t.highlight
        stroke.strokeWidth = 1.2f * density
        val y = r.top + 1.4f * density
        c.drawLine(r.left + radius, y, r.right - radius, y, stroke)
    }

    private fun drawStrip(c: Canvas) {
        val t = theme
        val cells = stripCells()
        cells.forEachIndexed { i, (word, r) ->
            if (i == stripCell && stripPointer >= 0 && word.isNotEmpty()) {
                fill.color = t.keyPressed
                c.drawRoundRect(r, 10 * density, 10 * density, fill)
            }
            if (word.isNotEmpty()) {
                val middle = i == 1
                // long words get a smaller font so they fit their third of the strip
                label.typeface = if (middle) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                label.textSize = 16 * sp
                val room = r.width() - 12 * density
                val w = label.measureText(word)
                val size = if (w > room) maxOf(10 * sp, 16 * sp * room / w) else 16 * sp
                text(c, word, r.centerX(), r.centerY(), size, t.strip, middle)
            }
            if (i > 0) {
                fill.color = t.separator
                val x = r.left
                c.drawRect(x - density / 2, r.top + r.height() * 0.25f, x + density / 2, r.bottom - r.height() * 0.25f, fill)
            }
        }
    }

    private fun drawTrail(c: Canvas) {
        val n = glidePath.size
        if (!gliding || n < 2) return
        val from = maxOf(0, n - 80)
        stroke.strokeWidth = 6 * density
        for (i in from + 1 until n) {
            val a = glidePath[i - 1]
            val b = glidePath[i]
            val age = (i - from).toFloat() / (n - from)
            stroke.color = (((0xCC * age).toInt() shl 24) or (KeyboardTheme.TRAIL and 0xFFFFFF))
            c.drawLine(a.x, a.y, b.x, b.y, stroke)
        }
    }

    /** One key: its glass and its label; [down] while a finger is on it. */
    private fun drawKey(c: Canvas, k: Key, rect: RectF, down: Boolean) {
        val t = theme
        val radius = if (k.kind in ROUND) minOf(rect.width(), rect.height()) / 2 else if (t.vivid) 12 * density else 9 * density
        val (normal, pressedColor) = when (k.kind) {
            KeyKind.CHAR, KeyKind.SPACE -> t.key to t.keyPressed
            KeyKind.NEW_LETTER -> t.newLetter to t.newLetterPressed
            KeyKind.ENTER -> KeyboardTheme.ACCENT to KeyboardTheme.ACCENT_PRESSED
            else -> t.func to t.funcPressed
        }
        // a pressed key gives a little, like a soft glass button
        val r = if (down) {
            val dx = rect.width() * 0.04f
            val dy = rect.height() * 0.05f
            pressedRect.set(rect.left + dx, rect.top + dy, rect.right - dx, rect.bottom - dy)
            pressedRect
        } else {
            rect
        }
        glass(c, r, radius, if (down) pressedColor else normal, !down)

        val color = if (k.kind == KeyKind.ENTER) 0xFFFFFFFF.toInt() else t.text
        val s = minOf(r.width(), r.height()) * 0.42f
        val cx = r.centerX()
        val cy = r.centerY()
        when (k.kind) {
            KeyKind.CHAR, KeyKind.NEW_LETTER -> {
                text(c, shiftText(k.label), cx, cy, textSize(k, r), color, k.kind == KeyKind.NEW_LETTER)
                val hint = k.alts.firstOrNull()
                if (k.kind == KeyKind.CHAR && hint != null && hint.isNotEmpty() && hint[0].isDigit()) {
                    text(c, hint, r.right - radius, r.top + 9 * density, 10 * sp, t.hint, false)
                }
                if (k.action == "emoji") drawSmiley(c, cx, r.top + r.height() * 0.24f, r.height() * 0.1f, t.hint)
            }
            KeyKind.SHIFT -> drawShift(c, cx, cy, s, color)
            KeyKind.BACKSPACE -> drawBackspace(c, cx, cy, s, color)
            KeyKind.ENTER -> drawEnter(c, cx, cy, s, color)
            KeyKind.SPACE -> if (layout.name == "numpad") {
                text(c, "␣", cx, cy, 22 * sp, color, false)
            } else {
                text(c, spaceLabel, cx, cy, textSize(k, r), t.hint, false)
            }
            KeyKind.GLOBE -> drawGlobe(c, cx, cy, s * 0.9f, color)
            KeyKind.NUMPAD -> drawNumpad(c, cx, cy, s, color)
            KeyKind.ACTION -> {
                if (k.action == "emoji:$emojiGroup" && layout.name == "emoji") {
                    fill.color = KeyboardTheme.ACCENT
                    val bw = r.width() * 0.3f
                    c.drawRoundRect(cx - bw, r.bottom - 4 * density, cx + bw, r.bottom - 1.5f * density, density, density, fill)
                }
                val pic = thumbs[k.action]
                if (pic != null) {
                    drawThumb(c, pic, r, radius)
                } else if (k.action.startsWith("img:")) {
                    text(c, "🖼", cx, cy, 22 * sp, color, false)
                } else {
                    label.textSize = 15 * sp
                    val room = r.width() - 16 * density
                    val w = label.measureText(k.label)
                    val size = if (w > room) maxOf(10 * sp, 15 * sp * room / w) else 15 * sp
                    text(c, k.label, cx, cy, size, color, false)
                }
            }
            else -> text(c, k.label, cx, cy, textSize(k, r), color, false)
        }
    }

    /** A picture filling the key, rounded; tall ones (screenshots) show their top. */
    private fun drawThumb(c: Canvas, pic: android.graphics.Bitmap, r: RectF, radius: Float) {
        val inset = 3 * density
        thumbRect.set(r.left + inset, r.top + inset, r.right - inset, r.bottom - inset)
        thumbPath.reset()
        thumbPath.addRoundRect(thumbRect, radius - inset / 2, radius - inset / 2, Path.Direction.CW)
        val scale = maxOf(thumbRect.width() / pic.width, thumbRect.height() / pic.height)
        val w = pic.width * scale
        val h = pic.height * scale
        val left = thumbRect.centerX() - w / 2
        val top = if (pic.height > pic.width * 1.3f) thumbRect.top else thumbRect.centerY() - h / 2
        thumbDst.set(left, top, left + w, top + h)
        c.save()
        c.clipPath(thumbPath)
        c.drawBitmap(pic, null, thumbDst, photoPaint)
        c.restore()
    }

    /** The background and every key at rest: the part that changes only with the layout. */
    private fun drawBase(c: Canvas) {
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)
        val pic = photo
        if (theme.style == 5 && pic != null) {
            // centre-crop the picture to the keyboard, then darken it a little for the letters
            val scale = maxOf(width.toFloat() / pic.width, height.toFloat() / pic.height)
            val w = pic.width * scale
            val h = pic.height * scale
            val dst = RectF((width - w) / 2, (height - h) / 2, (width + w) / 2, (height + h) / 2)
            c.drawBitmap(pic, null, dst, photoPaint)
            fill.color = 0x4D000000
            c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fill)
        }
        for ((k, rect) in keys) drawKey(c, k, rect, false)
    }

    override fun onDraw(c: Canvas) {
        val t = theme
        if (bgKey?.first != height || bgKey?.second !== t) {
            bgPaint.shader = LinearGradient(0f, 0f, 0f, height.toFloat(), t.backgroundTop, t.backgroundBottom, Shader.TileMode.CLAMP)
            bgKey = height to t
            baseDirty = true
        }
        if (keys.isEmpty()) computeKeys()

        // The keys at rest are recorded once and replayed by the GPU on every frame; a key press
        // only draws that key again. Without hardware drawing (tests) everything is drawn.
        if (Build.VERSION.SDK_INT >= 29 && c.isHardwareAccelerated) {
            val node = baseNode as RenderNode? ?: RenderNode("harfix-keys").also { baseNode = it }
            if (baseDirty || node.width != width || node.height != height) {
                node.setPosition(0, 0, width, height)
                val rc = node.beginRecording(width, height)
                try {
                    drawBase(rc)
                } finally {
                    node.endRecording()
                }
                baseDirty = false
            }
            c.drawRenderNode(node)
        } else {
            drawBase(c)
        }

        drawEmoji(c)

        if (!gliding) {
            val pad = 3 * density
            for (touch in touches.values) {
                val r = touch.rect
                // cover the key at rest (and its shadow), then draw it pressed
                c.drawRect(r.left - pad, r.top - pad, r.right + pad, r.bottom + pad, bgPaint)
                drawKey(c, touch.key, r, true)
            }
        }
        if (strip) {
            if (toolbarShown) drawToolbar(c) else if (chipShown) drawChip(c) else drawStrip(c)
        }
        drawGutter(c)

        if (showPreview) {
            for (touch in touches.values) {
                val k = touch.key
                if (touch.alts != null || touch.consumed || k.kind !in PREVIEW) continue
                val r = touch.rect
                val w = maxOf(r.width() * 1.25f, 44 * density)
                val h = r.height() * 1.25f
                val left = (r.centerX() - w / 2).coerceIn(0f, maxOf(0f, width - w))
                val bottom = r.top + 4 * density
                val box = RectF(left, maxOf(0f, bottom - h), left + w, bottom)
                val rr = 12 * density
                glass(c, box, rr, t.popup, true)
                text(c, shiftText(k.label), box.centerX(), box.centerY(), minOf(30 * sp, h * 0.55f), t.text, k.kind == KeyKind.NEW_LETTER)
            }
        }

        for (touch in touches.values) {
            val a = touch.alts ?: continue
            val rr = 12 * density
            glass(c, a.rect, rr, t.popup, true)
            a.items.forEachIndexed { i, item ->
                val at = a.slot(i)
                val cell = RectF(a.rect.left + at * a.cell, a.rect.top, a.rect.left + (at + 1) * a.cell, a.rect.bottom)
                if (i == a.selected) {
                    fill.color = KeyboardTheme.ACCENT
                    val inset = 3 * density
                    val cr = 8 * density
                    c.drawRoundRect(cell.left + inset, cell.top + inset, cell.right - inset, cell.bottom - inset, cr, cr, fill)
                }
                text(
                    c, item, cell.centerX(), cell.centerY(), minOf(22 * sp, cell.height() * 0.45f),
                    if (i == a.selected) 0xFFFFFFFF.toInt() else t.text, false,
                )
            }
        }
        drawTrail(c)
    }

    /** The little face on the comma key: a long press opens the emoji. */
    private fun drawSmiley(c: Canvas, cx: Float, cy: Float, r: Float, color: Int) {
        stroke.color = color
        stroke.strokeWidth = 1.2f * density
        c.drawCircle(cx, cy, r, stroke)
        fill.color = color
        c.drawCircle(cx - r * 0.38f, cy - r * 0.25f, r * 0.13f, fill)
        c.drawCircle(cx + r * 0.38f, cy - r * 0.25f, r * 0.13f, fill)
        c.drawArc(cx - r * 0.55f, cy - r * 0.45f, cx + r * 0.55f, cy + r * 0.6f, 20f, 140f, false, stroke)
    }

    private fun drawShift(c: Canvas, cx: Float, cy: Float, s: Float, color: Int) {
        val pts = listOf(0f to -0.95f, 0.85f to -0.05f, 0.4f to -0.05f, 0.4f to 0.6f, -0.4f to 0.6f, -0.4f to -0.05f, -0.85f to -0.05f)
        path.reset()
        pts.forEachIndexed { i, (x, y) ->
            if (i == 0) path.moveTo(cx + x * s, cy + y * s) else path.lineTo(cx + x * s, cy + y * s)
        }
        path.close()
        if (shift == Shift.OFF) {
            stroke.color = color
            stroke.strokeWidth = s * 0.14f
            c.drawPath(path, stroke)
        } else {
            fill.color = color
            c.drawPath(path, fill)
            if (shift == Shift.LOCKED) {
                c.drawRect(cx - 0.45f * s, cy + 0.78f * s, cx + 0.45f * s, cy + 0.95f * s, fill)
            }
        }
    }

    private fun drawBackspace(c: Canvas, cx: Float, cy: Float, s: Float, color: Int) {
        stroke.color = color
        stroke.strokeWidth = s * 0.14f
        path.reset()
        path.moveTo(cx - s, cy)
        path.lineTo(cx - 0.45f * s, cy - 0.68f * s)
        path.lineTo(cx + 0.95f * s, cy - 0.68f * s)
        path.lineTo(cx + 0.95f * s, cy + 0.68f * s)
        path.lineTo(cx - 0.45f * s, cy + 0.68f * s)
        path.close()
        c.drawPath(path, stroke)
        val x1 = cx + 0.05f * s
        val x2 = cx + 0.6f * s
        val y1 = cy - 0.3f * s
        val y2 = cy + 0.3f * s
        c.drawLine(x1, y1, x2, y2, stroke)
        c.drawLine(x2, y1, x1, y2, stroke)
    }

    private fun drawEnter(c: Canvas, cx: Float, cy: Float, s: Float, color: Int) {
        stroke.color = color
        stroke.strokeWidth = s * 0.14f
        path.reset()
        when (enterIcon) {
            EnterIcon.NEWLINE -> {
                val x = cx + 0.8f * s
                val y = cy + 0.15f * s
                path.moveTo(x, cy - 0.65f * s)
                path.lineTo(x, y)
                path.lineTo(cx - 0.75f * s, y)
                c.drawPath(path, stroke)
                c.drawLine(cx - 0.75f * s, y, cx - 0.35f * s, cy - 0.25f * s, stroke)
                c.drawLine(cx - 0.75f * s, y, cx - 0.35f * s, cy + 0.55f * s, stroke)
            }
            EnterIcon.SEARCH -> {
                val o = 0.15f * s
                c.drawCircle(cx - o, cy - o, 0.5f * s, stroke)
                c.drawLine(cx + 0.22f * s, cy + 0.22f * s, cx + 0.8f * s, cy + 0.8f * s, stroke)
            }
            EnterIcon.SEND -> {
                path.moveTo(cx - 0.8f * s, cy - 0.75f * s)
                path.lineTo(cx + 0.9f * s, cy)
                path.lineTo(cx - 0.8f * s, cy + 0.75f * s)
                path.lineTo(cx - 0.45f * s, cy)
                path.close()
                fill.color = color
                c.drawPath(path, fill)
            }
            EnterIcon.DONE -> {
                path.moveTo(cx - 0.75f * s, cy)
                path.lineTo(cx - 0.2f * s, cy + 0.55f * s)
                path.lineTo(cx + 0.8f * s, cy - 0.55f * s)
                c.drawPath(path, stroke)
            }
            EnterIcon.GO, EnterIcon.NEXT -> {
                val x = cx + 0.8f * s
                c.drawLine(cx - 0.8f * s, cy, x, cy, stroke)
                c.drawLine(x, cy, cx + 0.3f * s, cy - 0.5f * s, stroke)
                c.drawLine(x, cy, cx + 0.3f * s, cy + 0.5f * s, stroke)
            }
        }
    }

    /** A keypad: three rows of three dots and one under the middle. */
    private fun drawNumpad(c: Canvas, cx: Float, cy: Float, s: Float, color: Int) {
        fill.color = color
        val step = s * 0.48f
        val dot = s * 0.13f
        val top = cy - step * 1.5f
        for (row in 0..2) for (col in -1..1) c.drawCircle(cx + col * step, top + row * step, dot, fill)
        c.drawCircle(cx, top + 3 * step, dot, fill)
    }

    private fun drawGlobe(c: Canvas, cx: Float, cy: Float, s: Float, color: Int) {
        stroke.color = color
        stroke.strokeWidth = s * 0.11f
        val r = s * 0.9f
        c.drawCircle(cx, cy, r, stroke)
        val e = s * 0.4f
        c.drawOval(cx - e, cy - r, cx + e, cy + r, stroke)
        c.drawLine(cx - r, cy, cx + r, cy, stroke)
    }

    // --- touch -------------------------------------------------------------------------------

    private fun schedule(pointer: Int, delay: Long, r: Runnable) {
        timers.remove(pointer)?.let { handler.removeCallbacks(it) }
        timers[pointer] = r
        handler.postDelayed(r, delay)
    }

    private fun cancel(pointer: Int) {
        timers.remove(pointer)?.let { handler.removeCallbacks(it) }
    }

    private fun cancelAll() {
        for (r in timers.values) handler.removeCallbacks(r)
        timers.clear()
        touches.clear()
        glidePointer = -1
        gliding = false
        glidePath.clear()
    }

    /** Long press: alternative letters, or the keyboard picker on the space bar. */
    private fun armLongPress(pointer: Int, touch: Touch) {
        val k = touch.key
        if (k.kind == KeyKind.SPACE) {
            schedule(pointer, 500) {
                touch.consumed = true
                listener?.onSpaceLongPress()
            }
        } else if (k.kind == KeyKind.CHAR && k.action.isNotEmpty()) {
            schedule(pointer, 380) {
                touch.consumed = true
                listener?.onPress(KeyKind.CHAR)
                listener?.onAction(k.action)
            }
        } else if (k.kind == KeyKind.CHAR && k.alts.isNotEmpty()) {
            schedule(pointer, 380) { openAlts(touch) }
        }
    }

    private fun openAlts(touch: Touch) {
        val items = touch.key.alts.map { shiftText(it) }
        val r = touch.rect
        val cell = maxOf(r.width(), 34 * density)
        val total = items.size * cell
        // the first item opens right over the key, the rest run towards the middle of the keyboard
        val rightToLeft = items.size > 1 && r.centerX() > width / 2f
        val start = if (rightToLeft) r.centerX() + cell / 2 - total else r.centerX() - cell / 2
        val left = start.coerceIn(padX, maxOf(padX, width - padX - total))
        val top = maxOf(0f, r.top - keyHeight() - 4 * density)
        touch.alts = Alts(items, RectF(left, top, left + total, top + keyHeight()), cell, rightToLeft)
        listener?.onPress(KeyKind.CHAR)
        invalidate()
    }

    /** Releases a key: types its text or runs its action. */
    private fun fire(touch: Touch) {
        val k = touch.key
        when (k.kind) {
            KeyKind.CHAR, KeyKind.NEW_LETTER -> listener?.onText(shiftText(k.text))
            KeyKind.ACTION -> listener?.onAction(k.action)
            else -> listener?.onKey(k.kind)
        }
    }

    /** Holding an arrow of the editing panel moves the cursor again and again. */
    private val actionRepeat = object : Runnable {
        var pointer = 0
        var action = ""
        override fun run() {
            listener?.onAction(action)
            timers[pointer] = this
            handler.postDelayed(this, 60)
        }
    }

    private val backspaceRepeat = object : Runnable {
        var pointer = 0
        override fun run() {
            listener?.onKey(KeyKind.BACKSPACE)
            timers[pointer] = this
            handler.postDelayed(this, 50)
        }
    }

    private fun endGlide() {
        glidePointer = -1
        gliding = false
        glidePath.clear()
    }

    /** Glide starts once the finger has gone more than a key's width from where it landed. */
    private fun followGlide(e: MotionEvent, i: Int, t: Touch) {
        for (h in 0 until e.historySize) glidePath.add(Glide.P(e.getHistoricalX(i, h), e.getHistoricalY(i, h)))
        val x = e.getX(i)
        val y = e.getY(i)
        glidePath.add(Glide.P(x, y))
        if (!gliding) {
            val dx = x - downX
            val dy = y - downY
            val far = letterWidth * 1.2f
            if (dx * dx + dy * dy > far * far) {
                gliding = true
                cancel(glidePointer)
                t.consumed = true
                t.alts = null
            }
        }
        if (gliding) invalidate()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = e.actionIndex
                val id = e.getPointerId(i)
                if (gliding) return true // one word at a time
                if (glidePointer >= 0) glidePointer = -1 // a second finger: two-thumb typing, not glide
                // the suggestion strip
                if (strip && e.getY(i) < padTop + stripHeight - 2 * density && touches.isEmpty()) {
                    stripPointer = id
                    stripCell = if (toolbarShown) toolbarCellAt(e.getX(i)) else stripCellAt(e.getX(i))
                    listener?.onPress(KeyKind.CHAR)
                    invalidate()
                    return true
                }
                if (oneHand != 0 && touches.isEmpty()) {
                    val x = e.getX(i)
                    val y = e.getY(i)
                    val hit = when {
                        gutterSwitch.contains(x, y) -> "onehand:switch"
                        gutterOff.contains(x, y) -> "onehand:off"
                        else -> null
                    }
                    if (hit != null) {
                        listener?.onPress(KeyKind.CHAR)
                        listener?.onAction(hit)
                        return true
                    }
                }
                // the emoji grid: a tap types, a drag scrolls
                if (layout.name == "emoji" && emojiArea.contains(e.getX(i), e.getY(i))) {
                    if (emojiPointer < 0) {
                        emojiPointer = id
                        emojiDownY = e.getY(i)
                        emojiDownScroll = emojiScroll
                        emojiMoved = false
                        emojiPressed = emojiAt(e.getX(i), e.getY(i))
                        invalidate()
                    }
                    return true
                }
                // fast two-thumb typing: a new finger releases the keys still held
                for ((tid, t) in touches) {
                    if (!t.consumed && t.alts == null && t.key.kind in FIRE_ON_NEXT) {
                        cancel(tid)
                        fire(t)
                        t.consumed = true
                    }
                }
                val kr = keyAt(e.getX(i), e.getY(i)) ?: return true
                val touch = Touch(kr.first, kr.second)
                if (glideOn && touches.isEmpty() && kr.first.kind == KeyKind.CHAR && layout.name == "latin" && letterWidth > 0f) {
                    glidePointer = id
                    gliding = false
                    glidePath.clear()
                    downX = e.getX(i)
                    downY = e.getY(i)
                    glidePath.add(Glide.P(downX, downY))
                }
                touches[id] = touch
                listener?.onPress(touch.key.kind)
                when (touch.key.kind) {
                    KeyKind.SHIFT -> {
                        listener?.onKey(KeyKind.SHIFT)
                        touch.consumed = true
                    }
                    KeyKind.BACKSPACE -> {
                        listener?.onKey(KeyKind.BACKSPACE)
                        touch.consumed = true
                        backspaceRepeat.pointer = id
                        schedule(id, 400, backspaceRepeat)
                    }
                    KeyKind.ACTION -> if (touch.key.action in REPEAT) {
                        listener?.onAction(touch.key.action)
                        touch.consumed = true
                        actionRepeat.pointer = id
                        actionRepeat.action = touch.key.action
                        schedule(id, 400, actionRepeat)
                    }
                    else -> armLongPress(id, touch)
                }
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until e.pointerCount) {
                    val id = e.getPointerId(i)
                    if (id == stripPointer) {
                        val cell = if (toolbarShown) toolbarCellAt(e.getX(i)) else stripCellAt(e.getX(i))
                        if (cell != stripCell) {
                            stripCell = cell
                            invalidate()
                        }
                        continue
                    }
                    if (id == emojiPointer) {
                        val dy = e.getY(i) - emojiDownY
                        if (!emojiMoved && abs(dy) > 8 * density) {
                            emojiMoved = true
                            emojiPressed = -1
                        }
                        if (emojiMoved) {
                            emojiScroll = (emojiDownScroll - dy).coerceIn(0f, maxEmojiScroll())
                            updateEmojiGroup()
                            invalidate()
                        }
                        continue
                    }
                    val t = touches[id] ?: continue
                    if (id == glidePointer && t.alts == null) {
                        followGlide(e, i, t)
                        if (gliding) continue
                    }
                    val a = t.alts
                    if (a != null) {
                        a.selected = a.itemAt(e.getX(i))
                        invalidate()
                    } else if (!t.consumed && t.key.kind in SLIDE) {
                        val kr = keyAt(e.getX(i), e.getY(i)) ?: continue
                        if (kr.first != t.key && kr.first.kind in SLIDE) {
                            cancel(id)
                            t.key = kr.first
                            t.rect = kr.second
                            armLongPress(id, t)
                            invalidate()
                        }
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val i = e.actionIndex
                val id = e.getPointerId(i)
                if (id == stripPointer) {
                    stripPointer = -1
                    stripCell = -1
                    if (toolbarShown) {
                        val action = toolbarActions()[toolbarCellAt(e.getX(i))]
                        listener?.onAction(action)
                    } else if (chipShown) {
                        if (e.getX(i) <= chipRect().right + 12 * density) listener?.onSuggestion(suggestions[0])
                    } else {
                        val word = stripCells().getOrNull(stripCellAt(e.getX(i)))?.first.orEmpty()
                        if (word.isNotEmpty()) listener?.onSuggestion(word)
                    }
                    invalidate()
                    return true
                }
                if (id == emojiPointer) {
                    emojiPointer = -1
                    val hit = emojiPressed
                    emojiPressed = -1
                    if (!emojiMoved && hit >= 0) {
                        listener?.onPress(KeyKind.CHAR)
                        listener?.onEmoji(emojiCells[hit].first)
                    }
                    invalidate()
                    return true
                }
                cancel(id)
                val t = touches.remove(id)
                if (id == glidePointer) {
                    val path = ArrayList(glidePath)
                    val wasGliding = gliding
                    endGlide()
                    if (wasGliding) {
                        listener?.onGlide(path, letterCenters(), letterWidth)
                        invalidate()
                        return true
                    }
                }
                if (t != null) {
                    val a = t.alts
                    if (a != null) listener?.onText(a.items[a.selected])
                    else if (!t.consumed) fire(t)
                }
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> {
                emojiPointer = -1
                emojiPressed = -1
                cancelAll()
                endGlide()
                stripPointer = -1
                stripCell = -1
                invalidate()
            }
        }
        return true
    }

    companion object {
        private val FIRE_ON_NEXT = setOf(KeyKind.CHAR, KeyKind.NEW_LETTER, KeyKind.SPACE)
        private val SLIDE = setOf(KeyKind.CHAR, KeyKind.NEW_LETTER)
        private val PREVIEW = SLIDE
        private const val TOOLBAR_CELLS = 5
        /** Round keys, as on modern keyboards. */
        private val ROUND = setOf(KeyKind.ENTER, KeyKind.SYMBOLS, KeyKind.LETTERS)
        private val REPEAT = setOf("edit:left", "edit:right", "edit:up", "edit:down")
    }
}
