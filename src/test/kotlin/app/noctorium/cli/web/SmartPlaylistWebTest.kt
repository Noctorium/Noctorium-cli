package app.noctorium.cli.web

import app.noctorium.web.*
import app.noctorium.cli.CliWebHost

import app.noctorium.cli.BandcampStandIn
import app.noctorium.cli.BandcampStandIn.waitFor
import app.noctorium.cli.CliParts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** A smart playlist made and changed from the page, and the songs it chose sent back with it. */
class SmartPlaylistWebTest {
    private val parts = CliParts()
    private val engine = SwitchingEngine(BandcampStandIn.Silent(), BrowserEngine(parts.backend) { null }, Output.COMPUTER)
    private val state = BandcampStandIn.state(parts, engine)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val commands = WebCommands(state, engine, scope) {}
    private val wire = Wire(state, engine)
    private val song: JsonElement = wireJson.encodeToJsonElement(BandcampStandIn.song.wire())

    @AfterTest
    fun close() {
        scope.cancel()
        state.close()
    }

    private fun run(type: String, vararg fields: Pair<String, JsonElement>): String? =
        commands.run(buildJsonObject { put("type", JsonPrimitive(type)); fields.forEach { (name, value) -> put(name, value) } })

    /** The test's home is kept between runs, so the playlist is found by the id it was made with. */
    private var id = ""

    private fun smart(): JsonObject? = wire.library().jsonObject["local"]!!.jsonArray.map { it.jsonObject }.firstOrNull { it["id"]?.jsonPrimitive?.content == id }

    private fun titles(playlist: JsonObject?) = playlist?.get("tracks")?.jsonArray?.map { it.jsonObject["title"]!!.jsonPrimitive.content }

    @Test
    fun `a smart playlist is made, opened with its songs, and its rules changed from the page`() {
        assertNull(run("createPlaylist", "title" to JsonPrimitive("Mine"), "provider" to JsonPrimitive("LOCAL"), "track" to song))
        waitFor { state.library.value.localPlaylists.any { it.title == "Mine" } }

        // Every song, as the page sends a playlist with no rules.
        assertNull(run("createSmart", "title" to JsonPrimitive("Everything"), "rules" to wireJson.parseToJsonElement("""{"rules":[],"matchAll":true,"limit":50,"order":"TITLE"}""")))
        waitFor { state.library.value.openLocalPlaylist?.smart != null }
        id = state.library.value.openLocalPlaylist!!.id
        waitFor { titles(smart()) == listOf(BandcampStandIn.song.title) }
        // Another playlist saved keeps the open one's songs, rather than putting back its stored empty copy.
        assertNull(run("createPlaylist", "title" to JsonPrimitive("Other"), "provider" to JsonPrimitive("LOCAL")))
        waitFor { state.library.value.localPlaylists.any { it.title == "Other" } }
        assertEquals(listOf(BandcampStandIn.song.title), titles(smart()))

        // A rule no song meets leaves it empty; and nothing can be added to it by hand.
        assertNull(run("setSmartRules", "localId" to JsonPrimitive(id), "rules" to wireJson.parseToJsonElement("""{"rules":[{"kind":"SHORTER_THAN_SECONDS","number":1}]}""")))
        waitFor { titles(smart()) == emptyList<String>() }
        run("addToPlaylist", "localId" to JsonPrimitive(id), "track" to song)
        assertEquals(emptyList(), state.library.value.localPlaylists.first { it.id == id }.tracks)
    }
}
