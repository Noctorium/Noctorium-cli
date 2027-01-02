package app.noctorium.cli.tui

import app.noctorium.playback.PlaybackTool
import app.noctorium.settings.SettingEntry
import app.noctorium.settings.SettingMatchKind
import app.noctorium.settings.SettingsSearch

/**
 * The settings search: every setting the terminal player has, as the search every Noctorium shares knows it --
 * its name, the section it lives in, what it does, and the other words people use for it -- and the box above
 * Settings that finds one and jumps to it.
 *
 * The search key opens the box on Settings; what is typed is looked for as it is typed, best first (core's
 * [SettingsSearch]: a name beginning with it, then a word of a name, another word for it, what it says it does,
 * its section; one typo forgiven in a long word). Enter, or a click, goes to the setting in its section, chosen.
 */
object SettingsIndex {
    private fun entry(id: String, title: String, section: String, description: String = "", vararg keywords: String) =
        SettingEntry(id, title, section, description, keywords.toList())

    /** What a scrobbler's sign-in link is looked for by: most often, after a browser that never opened. Above [ENTRIES], which uses it. */
    private val SIGN_IN_LINK = arrayOf("copy link", "link", "open again", "browser did not open", "no browser", "address", "url")

    /** Every setting, in the order Settings lists them. Each [Row.Action] in [Settings.rows] has one of these ids. */
    val ENTRIES: List<SettingEntry> = listOf(
        entry("account", "Noctorium account", Settings.YOU, "Counts your listening, and lets Connect find your other devices.", "sign in", "log in", "login", "profile", "stats"),
        entry(
            "account-profile", "Profile", Settings.YOU, "Change your name, email or password, or delete the Noctorium account.",
            "name", "email", "password", "change password", "delete account", "profile", "rename",
        ),
        entry(
            "account-verify", "Two-step verification", Settings.YOU, "The code your authenticator app shows, or Telegram sends, to finish signing in.",
            "2fa", "two-step", "two factor", "authenticator", "code", "verify", "otp",
        ),
        entry(
            "account-server", "Server", Settings.YOU, "Which Noctorium server you sign in to: Noctorium's own, or one somebody else runs.",
            "another server", "self-hosted", "self host", "own server", "domain", "address",
        ),
        entry(
            "account-browser", "Sign in with Discord or Telegram", Settings.YOU, "Sign in to the Noctorium account in a browser, here or on your phone, with a code.",
            "discord", "telegram", "sign in", "log in", "browser", "code",
        ),
        entry(
            "connect", "Noctorium Connect", Settings.YOU, "Whether this computer and your other devices find each other, to move the music between them.",
            "turn off connect", "turn on connect", "disable connect", "enable connect", "devices", "other devices", "play on another device", "cast", "remote", "multiroom",
        ),
        entry("lastfm", "Last.fm", Settings.YOU, "Scrobbles what you play to Last.fm.", "scrobble", "scrobbling", "lastfm"),
        entry("lastfmLink", "Last.fm sign-in link", Settings.YOU, "While Last.fm waits, the page to allow Noctorium on: to copy into a browser, or open again.", *SIGN_IN_LINK),
        entry("librefm", "Libre.fm", Settings.YOU, "Scrobbles what you play to Libre.fm, the free and open Last.fm.", "libre.fm", "libre", "librefm", "scrobble", "scrobbling"),
        entry("librefmLink", "Libre.fm sign-in link", Settings.YOU, "While Libre.fm waits, the page to allow Noctorium on: to copy into a browser, or open again.", *SIGN_IN_LINK),
        entry("listenbrainz", "ListenBrainz", Settings.YOU, "Scrobbles what you play to ListenBrainz.", "scrobble", "scrobbling", "token"),
        entry("discord", "Discord shows what is playing", Settings.YOU, "Your Discord status shows the song.", "rich presence", "status", "activity"),

        entry(
            "theme", "Theme", Settings.LOOK, "The colours, and the Windows themes drawn as themselves.",
            "dark mode", "light mode", "colours", "colors", "skin", "windows 98", "windows xp",
            // The Glow themes, by their family's name and their own, and by what they are: black.
            "glow", "afterglow", "cinder", "velvet", "smoke", "black",
        ),
        entry("settings-button", "Settings button", Settings.LOOK, "On Home beside your picture, or among the pages, in the desktop and phone apps.", "gear", "settings gear", "settings placement", "cog"),
        entry("accent", "Accent", Settings.LOOK, "The colour that picks things out, or one from the cover.", "colour", "color", "highlight", "tint"),
        entry("looks", "Looks", Settings.LOOK, "The theme, bars, seek bar, volume and lyrics together.", "presets", "whole look", "undo look"),
        entry("dayAndNight", "Day and night", Settings.LOOK, "One look by day and another by night.", "automatic", "schedule"),
        entry("dayTheme", "By day", Settings.LOOK, "What the day looks like.", "daytime"),
        entry("nightTheme", "By night", Settings.LOOK, "What the night looks like.", "evening"),
        entry("dayStarts", "Day starts", Settings.LOOK, "When the day begins.", "morning"),
        entry("nightStarts", "Night starts", Settings.LOOK, "When the night begins.", "evening"),
        entry("ownThemes", "Your own colours", Settings.LOOK, "Kept by name, and sent as a short code.", "share colours", "paste code", "saved themes"),
        entry("volumeShape", "Shape of the volume", Settings.LOOK, "A card, a dial, steps, a pill or a big number.", "dial", "knob"),
        entry("volumeStyle", "Look of the volume", Settings.LOOK, "Neon, retro, studio, paper, a terminal's or the theme's.", "neon volume"),
        entry("volumeStep", "Step of the volume", Settings.LOOK, "How far one press moves it.", "increment"),
        entry("likeIcon", "Like icon", Settings.LOOK, "A heart, a star or a thumb.", "heart", "star", "thumb"),
        entry("glyphs", "Symbols", Settings.LOOK, "The buttons' and pages' symbols: the standard ones, plain ASCII, or a Nerd Font's icons.", "icons", "icon set", "glyphs", "nerd font", "ascii", "emoji"),
        entry("playerBar", "Player bar", Settings.LOOK, "How the bar along the foot is laid out: full, compact, a taskbar, or a toolbar as it was or Toolbar 2.", "controls", "toolbar", "toolbar 2", "taskbar", "compact", "footer"),
        entry("taskbarClock", "Show the clock", Settings.LOOK, "The time in the taskbar's tray.", "time", "tray", "clock"),
        entry("playerButtons", "Player bar buttons", Settings.LOOK, "Which buttons Toolbar 2 has: Stop, like, lyrics, the queue, the sleep timer, the speed and the rest.", "player buttons", "buttons", "stop button", "hide buttons", "controls"),
        entry("seekBar", "Seek bar", Settings.LOOK, "The bar that shows how far into the song it is.", "progress bar", "scrubber", "slider", "timeline", "position"),
        entry("nowPlaying", "Now playing", Settings.LOOK, "How Now playing is laid out: classic, big type, cover, lyrics or playlist.", "layout", "full screen", "playlist"),
        entry("visualiser", "Visualiser", Settings.LOOK, "Bars or a level meter from the sound itself, in the Playlist layout.", "visualizer", "spectrum", "analyser", "analyzer", "level meter", "vu meter", "bars"),
        entry("queueColumns", "Queue table columns", Settings.LOOK, "Which columns the queue's table shows, in the Playlist layout.", "columns", "table", "number", "album", "duration"),
        entry("statusBar", "Status bar", Settings.LOOK, "The codec, the bitrate and the queue's length along the foot of the Playlist layout.", "format", "bitrate", "codec", "sample rate"),
        entry("timeDisplay", "Time on the right", Settings.LOOK, "The song's length, or the time left.", "remaining", "time left", "countdown", "duration"),
        entry("covers", "Covers", Settings.LOOK, "Album covers as real pictures where the terminal shows them, in blocks, or not at all.", "artwork", "album art", "pictures", "images", "blurry", "pixelated", "sixel"),
        entry("listCovers", "Covers in lists", Settings.LOOK, "A small cover beside each song.", "artwork", "thumbnails", "small covers"),
        entry("seasons", "Seasonal themes", Settings.LOOK, "Colours that come with the time of year, and go after it.", "holiday", "christmas", "halloween", "winter", "summer", "festive"),
        entry("density", "Density", Settings.LOOK, "Compact leaves out the blank lines between sections.", "compact", "spacing", "dense", "blank lines"),
        entry("tabOrder", "Order of the tabs", Settings.LOOK, "The pages in your own order, along the top or down the side.", "reorder tabs", "move tabs", "page order", "sidebar order"),
        entry("background", "Background", Settings.LOOK, "The theme's background, or the terminal's own.", "transparent", "terminal colour"),

        entry("booster", "Volume booster", Settings.LISTENING, "Louder than full, up to 1000%, behind a limiter.", "louder", "boost", "amplify", "gain", "loudness", "volume"),
        entry("equaliser", "Equaliser", Settings.LISTENING, "The sound shaped by a preset: more bass, clearer voices.", "equalizer", "eq", "bass", "treble"),
        entry("speed", "Speed", Settings.LISTENING, "Plays faster or slower, keeping the pitch.", "tempo", "playback rate", "faster", "slower"),
        entry("autoplay", "When the queue runs out", Settings.LISTENING, "Carry on with songs like the last, or stop.", "autoplay", "radio", "continue", "endless"),
        entry("autoplayFrom", "Autoplay draws from", Settings.LISTENING, "The service of the last song, or YouTube Music's radio.", "autoplay", "radio", "recommendations"),
        entry("avoidRecent", "Autoplay skips songs played lately", Settings.LISTENING, "Autoplay leaves out what you heard recently.", "autoplay", "repeats", "recently played"),
        entry("homeLayout", "Home layout", Settings.LISTENING, "How Home is laid out in the desktop, phone and web players.", "home layout", "home style", "home design", "layouts"),
        entry("homePlay", "Playing a song from Home or a search", Settings.LISTENING, "Autoplay after it, or the rest of its shelf or results.", "home", "search", "search results", "shelf", "radio", "autoplay"),
        entry("keepQueue", "Keep the queue between launches", Settings.LISTENING, "The queue is back where it was left.", "resume", "restore", "remember", "session"),
        entry("sameLoudness", "Same loudness for every song", Settings.LISTENING, "Each song measured once and played as loud as the rest.", "loudness", "normalize", "volume leveling", "replaygain"),
        entry("crossfade", "Crossfade", Settings.LISTENING, "Each song fades into the next instead of stopping first.", "crossfade", "blend", "mix", "transition", "gap"),
        entry("sleepFade","Sleep timer fades out", Settings.LISTENING, "The sleep timer lowers the volume before it stops.", "sleep timer", "fade", "bedtime"),
        entry("hybridSearch", "Hybrid search asks", Settings.LISTENING, "Which services a search of all of them asks.", "search", "services", "all"),
        entry("playLinksFromSearch", "Play links pasted into Search at once", Settings.LISTENING, "A music link pasted into the search box plays at once, with no Link page.", "paste", "link", "url"),
        entry("lyricsInLatin", "Lyrics in Latin letters too", Settings.LISTENING, "Under lyrics in another script, how each line sounds.", "romaji", "romanized", "pinyin", "transliteration", "japanese", "korean", "chinese", "russian"),
        entry("skipNonMusic", "Skip what is not the music in YouTube videos", Settings.LISTENING, "Skips intros and talking in music videos.", "sponsorblock", "intro", "skip"),
        entry("noctoriumEngine", "Engine", Settings.ENGINE, "The original engine (yt-dlp) or the Noctorium engine, which finds YouTube songs faster.", "engine", "yt-dlp", "faster", "noctorium engine", "default engine"),
        entry("noctoriumPlayer", "Player", Settings.ENGINE, "The standard player (mpv) or Noctorium's own, which is new and has no equaliser or booster yet.", "player", "mpv", "noctorium player", "own player"),
        entry("songCache", "Keep songs as they play", Settings.ENGINE, "Each song kept once loaded, to play again at once and offline.", "cache", "offline", "keep", "storage"),
        entry("loadNextAhead", "Load the next song ahead", Settings.ENGINE, "The next song saved whole while this one plays, so skipping is instant.", "preload", "skip", "next", "instant"),
        entry("songCacheSize", "Song cache holds at most", Settings.ENGINE, "The most the kept songs take before the oldest make room.", "cache size", "storage", "space"),
        entry("songCacheClear", "Empty the song cache", Settings.ENGINE, "Deletes every kept song.", "clear cache", "empty", "delete"),
        entry("youtubeHistory", "Add what is played here to YouTube history", Settings.LISTENING, "Songs played here show in YouTube's history.", "watch history", "history"),
        entry("lyrics", "Lyrics from", Settings.LISTENING, "Which source's lyrics are shown first.", "lyrics", "words", "karaoke", "synced"),

        entry("youtube", "YouTube Music", Settings.SERVICES, "Sign in, from the desktop, your phone or cookies.", "youtube", "google", "sign in", "account", "ytm"),
        entry("soundcloud", "SoundCloud", Settings.SERVICES, "Sign in, from the desktop or cookies.", "sign in", "account", "sc"),
        entry("spotify", "Spotify", Settings.SERVICES, "Your library, likes and search, with any account.", "sign in", "account", "sp"),
        entry("spotifyPremium", "Spotify Premium", Settings.SERVICES, "Spotify songs played in your own Spotify app.", "premium", "connect", "spotify app"),
        entry("spotifyPlayback", "Spotify songs play", Settings.SERVICES, "On Spotify, or matched on YouTube Music.", "spotify connect", "matched"),
        entry("spotifyDevice", "Spotify plays on", Settings.SERVICES, "Which of the places Spotify is open plays its songs.", "spotify device", "speaker"),
        // Spotify for the listeners its sign-in turns away: found by what they would look for, Premium and all.
        entry(
            "spotifyPublic", "Public Spotify playlists", Settings.SERVICES, "Public Spotify playlists followed by their links, with no sign-in, kept in step with Spotify.",
            "spotify public playlist", "public playlist", "follow a playlist", "playlist link", "spotify link", "without premium", "no premium", "without signing in", "no sign in",
        ),
        entry(
            "spotifyImport", "Import Spotify's data download", Settings.SERVICES, "Your Spotify playlists and Liked Songs, from the file Spotify sends you, as playlists here.",
            "import spotify", "spotify data", "my_spotify_data", "liked songs", "download your data", "spotify export", "account data", "zip", "without premium", "transfer playlists",
        ),
        entry("bandcamp", "Bandcamp collection", Settings.SERVICES, "A fan's collection and wishlist in the library.", "bandcamp", "fan", "collection", "bc"),
        entry("bandcampGenres", "Bandcamp on Home", Settings.SERVICES, "Which genres Home has a row of Bandcamp's best-sellers for.", "genres", "home"),
        entry("appleMusic", "Apple Music", Settings.SERVICES, "Sign in with a browser's media-user-token cookie, for your library and Home.", "apple", "applemusic", "itunes", "am", "sign in", "cookie", "media-user-token", "token"),
        entry("appleMusicToken", "Apple Music developer token", Settings.SERVICES, "A MusicKit developer token of your own, in place of the web player's.", "developer token", "musickit", "jwt"),
        entry("deezer", "Deezer profile", Settings.SERVICES, "A public Deezer profile's playlists, loved tracks and albums in the library.", "deezer", "dz", "profile", "flow"),
        entry("tidal", "Tidal", Settings.SERVICES, "Sign in on Tidal's own page, for your collection and mixes.", "tidal", "td", "sign in", "connect tidal", "account"),
        entry("tidalApp", "Use your own Tidal app", Settings.SERVICES, "The client id and secret of a Tidal app you registered at developer.tidal.com.", "client id", "client secret", "secret", "developer", "tidal app"),
        entry("tidalRedirect", "Tidal redirect address", Settings.SERVICES, "The address to register in your Tidal app, to copy.", "redirect uri", "redirect url", "callback", "copy", "loopback"),

        entry("keys", "Keys", Settings.DEVICE, "Every key the player answers to, and changing them.", "hotkeys", "shortcuts", "keyboard", "bindings", "keybindings"),
        entry("downloads", "Downloads go to", Settings.DEVICE, "The folder saved MP3s are written to.", "folder", "export", "mp3", "save"),
    ) + PlaybackTool.entries.map { tool ->
        entry("tool:${tool.name}", tool.displayName, Settings.DEVICE, "The tool Noctorium plays with, and installing it.", "install", "tools", "player", "missing")
    } + listOf(
        entry("updates", "Check for updates", Settings.ABOUT, "Looks for a newer Noctorium CLI and installs it.", "update", "upgrade", "version", "new version"),
        entry("autoUpdate", "Update automatically", Settings.ABOUT, "Looks for updates every six hours, by itself.", "updates", "automatic", "daily", "check"),
        entry("diagnostics", "Run the diagnostics", Settings.ABOUT, "Checks yt-dlp, mpv, the network and the folders.", "troubleshoot", "debug", "problems", "not working", "test"),
    )

    /**
     * Settings shown only some of the time, and the setting to go to instead while they are not, with why: the
     * clock only with a taskbar, Spotify's playing only once signed in with Premium, a scrobbler's sign-in link only
     * while its sign-in waits.
     */
    val SHOWN_WITH: Map<String, Pair<String, String>> = mapOf(
        "lastfmLink" to ("lastfm" to "The link is there while Last.fm waits for you to allow Noctorium"),
        "librefmLink" to ("librefm" to "The link is there while Libre.fm waits for you to allow Noctorium"),
        "taskbarClock" to ("playerBar" to "The clock is there with the Taskbar, or a Windows theme"),
        "playerButtons" to ("playerBar" to "The buttons are there to choose with Toolbar 2"),
        "spotifyPlayback" to ("spotifyPremium" to "There once Spotify Premium is signed in"),
        "spotifyDevice" to ("spotifyPremium" to "There once Spotify Premium is signed in"),
        "dayTheme" to ("dayAndNight" to "There with day and night themes on"),
        "nightTheme" to ("dayAndNight" to "There with day and night themes on"),
        "dayStarts" to ("dayAndNight" to "There with themes by the clock"),
        "nightStarts" to ("dayAndNight" to "There with themes by the clock"),
        "account-profile" to ("account" to "There once you are signed in"),
        "account-verify" to ("account" to "There after the password, while two-step verification waits for a code"),
    )

    /** What [query] finds, as rows to choose from: each with its section, and the word it was found by. */
    fun rows(tui: Tui, query: String): List<Row> = buildList {
        val matches = SettingsSearch.search(query, ENTRIES)
        if (matches.isEmpty()) {
            add(Row.Note(if (query.isBlank()) "Type to find a setting: a name, or what it does — dark mode, louder, hotkeys…" else "No setting matches \"${query.trim()}\"."))
            return@buildList
        }
        add(Row.Header(if (matches.size == 1) "1 setting" else "${matches.size} settings", "Enter goes to it"))
        matches.forEach { match ->
            val how = when {
                match.kind == SettingMatchKind.KEYWORD && match.keyword != null -> "for \"${match.keyword}\""
                match.kind == SettingMatchKind.DESCRIPTION -> match.entry.description
                else -> null
            }
            add(
                Row.Action(
                    match.entry.title,
                    value = match.entry.section,
                    detail = how,
                    run = { jump(tui, match.entry.id) },
                    id = match.entry.id,
                ),
            )
        }
    }

    /** Closes the search and goes to the setting [id] in its section, chosen -- or to the one it is shown with. */
    fun jump(tui: Tui, id: String) {
        tui.settingsQuery = null
        tui.settingsSearchFocused = false
        tui.keysOpen = false
        val rows = Settings.rows(tui)
        var index = rows.indexOfFirst { it is Row.Action && it.id == id }
        if (index < 0) {
            val (instead, why) = SHOWN_WITH[id] ?: return
            index = rows.indexOfFirst { it is Row.Action && it.id == instead }
            tui.toast(why, Row.Tone.QUIET, 6)
        }
        if (index < 0) return
        val list = tui.list(Page.SETTINGS.name)
        list.selected = index
        // A row of the section above it in view too, so where it lives is plain.
        list.offset = (index - 3).coerceAtLeast(0)
    }

    /** The box, one row across [w] cells from [x]: what is typed, or what it is for. Clicking it starts typing. */
    fun field(tui: Tui, canvas: Canvas, x: Int, y: Int, w: Int) {
        val p = tui.palette
        val query = tui.settingsQuery
        val focused = tui.settingsSearchFocused
        val icon = tui.glyphs.search
        val hint = "Find a setting — dark mode, louder, hotkeys…   ${tui.key(KeyAction.SEARCH)}"
        if (p.skinned) {
            Skin.well(canvas, p, x + 1, y, w - 2, 1, top = false, foot = false)
            canvas.write(x + 2, y, icon, if (focused) p.accent else Skin.greyText(p), null, BOLD, max = 1)
            if (query.isNullOrEmpty()) canvas.write(x + 4, y, hint, Skin.greyText(p), null, ITALIC, max = w - 6)
            else canvas.write(x + 4, y, query.takeLast(w - 8), Skin.text(p), null, max = w - 7).also { used ->
                if (focused) canvas.set(x + 4 + used, y, "▏", Skin.text(p), null, BOLD)
            }
        } else {
            val field = p.card
            canvas.fill(x, y, w, 1, field)
            canvas.set(x, y, "▌", if (focused) p.accent else p.line, field)
            canvas.write(x + 2, y, icon, if (focused) p.accent else p.subtext, field, BOLD, max = 1)
            if (query.isNullOrEmpty()) canvas.write(x + 4, y, hint, p.faint, field, ITALIC, max = w - 6)
            else canvas.write(x + 4, y, query.takeLast(w - 8), p.text, field, max = w - 7).also { used ->
                if (focused) canvas.set(x + 4 + used, y, "▏", p.accent, field, BOLD)
            }
        }
        tui.clickTargets += Tui.ClickTarget(x, y, w, 1) { open(tui) }
    }

    /** Opens the box, keeping what was typed before. */
    fun open(tui: Tui) {
        tui.keysOpen = false
        tui.settingsQuery = tui.settingsQuery ?: ""
        tui.settingsSearchFocused = true
        tui.list("SETTINGS:search").selected = 0
    }

    fun close(tui: Tui) {
        tui.settingsQuery = null
        tui.settingsSearchFocused = false
    }

    /** Keys while typing in the box. True when the key was the box's. */
    fun input(tui: Tui, input: Input): Boolean {
        val query = tui.settingsQuery ?: return false
        when (input) {
            is Input.Key -> when (input.key) {
                Keys.ENTER -> {
                    // Straight to the best match, as a search box of settings is expected to do.
                    val best = SettingsSearch.search(query, ENTRIES).firstOrNull()
                    if (best != null) jump(tui, best.entry.id) else tui.settingsSearchFocused = false
                }
                Keys.DOWN -> tui.settingsSearchFocused = false
                Keys.ESCAPE -> close(tui)
                Keys.BACKSPACE -> if (query.isNotEmpty()) tui.settingsQuery = query.substring(0, query.offsetByCodePoints(query.length, -1)) else close(tui)
                else -> return false
            }
            is Input.Text -> {
                if (input.char == "^u") { tui.settingsQuery = ""; return true }
                if (input.char.startsWith("^") && input.char.length == 2) return false
                if (input.alt) return false
                tui.settingsQuery = query + input.char
                tui.list("SETTINGS:search").selected = 0
            }
            else -> return false
        }
        return true
    }
}
