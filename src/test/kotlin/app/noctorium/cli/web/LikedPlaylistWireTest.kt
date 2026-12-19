package app.noctorium.cli.web

import app.noctorium.domain.Playlist
import app.noctorium.domain.ProviderType
import app.noctorium.web.wire
import kotlin.test.Test
import kotlin.test.assertEquals

/** Front-ends list liked songs from the wire's own mark, so every service's liked collection must carry it. */
class LikedPlaylistWireTest {
    private fun liked(provider: ProviderType, id: String) = Playlist(id = id, title = "x", provider = provider).wire().liked

    @Test
    fun `each service's liked songs are marked, and nothing else is`() {
        assertEquals(true, liked(ProviderType.YOUTUBE_MUSIC, "LM"))
        assertEquals(true, liked(ProviderType.YOUTUBE_MUSIC, "LL"))
        assertEquals(true, liked(ProviderType.SOUNDCLOUD, "likes"))
        assertEquals(true, liked(ProviderType.SPOTIFY, "liked-songs"))
        assertEquals(false, liked(ProviderType.YOUTUBE_MUSIC, "PL123"))
        assertEquals(false, liked(ProviderType.SOUNDCLOUD, "sets-1"))
    }
}
