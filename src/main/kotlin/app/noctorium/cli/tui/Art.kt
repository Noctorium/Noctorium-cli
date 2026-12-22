package app.noctorium.cli.tui

import app.noctorium.domain.artworkAt
import app.noctorium.domain.artworkBucket
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO

/**
 * Covers, drawn in the terminal: as real pictures where it can show them (see [Graphics]), and in blocks where not.
 *
 * The blocks are always drawn, and [Canvas.picture] notes where the picture goes over them. So a cover half under a
 * menu, which no terminal can cut a picture to, is simply its blocks for as long.
 *
 * A cover is asked for at about the size it is drawn, from the services that make any size, and kept no larger than
 * [LARGEST]. Asking for a JPEG matters, because YouTube Music's image server answers in WebP otherwise and ImageIO
 * cannot read that.
 */
class Art(private val changed: () -> Unit) {
    private val client = OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS).build()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val loading = ConcurrentHashMap.newKeySet<String>()
    private val failed = ConcurrentHashMap.newKeySet<String>()

    /** By address and size, the one used longest ago first, which is the one let go when there are too many. */
    private val images = LinkedHashMap<String, Pixels>(64, .75f, true)

    /** How this terminal shows real pictures, or null where it cannot or they are not wanted. */
    @Volatile
    var graphics: Graphics? = null

    /** Four pixels to a cell where there are no pictures, or the two of old. */
    @Volatile
    var quadrants = true

    /** A square picture, row by row. */
    class Pixels(val side: Int, val rgb: IntArray) {
        /** The colour that carries the cover: the average of its more vivid pixels. */
        val accent: Rgb by lazy {
            var r = 0L; var g = 0L; var b = 0L; var n = 0L
            for (c in rgb) {
                val cr = c shr 16 and 0xFF; val cg = c shr 8 and 0xFF; val cb = c and 0xFF
                val max = maxOf(cr, cg, cb); val min = minOf(cr, cg, cb)
                if (max < 50 || max - min < 40) continue
                r += cr; g += cg; b += cb; n++
            }
            if (n == 0L) 0xB47CFF else ((r / n).toInt() shl 16) or ((g / n).toInt() shl 8) or (b / n).toInt()
        }

        private var scaled: Triple<Int, Int, IntArray>? = null

        /** This picture at [w] by [h], kept until another size is asked for: it is drawn several times a second. */
        @Synchronized
        fun at(w: Int, h: Int): IntArray {
            scaled?.let { (sw, sh, pixels) -> if (sw == w && sh == h) return pixels }
            return resample(rgb, side, side, w, h).also { scaled = Triple(w, h, it) }
        }
    }

    /**
     * The cover at [url], [cells] columns wide, if it has arrived; asks for it if not, and calls back when it does.
     * Until then, the same cover at another size where there is one.
     */
    fun get(url: String?, cells: Int = 8): Pixels? {
        val address = url?.takeIf(String::isNotBlank) ?: return null
        val px = artworkBucket(cells * (graphics?.cellWidth ?: 2)).coerceIn(64, LARGEST)
        val key = "$px $address"
        synchronized(images) {
            images[key]?.let { return it }
            if (key !in failed && loading.add(key)) load(key, address, px)
            return SIZES.firstNotNullOfOrNull { images["$it $address"] }
        }
    }

    private fun load(key: String, address: String, px: Int) = scope.launch {
        val sized = artworkAt(address, px)
        val pixels = runCatching { fetch(sized, px) }.getOrNull()
            // A size the service turned out not to have is not a reason for no cover; and every video has this still.
            ?: (if (sized != address) runCatching { fetch(address, px) }.getOrNull() else null)
            ?: STILL.find(address)?.let { runCatching { fetch(it.value + "mqdefault.jpg", px) }.getOrNull() }
        if (pixels != null) {
            synchronized(images) {
                images[key] = pixels
                val oldest = images.values.iterator()
                var kept = images.values.sumOf { it.rgb.size }
                while (kept > KEPT_PIXELS && images.size > 1) { kept -= oldest.next().rgb.size; oldest.remove() }
            }
            changed()
        } else {
            failed += key
        }
        loading -= key
    }

    private fun fetch(url: String, px: Int): Pixels? {
        val request = Request.Builder().url(asJpeg(url)).header("Accept", "image/jpeg,image/png;q=0.9,*/*;q=0.1").build()
        val bytes = client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            response.body?.bytes()
        } ?: return null
        val image = ImageIO.read(ByteArrayInputStream(bytes)) ?: return null
        return square(image, px)
    }

    /**
     * Draws [pixels] as a square [w] cells wide at [x], [y]; [h] is that many rows, each as tall as two cells are wide.
     * With nothing to draw yet, a soft square in [placeholder] with a note in the middle stands in.
     */
    fun draw(canvas: Canvas, pixels: Pixels?, x: Int, y: Int, w: Int, h: Int, placeholder: Rgb, mark: Rgb, round: Boolean = false) {
        if (w <= 0 || h <= 0) return
        val corner = canvas.background(x, y)
        val across = if (quadrants && pixels != null) 2 else 1
        val columns = w * across
        val rows = h * 2
        val drawn = pixels?.at(columns, rows)
        fun sample(column: Int, row: Int): Rgb? {
            if (round) {
                val dx = (column + .5f) / columns - .5f
                val dy = (row + .5f) / rows - .5f
                if (dx * dx + dy * dy > .25f) return null
            }
            return if (drawn == null) placeholder else drawn[row * columns + column]
        }
        for (row in 0 until h) for (column in 0 until w) {
            val behind = canvas.background(x + column, y + row)
            if (across == 2) {
                quadrant(
                    sample(column * 2, row * 2), sample(column * 2 + 1, row * 2),
                    sample(column * 2, row * 2 + 1), sample(column * 2 + 1, row * 2 + 1),
                    behind,
                )?.let { (glyph, foreground, background) -> canvas.set(x + column, y + row, glyph, foreground, background) }
                continue
            }
            val top = sample(column, row * 2)
            val bottom = sample(column, row * 2 + 1)
            if (top == null && bottom == null) continue
            if (top == null) canvas.set(x + column, y + row, "▄", bottom!!, behind)
            else canvas.set(x + column, y + row, "▀", top, bottom ?: behind)
        }
        if (pixels == null && w >= 3 && h >= 1) canvas.write(x + (w - 1) / 2, y + (h - 1) / 2, "♪", mark, placeholder)
        if (pixels != null && graphics != null) canvas.picture(Picture(pixels, x, y, w, h, round, corner))
    }

    companion object {
        /** The largest a cover is kept at: a terminal's cover is some 40 cells of 10 pixels. */
        private const val LARGEST = 512
        private val SIZES = listOf(512, 256, 128, 64)
        private val STILL = Regex("^https?://[^/]*ytimg\\.com/vi/[^/]+/")

        /** What is kept, in pixels: a dozen large covers and a few hundred small ones, 24 MB. */
        private const val KEPT_PIXELS = 6_000_000

        /** The quadrant blocks, by which of the four corners are drawn: 1 top left, 2 top right, 4 and 8 below them. */
        private val QUADRANTS = " ▘▝▀▖▌▞▛▗▚▐▜▄▙▟█".map(Char::toString)

        /**
         * The block and the two colours that come nearest to four pixels, or null for a cell the picture is not in.
         * A null pixel is outside a round cover, and [behind] is what shows there.
         */
        internal fun quadrant(a: Rgb?, b: Rgb?, c: Rgb?, d: Rgb?, behind: Rgb): Triple<String, Rgb, Rgb>? {
            val pixels = arrayOf(a, b, c, d)
            val inside = (0..3).filter { pixels[it] != null }
            if (inside.isEmpty()) return null
            fun mean(which: List<Int>): Rgb {
                var r = 0; var g = 0; var bl = 0
                for (i in which) { val p = pixels[i]!!; r += p shr 16 and 0xFF; g += p shr 8 and 0xFF; bl += p and 0xFF }
                return (r / which.size shl 16) or (g / which.size shl 8) or bl / which.size
            }
            if (inside.size < 4) return Triple(QUADRANTS[inside.sumOf { 1 shl it }], mean(inside), behind)
            fun error(which: List<Int>, to: Rgb) = which.sumOf { distance(pixels[it]!!, to) }
            var best: Triple<String, Rgb, Rgb>? = null
            var least = Int.MAX_VALUE
            // Eight ways to part four pixels in two; the other eight are these with the colours the other way round.
            for (mask in 8..15) {
                val (on, off) = (0..3).partition { mask shr it and 1 == 1 }
                val foreground = mean(on)
                val background = if (off.isEmpty()) foreground else mean(off)
                val e = error(on, foreground) + error(off, background)
                if (e < least) { least = e; best = Triple(QUADRANTS[mask], foreground, background) }
            }
            return best
        }

        /** Covers are square and thumbnails often are not: the middle square, at most [side] across. */
        internal fun square(image: BufferedImage, side: Int): Pixels {
            val crop = minOf(image.width, image.height)
            val rgb = image.getRGB((image.width - crop) / 2, (image.height - crop) / 2, crop, crop, null, 0, crop)
            for (i in rgb.indices) rgb[i] = rgb[i] and 0xFFFFFF
            return if (crop <= side) Pixels(crop, rgb) else Pixels(side, resample(rgb, crop, crop, side, side))
        }

        /**
         * [from], [w] by [h], at [toW] by [toH]. Made smaller, each new pixel is the average of exactly what it covers,
         * parts of pixels included, which is what keeps a small cover sharp; made larger, it blends between them.
         */
        internal fun resample(from: IntArray, w: Int, h: Int, toW: Int, toH: Int): IntArray {
            if (w == toW && h == toH) return from
            val (startX, weightX) = weights(w, toW)
            val (startY, weightY) = weights(h, toH)
            // Across first, then down.
            val across = FloatArray(toW * h * 3)
            for (y in 0 until h) for (x in 0 until toW) {
                var r = 0f; var g = 0f; var b = 0f
                weightX[x].forEachIndexed { i, weight ->
                    val c = from[y * w + startX[x] + i]
                    r += (c shr 16 and 0xFF) * weight; g += (c shr 8 and 0xFF) * weight; b += (c and 0xFF) * weight
                }
                val at = (y * toW + x) * 3
                across[at] = r; across[at + 1] = g; across[at + 2] = b
            }
            return IntArray(toW * toH) { index ->
                val x = index % toW
                val y = index / toW
                var r = 0f; var g = 0f; var b = 0f
                weightY[y].forEachIndexed { i, weight ->
                    val at = ((startY[y] + i) * toW + x) * 3
                    r += across[at] * weight; g += across[at + 1] * weight; b += across[at + 2] * weight
                }
                fun whole(v: Float) = (v + .5f).toInt().coerceIn(0, 255)
                (whole(r) shl 16) or (whole(g) shl 8) or whole(b)
            }
        }

        /** For each of [to] pixels: the first of [from] it takes from, and how much of that one and the next ones. */
        private fun weights(from: Int, to: Int): Pair<IntArray, Array<FloatArray>> {
            val starts = IntArray(to)
            val scale = from.toDouble() / to
            val weights = Array(to) { i ->
                if (scale > 1) {
                    val left = i * scale
                    val right = minOf((i + 1) * scale, from.toDouble())
                    starts[i] = left.toInt()
                    val last = minOf(kotlin.math.ceil(right).toInt(), from) - 1
                    FloatArray(last - starts[i] + 1) { n ->
                        val at = starts[i] + n
                        ((minOf(right, at + 1.0) - maxOf(left, at.toDouble())) / (right - left)).toFloat()
                    }
                } else {
                    val centre = ((i + .5) * scale - .5).coerceIn(0.0, from - 1.0)
                    starts[i] = centre.toInt()
                    val part = (centre - starts[i]).toFloat()
                    if (part == 0f) floatArrayOf(1f) else floatArrayOf(1 - part, part)
                }
            }
            return starts to weights
        }

        /**
         * The address that answers in JPEG. YouTube Music's image server picks the format from the end of it: -rj means
         * JPEG. YouTube's sends WebP for a still with a signature after it, whatever its name says, and JPEG without.
         */
        fun asJpeg(url: String): String {
            if ("ytimg.com/vi/" in url) return url.substringBefore('?')
            if ("googleusercontent.com" !in url && "ggpht.com" !in url) return url
            val sizeAt = url.lastIndexOf('=')
            if (sizeAt < 0) return "$url=w226-h226-l90-rj"
            val options = url.substring(sizeAt + 1).split('-').filterNot { it == "rw" || it == "rj" || it == "rp" }
            return url.substring(0, sizeAt + 1) + (options + "rj").joinToString("-")
        }
    }
}

/** How far apart two colours are, squared. */
internal fun distance(a: Rgb, b: Rgb): Int {
    val r = (a shr 16 and 0xFF) - (b shr 16 and 0xFF)
    val g = (a shr 8 and 0xFF) - (b shr 8 and 0xFF)
    val bl = (a and 0xFF) - (b and 0xFF)
    return r * r + g * g + bl * bl
}