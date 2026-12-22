package app.noctorium.cli.tui

import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.util.Base64
import javax.imageio.ImageIO

/** A cover on the screen, in cells. */
class Picture(val pixels: Art.Pixels, val x: Int, val y: Int, val w: Int, val h: Int, val round: Boolean, /** What shows round a round one. */ val behind: Rgb) {
    /** The very same picture in the very same place, which is there already. */
    fun same(other: Picture) = pixels === other.pixels && x == other.x && y == other.y && w == other.w && h == other.h && round == other.round && (!round || behind == other.behind)
}

/** The ways terminals take a real picture. */
enum class PictureProtocol { SIXEL, KITTY, ITERM2 }

/**
 * Real pictures, in the terminal that said it can show them: which way it takes them, and how many pixels a cell of it
 * is. Windows Terminal, foot and others take Sixel; kitty and Ghostty their own; iTerm2 and WezTerm iTerm2's.
 */
class Graphics(val protocol: PictureProtocol, val cellWidth: Int, val cellHeight: Int) {
    /**
     * What draws [picture] where the cursor is. [number] tells it from the others on the screen, for the one protocol
     * that keeps them apart. [atFoot] is a picture that reaches the last row, which must not push the screen up.
     */
    fun encode(picture: Picture, number: Int, atFoot: Boolean): String {
        val w = picture.w * cellWidth
        // Sixel draws in bands six high: one that went past the last row would scroll the whole screen.
        val h = (picture.h * cellHeight).let { if (protocol == PictureProtocol.SIXEL && atFoot) it / 6 * 6 else it }
        val rgb = picture.pixels.at(w, h)
        val outside = { index: Int ->
            val dx = (index % w + .5f) / w - .5f
            val dy = (index / w + .5f) / h - .5f
            picture.round && dx * dx + dy * dy > .25f
        }
        return when (protocol) {
            PictureProtocol.SIXEL -> Sixel.encode(rgb, w, h, outside)
            PictureProtocol.KITTY -> kitty(png(rgb, w, h, outside), picture, number)
            PictureProtocol.ITERM2 -> {
                val data = png(rgb, w, h, outside)
                "\u001b]1337;File=inline=1;size=${data.size};width=${picture.w};height=${picture.h};preserveAspectRatio=0;doNotMoveCursor=1:" +
                    Base64.getEncoder().encodeToString(data) + "\u0007"
            }
        }
    }

    /** What takes picture [number] away, where writing over it does not. */
    fun remove(number: Int): String = if (protocol == PictureProtocol.KITTY) "\u001b_Ga=d,d=I,i=$number,q=2\u001b\\" else ""

    private fun kitty(data: ByteArray, picture: Picture, number: Int): String = buildString {
        val pieces = Base64.getEncoder().encodeToString(data).chunked(4096)
        pieces.forEachIndexed { i, piece ->
            append("\u001b_G")
            if (i == 0) append("a=T,f=100,q=2,C=1,i=").append(number).append(",p=1,c=").append(picture.w).append(",r=").append(picture.h).append(',')
            append("m=").append(if (i < pieces.lastIndex) 1 else 0).append(';').append(piece).append("\u001b\\")
        }
    }

    private fun png(rgb: IntArray, w: Int, h: Int, outside: (Int) -> Boolean): ByteArray {
        val image = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
        image.setRGB(0, 0, w, h, IntArray(rgb.size) { if (outside(it)) 0 else rgb[it] or (0xFF shl 24) }, 0, w)
        return ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
    }

    companion object {
        /**
         * Asks the terminal what it can do: whether it knows kitty's pictures, its name, how large a cell is, and last
         * what every terminal answers, its device attributes, so that a terminal with nothing to say is not waited for.
         */
        const val QUESTIONS = "\u001b_Gi=31,s=1,v=1,a=q,t=d,f=24;AAAA\u001b\\" + "\u001b[>0q" + "\u001b[16t" + "\u001b[c"

        /** Whether [answers] has the answer to the last of [QUESTIONS] in it. */
        fun answered(answers: CharSequence): Boolean = ATTRIBUTES.containsMatchIn(answers)

        private val ATTRIBUTES = Regex("\u001b\\[\\?([0-9;]*)c")
        private val CELL = Regex("\u001b\\[6;(\\d+);(\\d+)t")
        private val NAME = Regex("\u001bP>\\|([^\u001b]*)")

        /** What the terminal's [answers] to [QUESTIONS] come to, or null for one that shows no pictures. */
        fun from(answers: CharSequence): Graphics? {
            val name = NAME.find(answers)?.groupValues?.get(1).orEmpty()
            val protocol = when {
                "\u001b_Gi=31;OK" in answers && !name.startsWith("WezTerm") -> PictureProtocol.KITTY
                name.startsWith("iTerm2") || name.startsWith("WezTerm") -> PictureProtocol.ITERM2
                ATTRIBUTES.find(answers)?.groupValues?.get(1)?.split(';')?.drop(1)?.contains("4") == true -> PictureProtocol.SIXEL
                else -> return null
            }
            // One that does not say how large a cell is gets the size Sixel was made for.
            val (height, width) = CELL.find(answers)?.destructured?.let { (h, w) -> h.toInt() to w.toInt() } ?: (20 to 10)
            return Graphics(protocol, width.coerceIn(4, 64), height.coerceIn(8, 128))
        }
    }
}

/** Pictures as Sixel: at most 256 colours of the picture's own, dithered, six rows of pixels to a line. */
internal object Sixel {
    private const val COLOURS = 256

    fun encode(rgb: IntArray, w: Int, h: Int, outside: (Int) -> Boolean = { false }): String {
        val palette = palette(rgb)
        val pixels = dither(rgb, w, h, palette)
        val out = StringBuilder(w * h / 2)
        // What is not drawn is left as it was: the corners round a round cover.
        out.append("\u001bP0;1;0q\"1;1;").append(w).append(';').append(h)
        palette.forEachIndexed { i, c ->
            fun percent(shift: Int) = ((c shr shift and 0xFF) * 100 + 127) / 255
            out.append('#').append(i).append(";2;").append(percent(16)).append(';').append(percent(8)).append(';').append(percent(0))
        }
        val bits = Array(palette.size) { ByteArray(w) }
        val used = BooleanArray(palette.size)
        for (top in 0 until h step 6) {
            for (y in top until minOf(top + 6, h)) for (x in 0 until w) {
                val at = y * w + x
                if (outside(at)) continue
                val c = pixels[at].toInt() and 0xFF
                used[c] = true
                bits[c][x] = (bits[c][x].toInt() or (1 shl (y - top))).toByte()
            }
            var first = true
            for (c in palette.indices) {
                if (!used[c]) continue
                if (!first) out.append('$')
                first = false
                out.append('#').append(c)
                val line = bits[c]
                val end = line.indexOfLast { it.toInt() != 0 }
                var x = 0
                while (x <= end) {
                    var run = 1
                    while (x + run <= end && line[x + run] == line[x]) run++
                    val sign = (63 + line[x]).toChar()
                    if (run > 3) out.append('!').append(run).append(sign) else repeat(run) { out.append(sign) }
                    x += run
                }
                line.fill(0)
                used[c] = false
            }
            out.append('-')
        }
        // The last line's end would be one line too many, and scroll a screen it is at the foot of.
        out.setLength(out.length - 1)
        return out.append("\u001b\\").toString()
    }

    /** The picture's own colours, or where it has too many the averages of [COLOURS] boxes of them, halved at the median. */
    private fun palette(rgb: IntArray): IntArray {
        val counts = HashMap<Int, Int>()
        for (c in rgb) counts.merge(c, 1, Int::plus)
        if (counts.size <= COLOURS) return counts.keys.toIntArray()
        // A photograph has more colours than can be told apart: to the nearest four of each channel is plenty to choose from.
        counts.clear()
        for (c in rgb) counts.merge(c and 0xFCFCFC or 0x020202, 1, Int::plus)
        class Box(val colours: List<Int>) {
            val count = colours.sumOf { counts.getValue(it) }
            val widest = listOf(16, 8, 0).map { shift -> shift to colours.maxOf { it shr shift and 0xFF } - colours.minOf { it shr shift and 0xFF } }.maxBy { it.second }
            val worth = widest.second.toLong() * count
        }
        val boxes = java.util.PriorityQueue<Box>(compareByDescending { it.worth }).apply { add(Box(counts.keys.toList())) }
        while (boxes.size < COLOURS) {
            val box = boxes.poll()
            if (box.colours.size < 2) { boxes.add(box); break }
            val sorted = box.colours.sortedBy { it shr box.widest.first and 0xFF }
            var seen = 0
            val half = sorted.indexOfFirst { seen += counts.getValue(it); seen * 2 >= box.count }.coerceIn(0, sorted.size - 2) + 1
            boxes.add(Box(sorted.subList(0, half)))
            boxes.add(Box(sorted.subList(half, sorted.size)))
        }
        return boxes.map { box ->
            fun mean(shift: Int) = (box.colours.sumOf { (it shr shift and 0xFF).toLong() * counts.getValue(it) } / box.count).toInt()
            (mean(16) shl 16) or (mean(8) shl 8) or mean(0)
        }.toIntArray()
    }

    /** Whether [palette] has every colour of [rgb], and so nothing to make up for. */
    private fun counted(rgb: IntArray, palette: IntArray): Boolean = palette.toHashSet().let { own -> rgb.all { it in own } }

    /** Each pixel's number in [palette], with what it misses by passed on to the ones beside and below it. */
    private fun dither(rgb: IntArray, w: Int, h: Int, palette: IntArray): ByteArray {
        val out = ByteArray(rgb.size)
        val nearest = HashMap<Int, Int>()
        fun nearest(c: Int) = nearest.getOrPut(c) { palette.indices.minBy { distance(palette[it], c) } }
        if (counted(rgb, palette)) { for (i in rgb.indices) out[i] = nearest(rgb[i]).toByte(); return out }
        var now = FloatArray((w + 2) * 3)
        var next = FloatArray((w + 2) * 3)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val at = (x + 1) * 3
                val c = rgb[y * w + x]
                val r = ((c shr 16 and 0xFF) + now[at]).coerceIn(0f, 255f)
                val g = ((c shr 8 and 0xFF) + now[at + 1]).coerceIn(0f, 255f)
                val b = ((c and 0xFF) + now[at + 2]).coerceIn(0f, 255f)
                // Looked up by the colour to the nearest four, so that a photograph asks a few thousand times and not a million.
                val chosen = nearest((r.toInt() and 0xFC or 2 shl 16) or (g.toInt() and 0xFC or 2 shl 8) or (b.toInt() and 0xFC or 2))
                out[y * w + x] = chosen.toByte()
                val got = palette[chosen]
                val miss = floatArrayOf(r - (got shr 16 and 0xFF), g - (got shr 8 and 0xFF), b - (got and 0xFF))
                for (i in 0..2) {
                    now[at + 3 + i] += miss[i] * 7 / 16
                    next[at - 3 + i] += miss[i] * 3 / 16
                    next[at + i] += miss[i] * 5 / 16
                    next[at + 3 + i] += miss[i] / 16
                }
            }
            now = next.also { next = now }
            next.fill(0f)
        }
        return out
    }
}