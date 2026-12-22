package app.noctorium.cli.tui

import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Covers as real pictures: what is sent for one, read back; when it is sent, and when it is taken away. */
class GraphicsTest {
    private val sixel = Graphics(PictureProtocol.SIXEL, 10, 20)

    /** A picture with the many colours of a photograph. */
    private fun photo(side: Int) = Art.Pixels(side, IntArray(side * side) { i ->
        val x = i % side; val y = i / side
        fun wave(a: Double) = (127 + 120 * sin(a)).toInt()
        (wave(x / 17.0) shl 16) or (wave(y / 23.0) shl 8) or wave((x + y) / 31.0)
    })

    /** What a terminal makes of Sixel: the pixels drawn, -1 where none is. */
    private fun decode(text: String): Triple<Int, Int, IntArray> {
        val start = text.indexOf("\u001bP0;1;0q\"1;1;")
        assertTrue(start >= 0, "no Sixel in it")
        val body = text.substring(start + 13, text.indexOf("\u001b\\", start))
        val (w, h) = Regex("^(\\d+);(\\d+)").find(body)!!.destructured.let { (w, h) -> w.toInt() to h.toInt() }
        val pixels = IntArray(w * h) { -1 }
        val colours = HashMap<Int, Int>()
        var at = "$w;$h".length
        fun number(): Int { val from = at; while (at < body.length && body[at].isDigit()) at++; return body.substring(from, at).toInt() }
        var x = 0; var top = 0; var colour = 0; var run = 1
        while (at < body.length) {
            when (val c = body[at++]) {
                '#' -> {
                    colour = number()
                    if (body.getOrNull(at) == ';') {
                        val parts = List(4) { at++; number() }
                        colours[colour] = parts.drop(1).fold(0) { all, percent -> (all shl 8) or (percent * 255 + 50) / 100 }
                    }
                }
                '!' -> run = number()
                '$' -> x = 0
                '-' -> { x = 0; top += 6 }
                else -> {
                    repeat(run) {
                        for (bit in 0..5) if (c.code - 63 shr bit and 1 == 1) {
                            assertTrue(top + bit < h && x < w, "drawn outside the picture")
                            pixels[(top + bit) * w + x] = colours.getValue(colour)
                        }
                        x++
                    }
                    run = 1
                }
            }
        }
        return Triple(w, h, pixels)
    }

    private fun averageMiss(a: IntArray, b: IntArray) = a.indices.sumOf { i ->
        listOf(16, 8, 0).sumOf { abs((a[i] shr it and 0xFF) - (b[i] shr it and 0xFF)) }.toLong()
    } / (a.size * 3.0)

    @Test
    fun `a photograph as Sixel, read back, is the photograph`() {
        val pixels = photo(400)
        val (w, h, drawn) = decode(sixel.encode(Picture(pixels, 0, 0, 40, 20, false, 0), 1, atFoot = false))
        assertEquals(400 to 400, w to h)
        assertTrue(drawn.none { it == -1 }, "holes in it")
        // Dithered, a pixel is off by design; the picture seen from a little further off is not.
        val (near, far) = averageMiss(drawn, pixels.rgb) to averageMiss(Art.resample(drawn, 400, 400, 100, 100), pixels.at(100, 100))
        assertTrue(near < 12, "off by $near a pixel")
        assertTrue(far < 3, "off by $far overall")
    }

    @Test
    fun `few colours are kept as they are, and a round cover leaves its corners alone`() {
        val pixels = Art.Pixels(20, IntArray(400) { if (it % 20 < 10) 0xFF0000 else 0x0000FF })
        val (_, _, drawn) = decode(sixel.encode(Picture(pixels, 0, 0, 2, 1, true, 0), 1, atFoot = false))
        assertEquals(-1, drawn[0])
        assertEquals(0xFF0000, drawn[10 * 20 + 5])
        assertEquals(0x0000FF, drawn[10 * 20 + 15])
    }

    @Test
    fun `a picture at the foot of the screen does not reach past it`() {
        val text = sixel.encode(Picture(photo(80), 0, 0, 8, 4, false, 0), 1, atFoot = true)
        assertEquals(78, decode(text).second)
        assertFalse(text.removeSuffix("\u001b\\").endsWith("-"))
    }

    @Test
    fun `made smaller, a pixel is the average of all it covers`() {
        // One white pixel in nine, wherever it is: picking pixels would find it or miss it.
        for (white in 0..8) {
            val from = IntArray(9) { if (it == white) 0xFFFFFF else 0 }
            assertEquals(0x1C1C1C, Art.resample(from, 3, 3, 1, 1).single())
        }
        // Three into two: each takes one and a half.
        assertEquals(listOf(0x555555, 0xFFFFFF), Art.resample(intArrayOf(0, 0xFFFFFF, 0xFFFFFF), 3, 1, 2, 1).toList())
    }

    @Test
    fun `a video's still is asked for without its signature, which would make it WebP`() {
        assertEquals("https://i.ytimg.com/vi/abc/hq720.jpg", Art.asJpeg("https://i.ytimg.com/vi/abc/hq720.jpg?sqp=x&rs=y"))
    }

    @Test
    fun `four pixels to a character, in the two colours nearest to them`() {
        val white = 0xFFFFFF
        assertEquals(Triple("▚", white, 0).let { setOf(it, Triple("▞", 0, white)) }.contains(Art.quadrant(white, 0, 0, white, 0x222222)), true)
        assertEquals(null, Art.quadrant(null, null, null, null, 0))
        assertEquals(Triple("▗", white, 0x222222), Art.quadrant(null, null, null, white, 0x222222))
    }

    @Test
    fun `what the terminal answers says how it shows pictures`() {
        fun ask(answers: String) = Graphics.from(answers)?.let { Triple(it.protocol, it.cellWidth, it.cellHeight) }
        assertEquals(Triple(PictureProtocol.SIXEL, 10, 20), ask("\u001b[6;20;10t\u001b[?61;4;6;7;14;21;22;23;24;28;32;42c"))
        assertEquals(Triple(PictureProtocol.KITTY, 9, 19), ask("\u001b_Gi=31;OK\u001b\\\u001bP>|kitty(0.40)\u001b\\\u001b[6;19;9t\u001b[?62;c"))
        assertEquals(PictureProtocol.ITERM2, ask("\u001bP>|iTerm2 3.5.0\u001b\\\u001b[?64;1;2;4;6c")?.first)
        assertNull(ask("\u001b[?1;0c"), "a console without pictures")
        assertNull(ask("\u001b[?64;1;2c"))
        assertNull(ask(""), "no answer")
        assertTrue(Graphics.answered("\u001b[?1;0c"))
        assertFalse(Graphics.answered("\u001b[6;20;10t"))
    }

    // --- When it is sent ---

    private val art = Art {}.also { it.graphics = sixel }

    private fun canvas(change: (Canvas) -> Unit = {}): Canvas = Canvas(40, 12).also { canvas ->
        canvas.clear(0x101010, 0xEEEEEE)
        art.draw(canvas, cover, 2, 2, 8, 4, 0, 0)
        change(canvas)
    }

    private val cover = photo(80)
    private fun String.pictures() = split("\u001bP0;1;0q").size - 1

    @Test
    fun `a picture is sent once, and not again while the seek bar moves`() {
        val screen = Screen()
        val first = canvas()
        assertEquals(1, screen.frame(first, null, sixel).pictures())
        val second = canvas { it.write(20, 8, "0:01") }
        val sent = screen.frame(second, first, sixel)
        assertEquals(0, sent.pictures())
        assertTrue(sent.length < 100, "more than the seek bar was sent: ${sent.length}")
        screen.close()
    }

    @Test
    fun `under a menu it is the blocks it is made of, and comes back after`() {
        val screen = Screen()
        val first = canvas()
        screen.frame(first, null, sixel)
        val menu = canvas { it.fill(8, 3, 10, 4, 0x333333) }
        val covered = screen.frame(menu, first, sixel)
        assertEquals(0, covered.pictures())
        // Every cell it was in is written again: that is what takes a Sixel picture away.
        assertTrue("\u001b[3;3H" in covered, "the picture's corner was left there")
        assertEquals(1, screen.frame(canvas(), menu, sixel).pictures())
        screen.close()
    }

    @Test
    fun `kitty is told to take its picture away`() {
        val screen = Screen()
        val kitty = Graphics(PictureProtocol.KITTY, 10, 20)
        val first = canvas()
        val sent = screen.frame(first, null, kitty)
        assertNotNull(Regex("\u001b_Ga=T,f=100,q=2,C=1,i=1,p=1,c=8,r=4,").find(sent))
        val empty = Canvas(40, 12).also { it.clear(0x101010, 0xEEEEEE) }
        assertTrue("\u001b_Ga=d,d=I,i=1,q=2\u001b\\" in screen.frame(empty, first, kitty))
        screen.close()
    }

    @Test
    fun `without pictures the same frame is blocks`() {
        val screen = Screen()
        assertEquals(0, screen.frame(canvas(), null, null).pictures())
        art.graphics = null
        assertEquals(emptyList(), canvas().pictures)
        screen.close()
    }
}