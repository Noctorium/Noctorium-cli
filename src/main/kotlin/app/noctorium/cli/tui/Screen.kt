package app.noctorium.cli.tui

import org.jline.terminal.Terminal
import org.jline.terminal.TerminalBuilder
import org.jline.utils.NonBlockingReader
import java.io.PrintWriter
import java.nio.charset.StandardCharsets

/**
 * The terminal itself: taken over on [open], handed back exactly as it was found on [close].
 *
 * Drawing goes through [draw], which compares the new frame with the last one and sends only the cells that
 * changed. A terminal redrawn in full several times a second flickers, and over ssh it is a lot of bytes for
 * a seek bar that moved one cell. Colours are sent as 24-bit where the terminal says it can show them, which
 * is nearly all of them now, and folded into the 256-colour palette where it does not.
 */
class Screen : AutoCloseable {
    private val terminal: Terminal = TerminalBuilder.builder()
        .system(true)
        .encoding(StandardCharsets.UTF_8)
        .jni(true)
        .build()
    private val writer: PrintWriter = terminal.writer()
    private val reader: NonBlockingReader = terminal.reader()
    private var saved: org.jline.terminal.Attributes? = null
    private var last: Canvas? = null
    private val decoder = KeyDecoder()

    /** How this terminal shows pictures, or null where it does not: asked when it is taken over. */
    var graphics: Graphics? = null
        private set

    /** The pictures on the terminal now, each by the number it was sent with. */
    private var shown = emptyMap<Picture, Int>()
    private var numbers = 0
    private val queued = ArrayDeque<Input>()

    @Volatile
    var resized = false
        private set

    val trueColour: Boolean = run {
        val colourTerm = System.getenv("COLORTERM").orEmpty().lowercase()
        "truecolor" in colourTerm || "24bit" in colourTerm ||
            System.getProperty("os.name").startsWith("Windows", ignoreCase = true) ||
            System.getenv("TERM_PROGRAM") in setOf("iTerm.app", "WezTerm", "vscode", "ghostty") ||
            System.getenv("WT_SESSION") != null || System.getenv("KITTY_WINDOW_ID") != null
    }

    val width: Int get() = terminal.width.takeIf { it > 0 } ?: 100
    val height: Int get() = terminal.height.takeIf { it > 0 } ?: 30

    /** Whether there is a terminal to draw on at all, rather than a pipe. */
    val interactive: Boolean get() = terminal.type != Terminal.TYPE_DUMB && terminal.type != Terminal.TYPE_DUMB_COLOR

    fun open() {
        saved = terminal.enterRawMode()
        terminal.handle(Terminal.Signal.WINCH) { resized = true; last = null }
        terminal.handle(Terminal.Signal.INT) { queued.addLast(Input.Text("^c")) }
        runCatching { terminal.trackMouse(Terminal.MouseTracking.Normal) }
        // Alternate screen, hidden cursor, wheel and clicks reported, in the SGR form where it is understood.
        raw("\u001b[?1049h\u001b[?25l\u001b[?1000h\u001b[?1006h\u001b[2J")
        flush()
        graphics = runCatching(::askForGraphics).getOrNull()
    }

    /** Asks the terminal whether it shows pictures. Every terminal answers the last question, and one that does not is given up on. */
    private fun askForGraphics(): Graphics? {
        if (!interactive) return null
        raw(Graphics.QUESTIONS)
        flush()
        val answers = StringBuilder()
        val until = System.currentTimeMillis() + ANSWER_MS
        while (!Graphics.answered(answers)) {
            val left = until - System.currentTimeMillis()
            if (left <= 0) break
            val c = reader.read(left)
            if (c >= 0) answers.append(c.toChar()) else if (c != NonBlockingReader.READ_EXPIRED) break
        }
        return Graphics.from(answers)
    }

    override fun close() {
        runCatching { terminal.trackMouse(Terminal.MouseTracking.Off) }
        raw("\u001b[?1006l\u001b[?1000l\u001b[0m\u001b[?25h\u001b[?1049l")
        flush()
        saved?.let { terminal.setAttributes(it) }
        terminal.close()
    }

    fun raw(value: String) {
        writer.write(value)
    }

    fun flush() = writer.flush()

    /**
     * The next input, waiting at most [timeoutMs]. A lone Escape is given 40 ms to turn out to be the start
     * of an arrow key before it is believed.
     */
    fun read(timeoutMs: Long): Input? {
        queued.removeFirstOrNull()?.let { return it }
        if (resized) {
            resized = false
            return Input.Resize
        }
        var wait = timeoutMs.coerceAtLeast(1)
        while (true) {
            val c = reader.read(if (decoder.inSequence) 40 else wait)
            if (c == NonBlockingReader.READ_EXPIRED) {
                if (decoder.inSequence) return decoder.flushEscape()
                return null
            }
            if (c < 0) return null
            val codePoint = if (Character.isHighSurrogate(c.toChar())) {
                val low = reader.read(10)
                if (low >= 0) Character.toCodePoint(c.toChar(), low.toChar()) else c
            } else c
            decoder.feed(codePoint)?.let { return it }
            wait = 40
        }
    }

    /** Sends [canvas] to the terminal, cell by cell where it differs from what is already there. */
    fun draw(canvas: Canvas) {
        val previous = last?.takeIf { it.width == canvas.width && it.height == canvas.height }
        writer.write(frame(canvas, previous))
        writer.flush()
        last = canvas
    }

    /**
     * What turns [previous], on the terminal now, into [canvas]. A picture is sent once, and stays for as long as it is
     * the same one in the same place: sending it again with every move of the seek bar would make it flicker. The cells
     * under one are left alone, and written again once it is gone, which is what takes it away.
     */
    internal fun frame(canvas: Canvas, previous: Canvas?, graphics: Graphics? = this.graphics): String {
        val out = StringBuilder(canvas.width * canvas.height / 2)
        if (previous == null) {
            out.append("\u001b[0m\u001b[2J")
            shown.values.forEach { out.append(graphics?.remove(it).orEmpty()) }
            shown = emptyMap()
        }
        val before = shown
        val now = LinkedHashMap<Picture, Int>()
        val fresh = mutableListOf<Picture>()
        if (graphics != null) for (picture in canvas.whole()) {
            val there = before.entries.firstOrNull { it.key.same(picture) }
            if (there != null) now[there.key] = there.value else { now[picture] = ++numbers; fresh += picture }
        }
        before.filterKeys { it !in now }.values.forEach { out.append(graphics?.remove(it).orEmpty()) }
        // The picture over each cell, now and before.
        fun cover(pictures: Set<Picture>) = arrayOfNulls<Picture>(canvas.width * canvas.height).also { cells ->
            for (picture in pictures) for (y in picture.y until picture.y + picture.h) cells.fill(picture, y * canvas.width + picture.x, y * canvas.width + picture.x + picture.w)
        }
        val over = if (now.isEmpty()) null else cover(now.keys)
        val under = if (before.isEmpty()) null else cover(before.keys)
        var lastFg = Int.MIN_VALUE
        var lastBg = Int.MIN_VALUE
        var lastStyle = -1
        var cursorX = -1
        var cursorY = -1
        for (y in 0 until canvas.height) {
            for (x in 0 until canvas.width) {
                val i = y * canvas.width + x
                val picture = over?.get(i)
                // Under a new picture the cell is emptied first; under one that is there already it is left alone.
                if (picture != null && under?.get(i) === picture) continue
                val t = if (picture != null) " " else canvas.text[i] ?: " "
                if (t.isEmpty()) continue
                if (previous != null && picture == null && under?.get(i) == null &&
                    previous.text[i] == canvas.text[i] && previous.fg[i] == canvas.fg[i] &&
                    previous.bg[i] == canvas.bg[i] && previous.style[i] == canvas.style[i] &&
                    // A wide character two cells on may have been replaced by narrow ones: redraw its tail.
                    !(x + 1 < canvas.width && previous.text[i + 1] != canvas.text[i + 1] && canvas.text[i + 1] == "")
                ) continue
                if (cursorX != x || cursorY != y) out.append("\u001b[").append(y + 1).append(';').append(x + 1).append('H')
                val f = canvas.fg[i]
                val b = picture?.behind ?: canvas.bg[i]
                val s = if (picture != null) 0 else canvas.style[i]
                if (f != lastFg || b != lastBg || s != lastStyle) {
                    out.append("\u001b[0")
                    if (s and BOLD != 0) out.append(";1")
                    if (s and DIM != 0) out.append(";2")
                    if (s and ITALIC != 0) out.append(";3")
                    if (s and UNDERLINE != 0) out.append(";4")
                    colour(out, f, foreground = true)
                    colour(out, b, foreground = false)
                    out.append('m')
                    lastFg = f; lastBg = b; lastStyle = s
                }
                out.append(t)
                val w = if (x + 1 < canvas.width && canvas.text[i + 1] == "") 2 else 1
                cursorX = x + w
                cursorY = y
            }
        }
        out.append("\u001b[0m")
        for (picture in fresh) {
            out.append("\u001b[").append(picture.y + 1).append(';').append(picture.x + 1).append('H')
            out.append(graphics!!.encode(picture, now.getValue(picture), atFoot = picture.y + picture.h >= canvas.height))
        }
        shown = now
        return out.toString()
    }

    /** Forgets what is on the terminal, so the next frame is sent whole: after something else wrote to it. */
    fun invalidate() {
        last = null
    }

    private fun colour(out: StringBuilder, c: Rgb, foreground: Boolean) {
        if (c == DEFAULT) {
            out.append(if (foreground) ";39" else ";49")
            return
        }
        val r = c shr 16 and 0xFF
        val g = c shr 8 and 0xFF
        val b = c and 0xFF
        if (trueColour) {
            out.append(if (foreground) ";38;2;" else ";48;2;").append(r).append(';').append(g).append(';').append(b)
        } else {
            out.append(if (foreground) ";38;5;" else ";48;5;").append(xterm256(r, g, b))
        }
    }

    companion object {
        /** How long the terminal has to say what it can show; over ssh the answer takes a moment. */
        private const val ANSWER_MS = 700L

        /** The levels each channel of xterm's 6x6x6 cube is at. */
        private val CUBE = intArrayOf(0, 95, 135, 175, 215, 255)

        /**
         * The nearest of the 256-colour palette's own to [r], [g], [b]: the closest colour of the cube or the
         * closest of the greys, whichever is nearer. The greys used to be kept for colours whose channels were
         * all within a few steps of each other, and a colour just outside that -- XP's beige -- went to the cube,
         * whose nearest to it is pink.
         */
        fun xterm256(r: Int, g: Int, b: Int): Int {
            fun nearest(v: Int) = CUBE.indices.minBy { kotlin.math.abs(CUBE[it] - v) }
            fun distance(x: Int, y: Int, z: Int) = (x - r) * (x - r) + (y - g) * (y - g) + (z - b) * (z - b)
            val cr = nearest(r)
            val cg = nearest(g)
            val cb = nearest(b)
            // The 24 greys run from 8 to 238 in steps of ten.
            val grey = (((r + g + b) / 3 - 3) / 10).coerceIn(0, 23)
            val level = 8 + 10 * grey
            return if (distance(level, level, level) < distance(CUBE[cr], CUBE[cg], CUBE[cb])) 232 + grey
            else 16 + 36 * cr + 6 * cg + cb
        }
    }
}
