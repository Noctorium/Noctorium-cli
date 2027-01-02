package app.noctorium.cli.tui

import app.noctorium.web.AutoplayState
import app.noctorium.core.LinkState
import app.noctorium.core.LinkStatus
import app.noctorium.core.SearchMode
import app.noctorium.domain.isLikedCollection
import app.noctorium.playlists.isLikes
import app.noctorium.domain.PlaybackOrigin
import app.noctorium.domain.Playlist
import app.noctorium.domain.ProviderType
import app.noctorium.domain.Track
import app.noctorium.domain.editableOnService
import app.noctorium.domain.pageUrl
import app.noctorium.downloads.DownloadStage
import app.noctorium.lyrics.LyricsProviderStatus
import app.noctorium.playback.QueueState

/**
 * What each page shows, and what its keys do.
 *
 * Most pages are a list of [Row]s built fresh from the state every frame -- cheap, and it means nothing here
 * can fall out of step with what the desktop would show for the same state. Now playing is drawn by hand,
 * for the cover and the lyrics; Devices and Settings are lists of [Row.Action]s.
 */
object Pages {
    private const val LIST_TOP = 3

    fun draw(tui: Tui, canvas: Canvas, x: Int, y: Int, w: Int, h: Int) {
        val p = tui.palette
        when (tui.page) {
            Page.NOW_PLAYING -> NowPlaying.draw(tui, canvas, x, y, w, h)
            Page.SETTINGS -> if (tui.keysOpen) list(tui, canvas, x, y, w, h) else {
                // The settings search's box over the list, which shows what it finds while there is something typed.
                title(tui, canvas, x, y, w, heading(tui), subtitle(tui))
                SettingsIndex.field(tui, canvas, x + 2, y + 3, w - 4)
                val top = LIST_TOP + 2
                if (p.skinned) Skin.well(canvas, p, x + 1, y + top, w - 2, h - top)
                tui.listView.draw(canvas, rows(tui), tui.list(key(tui)), x + 1, y + top, w - 2, h - top, focused = !tui.settingsSearchFocused)
            }
            Page.SEARCH -> {
                title(tui, canvas, x, y, w, "Search", subtitle(tui))
                searchBox(tui, canvas, x + 2, y + 2, w - 4)
                // The search modes' row is right above the list, so a well has no room for its top edge there.
                if (p.skinned) Skin.well(canvas, p, x + 1, y + 6, w - 2, h - 6, top = false)
                tui.listView.draw(canvas, rows(tui), tui.list(key(tui)), x + 1, y + 6, w - 2, h - 6, focused = !tui.searchFocused)
            }
            else -> list(tui, canvas, x, y, w, h)
        }
    }

    /** A page that is a title and a list under it. */
    private fun list(tui: Tui, canvas: Canvas, x: Int, y: Int, w: Int, h: Int) {
        val p = tui.palette
        title(tui, canvas, x, y, w, heading(tui), subtitle(tui))
        if (p.skinned) Skin.well(canvas, p, x + 1, y + LIST_TOP, w - 2, h - LIST_TOP)
        tui.listView.draw(canvas, rows(tui), tui.list(key(tui)), x + 1, y + LIST_TOP, w - 2, h - LIST_TOP)
    }

    /** Whether the settings search is showing what it finds, rather than Settings itself. */
    private fun searchingSettings(tui: Tui): Boolean = tui.page == Page.SETTINGS && !tui.keysOpen && tui.settingsQuery != null

    /** The page's title and what it is showing, or, in the Windows themes, a title bar saying the same. */
    private fun title(tui: Tui, canvas: Canvas, x: Int, y: Int, w: Int, title: String, subtitle: String?) {
        val p = tui.palette
        if (p.skinned) {
            Skin.titleBar(tui, canvas, x + 1, y + 1, w - 2, title, subtitle)
            return
        }
        val used = canvas.write(x + 2, y + 1, title, p.text, null, BOLD, max = w / 2)
        subtitle?.let { canvas.write(x + 4 + used, y + 1, it, p.subtext, null, max = w - used - 6) }
    }

    private fun heading(tui: Tui): String = when (tui.page) {
        Page.HOME -> if (!tui.state.settings.value.preferences.setupDone) "Welcome" else tui.page.title
        Page.LIBRARY -> openPlaylistTitle(tui) ?: "Your library"
        Page.SETTINGS -> if (tui.keysOpen) "Keys" else tui.page.title
        else -> tui.page.title
    }

    private fun openPlaylistTitle(tui: Tui): String? {
        if (!tui.libraryOpen) return null
        val library = tui.state.library.value
        return library.openLocalPlaylist?.title ?: library.openPlaylist?.title
    }

    private fun subtitle(tui: Tui): String? {
        val state = tui.state
        val k = tui::key
        return when (tui.page) {
            Page.HOME -> when {
                !state.settings.value.preferences.setupDone -> "First-time setup · skip it any time"
                state.ui.value.homeLoading -> "Loading…"
                else -> "From every service"
            }
            // Where the results are from: the bang's service while one is typed, the page's choice otherwise.
            Page.SEARCH -> if (state.ui.value.searchLoading) "Searching…" else state.ui.value.activeSearchMode.displayName
            Page.LIBRARY -> {
                val library = state.library.value
                val local = library.openLocalPlaylist
                val open = library.openPlaylist
                when {
                    tui.libraryOpen && local != null ->
                        "On this computer · ${local.tracks.size} tracks · Enter play · ${k(KeyAction.RENAME_PLAYLIST)} rename · ${k(KeyAction.DELETE_PLAYLIST)} delete · Esc back"
                    tui.libraryOpen && open != null -> listOfNotNull(
                        when (open.kind) {
                            ListKind.ARTIST -> "Artist on ${open.provider.displayName}"
                            else -> open.provider.displayName
                        },
                        (open.trackCount ?: open.tracks.size).let { "$it tracks" },
                        when (open.isPublic) { true -> "public"; false -> "private"; null -> null },
                        if (library.openPlaylistLoading) "loading…" else null,
                        if (open.editableOnService()) {
                            "${k(KeyAction.RENAME_PLAYLIST)} rename · ${k(KeyAction.PLAYLIST_VISIBILITY)} public/private · ${k(KeyAction.DELETE_PLAYLIST)} delete"
                        } else null,
                        "Esc back",
                    ).joinToString(" · ")
                    library.loading -> "Loading…"
                    else -> "${library.playlists.size + library.localPlaylists.size} playlists · ${k(KeyAction.NEW_PLAYLIST)} new"
                }
            }
            Page.QUEUE -> state.queue.state.value.let { q ->
                if (q.tracks.isEmpty()) null
                else listOf(
                    if (q.tracks.size == 1) "1 track" else "${q.tracks.size} tracks",
                    "${k(KeyAction.REMOVE)} remove",
                    "${k(KeyAction.MOVE_DOWN)} ${k(KeyAction.MOVE_UP)} move",
                    "${k(KeyAction.SHUFFLE_UPCOMING)} shuffle next",
                    "${k(KeyAction.CLEAR_UPCOMING)} clear next",
                    "${k(KeyAction.SAVE_QUEUE)} save",
                    "${k(KeyAction.CLEAR_QUEUE)} clear",
                    "${k(KeyAction.CLEAR_ALL_BUT_CURRENT)} only this",
                ).joinToString(" · ")
            }
            Page.DOWNLOADS -> "${state.downloadState.value.entries.size} kept · Enter play · ${k(KeyAction.REMOVE)} delete"
            Page.DEVICES -> "Noctorium Connect and the web player"
            Page.SETTINGS -> when {
                tui.keysOpen -> "Enter changes one · Delete puts it back · Esc back to Settings"
                tui.settingsQuery != null -> "Enter goes to it · Esc back to Settings"
                else -> Settings.SECTIONS.joinToString(" · ") + "   ← → or Enter to change"
            }
            Page.NOW_PLAYING -> null
        }
    }

    private fun key(tui: Tui): String = when {
        tui.page == Page.LIBRARY && tui.libraryOpen -> "library:" + (tui.state.library.value.openLocalPlaylist?.id ?: tui.state.library.value.openPlaylist?.playlistKey)
        tui.page == Page.SETTINGS && tui.keysOpen -> "SETTINGS:keys"
        searchingSettings(tui) -> "SETTINGS:search"
        else -> tui.page.name
    }

    /** The page's rows; with Density on Compact, without the blank lines between its sections. */
    fun rows(tui: Tui): List<Row> = pageRows(tui).let { rows ->
        if (tui.state.settings.value.preferences.density == app.noctorium.settings.LayoutDensity.COMPACT) rows.filterNot { it == Row.Gap } else rows
    }

    private fun pageRows(tui: Tui): List<Row> = when (tui.page) {
        // A first start: the setup, on Home, until it is finished or skipped. See SetupStep.
        Page.HOME -> if (!tui.state.settings.value.preferences.setupDone) setupRows(tui) else homeRows(tui)
        Page.SEARCH -> searchRows(tui)
        Page.LIBRARY -> libraryRows(tui)
        Page.QUEUE -> queueRows(tui)
        Page.DOWNLOADS -> downloadRows(tui)
        Page.DEVICES -> Settings.deviceRows(tui)
        Page.SETTINGS -> when {
            tui.keysOpen -> Settings.keyRows(tui)
            tui.settingsQuery != null -> SettingsIndex.rows(tui, tui.settingsQuery.orEmpty())
            else -> Settings.rows(tui)
        }
        Page.NOW_PLAYING -> emptyList()
    }

    private fun homeRows(tui: Tui): List<Row> = buildList {
        val ui = tui.state.ui.value
        if (ui.pinnedTracks.isNotEmpty()) {
            add(Row.Header("Pinned"))
            ui.pinnedTracks.forEach { add(Row.Song(it, ui.pinnedTracks, PlaybackOrigin.HOME)) }
            add(Row.Gap)
        }
        if (ui.recentTracks.isNotEmpty()) {
            val recent = ui.recentTracks.take(8)
            add(Row.Header("Played lately"))
            recent.forEach { add(Row.Song(it, recent, PlaybackOrigin.HOME)) }
            add(Row.Gap)
        }
        ui.homeSections.forEach { section ->
            add(Row.Header(section.title, section.subtitle ?: section.provider.displayName))
            section.tracks.forEach { add(Row.Song(it, section.tracks, PlaybackOrigin.HOME)) }
            section.playlists.forEach { add(Row.PlaylistItem(it)) }
            add(Row.Gap)
        }
        if (ui.homeSections.isEmpty()) {
            if (ui.homeLoading) add(Row.Note("Gathering your home from every service…"))
            else add(Row.Note("Nothing here yet. Sign in under Settings (${tui.key(KeyAction.PAGE_SETTINGS)}), or search with ${tui.key(KeyAction.SEARCH)}.", Row.Tone.QUIET))
        }
        ui.errorMessage?.let { add(Row.Note(it, Row.Tone.WARN)) }
    }

    /**
     * The first-time setup, as rows: the step, what it chooses -- left and right change it -- and Next, Back and Skip,
     * on Enter. The steps and their words are the core's, as on every Noctorium.
     */
    private fun setupRows(tui: Tui): List<Row> = buildList {
        val state = tui.state
        val preferences = state.settings.value.preferences
        val step = preferences.setupStep
        val quick = preferences.setupQuick
        fun ask(hint: String, then: (String) -> Unit) =
            tui.overlays.addLast(Overlay.Prompt(step.title, hint) { if (it.isNotBlank()) then(it.trim()) })
        add(Row.Header(step.title, app.noctorium.settings.SetupStep.progress(step, quick)))
        // A sentence to a line: a row is one line, and the whole of it would run off the edge.
        step.about.split(Regex("(?<=[.?!]) ")).forEach { add(Row.Note(it)) }
        add(Row.Gap)
        when (step) {
            app.noctorium.settings.SetupStep.WELCOME -> {
                add(Row.Action("Quick start", hint = "A look, your taste, and listening: about a minute", tone = Row.Tone.ACCENT,
                    run = { state.setSetupStep(app.noctorium.settings.SetupStep.QUICK[1], quick = true) }))
                add(Row.Action("Set it up my way", hint = "Every step", run = { state.setSetupStep(app.noctorium.settings.SetupStep.entries[1], quick = false) }))
            }
            app.noctorium.settings.SetupStep.RESTORE -> {
                val account = state.account.value
                when {
                    account.signedIn -> add(Row.Note("Signed in as ${account.user?.displayName}. Your things are coming back.", Row.Tone.ACCENT))
                    account.deviceSignIn != null -> {
                        add(Row.Note("Open ${account.deviceSignIn!!.url.substringBefore('?')} and check it shows ${account.deviceSignIn!!.code}."))
                        add(Row.Action("Cancel signing in", run = state::cancelDeviceSignIn))
                    }
                    else -> add(Row.Action("Sign in to Noctorium", hint = "With Discord or Telegram, in your browser", run = state::startDeviceSignIn))
                }
            }
            app.noctorium.settings.SetupStep.LOOK -> {
                add(
                    Row.Action(
                        "Theme",
                        value = preferences.theme.displayName,
                        detail = "← → to choose; many more in Settings",
                        step = { by -> state.setTheme(Settings.cycle(app.noctorium.settings.SetupStep.themes, preferences.theme, by)) },
                    ),
                )
                add(Row.Action("Paste a look code", hint = "A NOCT1 code somebody shared", run = { ask("The look code.") { state.takeThemeCode(it) } }))
            }
            app.noctorium.settings.SetupStep.TASTE -> {
                val taste = preferences.taste
                app.noctorium.radio.Mood.entries.forEach { mood ->
                    add(Row.Action(mood.label, value = if (mood in taste.moods) "✓" else "", step = { state.toggleTasteMood(mood) }, run = { state.toggleTasteMood(mood) }))
                }
                add(Row.Gap)
                add(Row.Action("Add an artist you like", hint = taste.artists.joinToString(", ").ifEmpty { "None yet" }, run = { ask("An artist's name.") { state.toggleTasteArtist(it) } }))
                taste.artists.forEach { name -> add(Row.Action("Take out $name", run = { state.toggleTasteArtist(name) })) }
            }
            app.noctorium.settings.SetupStep.BRING -> {
                add(Row.Action("Bring in a playlist link", hint = "YouTube, Spotify, SoundCloud…", run = { ask("The playlist's link.") { state.openLink(it, app.noctorium.core.LinkAction.KEEP) } }))
                state.linkState.value.takeIf { it.action == app.noctorium.core.LinkAction.KEEP }?.message?.let { add(Row.Note(it)) }
                add(Row.Action("Import Spotify's data download", hint = "The my_spotify_data.zip file", run = { ask("Where the file is.") { state.importSpotifyData(java.nio.file.Path.of(it)) } }))
                state.settings.value.spotify.dataImport.message?.let { add(Row.Note(it)) }
                add(
                    Row.Action(
                        "Sign in now",
                        hint = "YouTube Music, SoundCloud, Spotify and more, in Settings",
                        run = {
                            state.finishSetup()
                            tui.page = Page.SETTINGS
                        },
                    ),
                )
            }
            app.noctorium.settings.SetupStep.SOUND -> {
                val chosen = app.noctorium.settings.SoundPreset.of(preferences)
                app.noctorium.settings.SoundPreset.entries.forEach { preset ->
                    add(Row.Action(preset.title, value = if (chosen == preset) "●" else "○", detail = preset.about, run = { state.applySoundPreset(preset) }))
                }
                add(
                    Row.Action(
                        "Autoplay",
                        value = if (preferences.autoplay) "On" else "Off",
                        detail = "Songs like the last one, when the queue runs out",
                        step = { state.setAutoplay(!preferences.autoplay) },
                    ),
                )
            }
            app.noctorium.settings.SetupStep.DONE -> add(
                Row.Action(
                    "Discover weekly",
                    value = if (preferences.discoverWeekly) "On" else "Off",
                    detail = "A playlist of songs you haven't heard, new every Monday",
                    step = { state.setDiscoverWeekly(!preferences.discoverWeekly) },
                ),
            )
            app.noctorium.settings.SetupStep.SEARCH -> {
                val mode = state.ui.value.searchMode
                add(
                    Row.Action(
                        "Search goes to",
                        value = if (mode == SearchMode.HYBRID) "Every service at once" else mode.displayName,
                        detail = "← → to choose",
                        step = { by -> state.setSearchMode(Settings.cycle(app.noctorium.settings.SetupStep.searchModes, mode, by)) },
                    ),
                )
            }
        }
        add(Row.Gap)
        val next = step.next(quick)
        if (step != app.noctorium.settings.SetupStep.WELCOME) add(
            Row.Action(
                if (next != null) "Next" else if (preferences.taste.isEmpty) "Start listening" else "Play my first mix",
                tone = Row.Tone.ACCENT,
                run = { if (next == null) state.startFirstMix() else state.setSetupStep(next, quick) },
            ),
        )
        step.previous(quick)?.let { back -> add(Row.Action("Back", run = { state.setSetupStep(back, quick) })) }
        if (step != app.noctorium.settings.SetupStep.DONE) add(Row.Action("Skip setup", run = { state.finishSetup() }))
    }

    /**
     * A TikTok link in the search box. A sound nobody knew is kept under what its poster wrote, since a terminal's one
     * box is the search box; it can be renamed in its playlist like any song.
     */
    private fun tikTokRows(tui: Tui): List<Row> = buildList {
        val state = tui.state
        add(Row.Header("TikTok", "its song, into “${app.noctorium.core.FROM_TIKTOK}”"))
        when (val now = state.tikTok.value) {
            app.noctorium.social.TikTokFinding.Idle -> add(Row.Action("Find its song", run = { state.openTikTok(state.ui.value.searchQuery) }))
            is app.noctorium.social.TikTokFinding.Working -> add(Row.Note(now.doing))
            is app.noctorium.social.TikTokFinding.Naming -> {
                val name = now.sound.caption.substringBefore('#').trim().take(60).ifBlank { "TikTok sound" }
                add(Row.Note("Nobody knows this sound, so it was kept as it is."))
                add(Row.Action("Keep it", value = name, run = { state.keepTikTokSound(name) }))
                add(Row.Action("Throw it away", run = { state.clearTikTok() }))
            }
            is app.noctorium.social.TikTokFinding.Done -> {
                add(Row.Note(now.message))
                add(Row.Song(now.track, listOf(now.track), PlaybackOrigin.SEARCH))
            }
            is app.noctorium.social.TikTokFinding.Failed -> {
                add(Row.Note(now.message, Row.Tone.WARN))
                add(Row.Action("Try again", run = { state.openTikTok(state.ui.value.searchQuery) }))
            }
        }
    }

    private fun searchRows(tui: Tui): List<Row> = buildList {
        val ui = tui.state.ui.value
        val results = ui.searchResults
        // What the search looks for: songs and everything else, artists, or playlists. Left and right change it.
        val kinds = listOf(app.noctorium.core.SearchKind.MUSIC, app.noctorium.core.SearchKind.ARTISTS, app.noctorium.core.SearchKind.PLAYLISTS, app.noctorium.core.SearchKind.LYRICS)
        add(
            Row.Action(
                "Looking for",
                value = ui.searchKind.displayName,
                detail = "← → for Music, Artists, Playlists or Lyrics (a line of the song)",
                step = { by ->
                    val at = kinds.indexOf(ui.searchKind).coerceAtLeast(0)
                    tui.state.setSearchKind(kinds[(at + by).mod(kinds.size)])
                },
            ),
        )
        // A link pasted into the box is opened rather than searched for, and what it opened is said above anything found.
        addAll(pastedLinkRows(tui, tui.pastedLink()))
        // A TikTok link: its song found and put in "From TikTok", as on every Noctorium.
        if (app.noctorium.social.TikTok.findLink(ui.searchQuery) != null) {
            addAll(tikTokRows(tui))
            return@buildList
        }
        if (ui.searchQuery.isBlank()) {
            add(Row.Note("Type what you are looking for. Every service is searched at once; Tab changes which."))
            add(Row.Note("Or one service for one search: !ytm, !sc, !sp, !bc, !am, !dz or !td before or after the words, !all for every one."))
            return@buildList
        }
        /*
         * Bandcamp, Spotify, Apple Music, Deezer and Tidal answer with their albums and artists as playlists, which
         * is what lets Enter open one like any other list, so they are listed under what they are rather than as
         * playlists. The same albums and artists come a second time as bare names, in `albums` and `artists`, and
         * are left out there: a name can only be searched for again, and the playlist above it already opens it.
         */
        val byKind = results.playlists.groupBy { it.kind }
        val playlists = byKind[ListKind.PLAYLIST].orEmpty()
        val openableAlbums = byKind[ListKind.ALBUM].orEmpty()
        val openableArtists = byKind[ListKind.ARTIST].orEmpty()
        val albums = results.albums.filter { !it.provider.opensReleases }
        val artists = results.artists.filter { !it.provider.opensReleases }
        if (results.tracks.isNotEmpty()) {
            add(Row.Header("Tracks", "${results.tracks.size}"))
            results.tracks.forEach { add(Row.Song(it, results.tracks, PlaybackOrigin.SEARCH)) }
            add(Row.Gap)
        }
        if (playlists.isNotEmpty()) {
            add(Row.Header("Playlists"))
            playlists.forEach { add(Row.PlaylistItem(it)) }
            add(Row.Gap)
        }
        if (openableAlbums.isNotEmpty() || albums.isNotEmpty()) {
            add(Row.Header("Albums"))
            openableAlbums.forEach { add(Row.PlaylistItem(it)) }
            albums.forEach { album ->
                add(
                    Row.Action(
                        album.title,
                        hint = album.artists.joinToString { it.name }.ifBlank { album.provider.displayName },
                        run = { search(tui, "${album.title} ${album.artists.firstOrNull()?.name.orEmpty()}".trim()) },
                    ),
                )
            }
            add(Row.Gap)
        }
        if (openableArtists.isNotEmpty() || artists.isNotEmpty()) {
            add(Row.Header("Artists"))
            openableArtists.forEach { add(Row.PlaylistItem(it)) }
            artists.forEach { artist ->
                add(Row.Action(artist.name, hint = artist.provider.displayName, run = { openArtist(tui, artist) }))
            }
        }
        // With a bang, the words without it, and where they were looked for.
        val words = if (ui.searchBang != null) app.noctorium.core.SearchBangs.parse(ui.searchQuery).query else ui.searchQuery
        val where = ui.searchBang?.let { " on ${it.mode.displayName}" }.orEmpty()
        if (isEmpty() && !ui.searchLoading) {
            add(Row.Note(if (words.isBlank()) "Type what to look for$where." else "Nothing found for \"$words\"$where."))
        }
        if (ui.searchLoading && isEmpty()) add(Row.Note("Searching…"))
    }

    /** An artist found by name, opened in the library as their songs. */
    private fun openArtist(tui: Tui, artist: app.noctorium.domain.Artist) {
        tui.page = Page.LIBRARY
        tui.libraryOpen = true
        tui.state.openArtist(artist)
    }

    private fun search(tui: Tui, query: String) {
        tui.searchText = query
        tui.state.search(query)
        tui.list("SEARCH").selected = 0
    }

    /**
     * The link pasted last, while it is a public Spotify playlist the library does not follow yet -- opened from its
     * public page, with nobody signed in. Keep in library follows it, as Settings' public playlists are followed: in
     * the library from then on, read afresh from its page with it. Nothing for any other link.
     */
    internal fun pastedLinkRows(tui: Tui, link: LinkState): List<Row> = buildList {
        val url = link.link?.url ?: return@buildList
        if (link.status != LinkStatus.DONE || !link.canKeepInLibrary) return@buildList
        add(Row.Header("The link you pasted", "a public Spotify playlist"))
        link.message?.let { message -> wrapWords(message, Settings.WARNING_WIDTH).forEach { add(Row.Note(it)) } }
        val adding = tui.state.settings.value.spotify.addingPublicPlaylist
        add(
            Row.Action(
                "Keep in library",
                value = if (adding) "Reading its page on Spotify…" else "Follow it without signing in, kept in step with Spotify",
                tone = if (adding) Row.Tone.QUIET else Row.Tone.ACCENT,
                run = { if (!tui.state.settings.value.spotify.addingPublicPlaylist) Settings.followSpotifyPlaylist(tui, url, say = true) },
            ),
        )
        add(Row.Gap)
    }

    private fun libraryRows(tui: Tui): List<Row> = buildList {
        // In the Library's order: pinned first, then the latest played.
        val library = tui.state.library.value.ordered(tui.state.settings.value.preferences)
        val local = library.openLocalPlaylist
        val open = library.openPlaylist
        if (tui.libraryOpen && local != null) {
            if (local.tracks.isEmpty() && local.smart != null) add(Row.Note("No songs match its rules yet. Its rules are changed in the web player or the desktop app."))
            else if (local.tracks.isEmpty()) add(Row.Note("Nothing in it yet: ${tui.key(KeyAction.ADD_TO_PLAYLIST)} on any track adds it here."))
            local.tracks.forEachIndexed { i, track ->
                add(Row.Song(track, local.tracks, PlaybackOrigin.PLAYLIST, number = i + 1, inLocalPlaylist = local, playlistIndex = i))
            }
            return@buildList
        }
        if (tui.libraryOpen && open != null) {
            library.openPlaylistError?.let { add(Row.Note(it, Row.Tone.BAD)) }
            if (open.tracks.isEmpty() && library.openPlaylistLoading) add(Row.Note("Opening…"))
            open.tracks.forEachIndexed { i, track ->
                add(Row.Song(track, open.tracks, PlaybackOrigin.PLAYLIST, number = i + 1, inPlaylist = open, playlistIndex = i))
            }
            if (library.openPlaylistEnriching) add(Row.Note("Filling in covers and lengths…"))
            return@buildList
        }
        tui.libraryOpen = false
        if (library.needsSoundCloudUsername) {
            add(Row.Note("Noctorium needs your SoundCloud profile name to find your playlists: Settings → SoundCloud.", Row.Tone.WARN))
        }
        library.errorMessage?.let { add(Row.Note(it, Row.Tone.BAD)) }
        // Each service's liked songs first: what is opened most, found first.
        val liked = library.playlists.filter { it.isLikedCollection() }
        val likes = library.likes
        if (liked.isNotEmpty() || likes != null) {
            add(Row.Header("Liked", "${liked.size + if (likes != null) 1 else 0}"))
            likes?.let { add(Row.LocalItem(it)) }
            liked.forEach { add(Row.PlaylistItem(it)) }
            add(Row.Gap)
        }
        val byService = library.playlists.filterNot { it.isLikedCollection() }.groupBy { it.provider }
        // Bandcamp's are a fan's collection, a playlist for each release, and their wishlist; Deezer's, a public
        // profile's playlists, loved tracks and albums.
        listOf(
            ProviderType.YOUTUBE_MUSIC, ProviderType.YOUTUBE_VIDEO, ProviderType.SOUNDCLOUD, ProviderType.SPOTIFY,
            ProviderType.BANDCAMP, ProviderType.APPLE_MUSIC, ProviderType.DEEZER, ProviderType.TIDAL,
        ).forEach { provider ->
            val lists = byService[provider].orEmpty()
            if (lists.isEmpty()) return@forEach
            add(Row.Header(provider.displayName, "${lists.size}"))
            lists.forEach { add(Row.PlaylistItem(it)) }
            add(Row.Gap)
        }
        if (library.madeHere.isNotEmpty()) {
            add(Row.Header("On this computer", "${library.madeHere.size}"))
            library.madeHere.forEach { add(Row.LocalItem(it)) }
            add(Row.Gap)
        }
        if (library.playlists.isEmpty() && library.localPlaylists.isEmpty()) {
            add(Row.Note(if (library.loading) "Loading your playlists…" else "No playlists yet. Sign in under Settings to see yours."))
        }
        add(Row.Action("New playlist…", tone = Row.Tone.ACCENT, run = { Tracks.newPlaylist(tui, null) }))
    }

    private fun queueRows(tui: Tui): List<Row> = buildList {
        val queue = tui.state.queue.state.value
        if (queue.tracks.isEmpty()) {
            add(Row.Note("The queue is empty. Play something, or press ${tui.key(KeyAction.ADD_TO_QUEUE)} on a track to add it."))
            return@buildList
        }
        val current = queue.currentIndex
        if (current in queue.tracks.indices) {
            add(Row.Header("Now"))
            add(Row.Song(queue.tracks[current], queue.tracks, PlaybackOrigin.QUEUE, queueIndex = current))
            add(Row.Gap)
        }
        if (current + 1 < queue.tracks.size) {
            add(Row.Header("Up next", "${queue.tracks.size - current - 1}"))
            for (i in current + 1 until queue.tracks.size) add(Row.Song(queue.tracks[i], queue.tracks, PlaybackOrigin.QUEUE, number = i - current, queueIndex = i))
            add(Row.Gap)
        }
        autoplayRows(tui, queue)
        // What can be done to the queue as a whole, each with its key.
        add(Row.Gap)
        add(Row.Header("The queue"))
        add(Row.Action("Shuffle what is next", hint = tui.key(KeyAction.SHUFFLE_UPCOMING), run = { shuffleUpcoming(tui) }))
        add(Row.Action("Clear what is next", hint = tui.key(KeyAction.CLEAR_UPCOMING), run = { clearUpcoming(tui) }))
        add(Row.Action("Save the queue as a playlist…", hint = tui.key(KeyAction.SAVE_QUEUE), run = { saveQueue(tui) }))
        add(Row.Action("Clear the queue", hint = tui.key(KeyAction.CLEAR_QUEUE), run = { clearQueue(tui) }))
        add(Row.Action("Clear all but this song", hint = tui.key(KeyAction.CLEAR_ALL_BUT_CURRENT), run = { clearAllButCurrent(tui) }))
        add(
            Row.Action(
                "Stop after this song",
                value = if (tui.state.stopAfterCurrent.value) "On: nothing plays after it" else "Off",
                tone = if (tui.state.stopAfterCurrent.value) Row.Tone.ACCENT else Row.Tone.NORMAL,
                step = { tui.toggleStopAfter() },
                detail = tui.key(KeyAction.STOP_AFTER),
            ),
        )
        if (current > 0) {
            add(Row.Gap)
            add(Row.Header("Played"))
            for (i in 0 until current) add(Row.Song(queue.tracks[i], queue.tracks, PlaybackOrigin.QUEUE, queueIndex = i))
        }
    }

    /**
     * Autoplay, under the queue: the songs it has lined up, dimmer than the queue's own, or what it is doing
     * instead -- off, waiting for the queue to be nearly over, looking, or leaving it to Spotify.
     */
    private fun MutableList<Row>.autoplayRows(tui: Tui, queue: QueueState) {
        val k = tui::key
        val autoplay = AutoplayState.of(queue, tui.state.settings.value.preferences.autoplay)
        val ready = autoplay == AutoplayState.READY
        add(Row.Header(listOfNotNull("Autoplay", queue.suggestionsFrom.takeIf { ready }).joinToString(" · "), "${queue.suggestions.size}".takeIf { ready }))
        when (autoplay) {
            AutoplayState.READY -> {
                queue.suggestions.forEachIndexed { i, track -> add(Row.Song(track, queue.suggestions, PlaybackOrigin.QUEUE, suggestion = i)) }
                add(Row.Note("Enter plays one now · ${k(KeyAction.ADD_TO_QUEUE)} keeps it · ${k(KeyAction.REMOVE)} drops it · ${k(KeyAction.REFRESH_SUGGESTIONS)} looks again"))
            }
            AutoplayState.OFF -> add(Row.Note("Off: the queue stops when it runs out. Settings › When the queue runs out turns it on."))
            AutoplayState.REPEATING -> add(Row.Note("The queue repeats, so it never runs out and autoplay has nothing to add."))
            AutoplayState.SPOTIFY -> add(Row.Note("Spotify chooses what comes next, in your Spotify app; next asks it to move on."))
            AutoplayState.WAITING -> add(Row.Note("Looking for songs like the last one…"))
            AutoplayState.NOTHING -> add(Row.Note("Nothing lined up. ${k(KeyAction.REFRESH_SUGGESTIONS)} looks again."))
            AutoplayState.LATER -> add(Row.Note("When the queue is nearly over, songs like its last one are lined up here."))
        }
    }

    private fun shuffleUpcoming(tui: Tui) {
        if (tui.state.queue.state.value.upNext.size < 2) return tui.toast("Nothing to shuffle: fewer than two songs are next", Row.Tone.QUIET)
        tui.state.shuffleUpcoming()
        tui.toast("Shuffled what is next")
    }

    private fun clearUpcoming(tui: Tui) {
        val next = tui.state.queue.state.value.upNext.size
        if (next == 0) return tui.toast("Nothing is next in the queue", Row.Tone.QUIET)
        tui.overlays.addLast(
            Overlay.Confirm("Clear what is next?", if (next == 1) "The song after this one leaves the queue." else "The $next songs after this one leave the queue.") {
                tui.state.clearUpcoming()
            },
        )
    }

    /** Core says how it went -- saved, or why not -- as a library notice, which arrives as a toast. */
    private fun saveQueue(tui: Tui) {
        if (tui.state.queue.state.value.tracks.isEmpty()) return tui.toast("The queue is empty, so there is nothing to save", Row.Tone.QUIET)
        tui.overlays.addLast(
            Overlay.Prompt("Save the queue", "A name for the playlist. It is kept in Noctorium on this computer.") { title ->
                tui.state.saveQueueAsPlaylist(title)
            },
        )
    }

    /**
     * Forgets autoplay's songs so they are looked for again: at once when the queue is nearly over, which is
     * when core looks, or else once it is. Off or repeating, it says why nothing would come.
     */
    private fun refreshSuggestions(tui: Tui) {
        val queue = tui.state.queue.state.value
        when (AutoplayState.of(queue, tui.state.settings.value.preferences.autoplay)) {
            AutoplayState.OFF -> tui.toast("Autoplay is off: Settings › When the queue runs out turns it on", Row.Tone.QUIET)
            AutoplayState.REPEATING -> tui.toast("The queue repeats, so autoplay has nothing to add", Row.Tone.QUIET)
            else -> {
                tui.state.refreshSuggestions()
                val nearEnd = queue.tracks.isNotEmpty() && queue.currentIndex >= queue.tracks.lastIndex - 1
                tui.toast(if (nearEnd) "Looking again for songs like the last one…" else "Autoplay looks again once the queue is nearly over")
            }
        }
    }

    /** The queue down to the song playing, alone; what came before it and what was to come both go, and it plays on. */
    private fun clearAllButCurrent(tui: Tui) {
        val queue = tui.state.queue.state.value
        val current = queue.current ?: return tui.toast("Nothing is playing, so there is no song to keep", Row.Tone.QUIET)
        val others = queue.tracks.size - 1
        if (others == 0) return tui.toast("This song is all the queue has", Row.Tone.QUIET)
        tui.overlays.addLast(
            Overlay.Confirm("Clear all but this song?", if (others == 1) "One other song leaves the queue; ${current.title} plays on." else "The $others other songs leave the queue; ${current.title} plays on.") {
                tui.state.clearAllButCurrent()
            },
        )
    }

    private fun clearQueue(tui: Tui) =
        tui.overlays.addLast(Overlay.Confirm("Clear the queue?", "Playback stops too.") { tui.state.clearQueue() })

    private fun downloadRows(tui: Tui): List<Row> = buildList {
        val downloads = tui.state.downloadState.value
        if (downloads.active.isNotEmpty()) {
            add(Row.Header("Downloading"))
            downloads.active.forEach { job ->
                val bar = progress(job.progress, 20)
                val status = when (job.stage) {
                    DownloadStage.QUEUED -> "waiting"
                    DownloadStage.DOWNLOADING -> "$bar ${(job.progress * 100).toInt()}%"
                    DownloadStage.FAILED -> job.detail ?: "failed"
                }
                add(
                    Row.Action(
                        job.track.title,
                        value = status,
                        tone = if (job.stage == DownloadStage.FAILED) Row.Tone.BAD else Row.Tone.NORMAL,
                        run = { tui.state.cancelDownload(job.track.queueKey) },
                    ),
                )
            }
            add(Row.Gap)
        }
        val tracks = downloads.entries.map { it.toTrack() }
        if (tracks.isNotEmpty()) {
            add(Row.Header("Kept to play offline", "${tracks.size}"))
            tracks.forEach { add(Row.Song(it, tracks, PlaybackOrigin.LIBRARY)) }
        } else if (downloads.active.isEmpty()) {
            add(Row.Note("Nothing kept yet. Press ${tui.key(KeyAction.DOWNLOAD)} on a track to keep it for when there is no connection."))
        }
    }

    fun progress(value: Float, width: Int): String {
        val filled = (value.coerceIn(0f, 1f) * width).toInt()
        return "━".repeat(filled) + "─".repeat(width - filled)
    }

    // --- Keys ---

    fun searchBox(tui: Tui, canvas: Canvas, x: Int, y: Int, w: Int) {
        val p = tui.palette
        if (p.skinned) return skinnedSearchBox(tui, canvas, x, y, w)
        val focused = tui.searchFocused
        val field = p.card
        canvas.box(x, y, w, 3, if (focused) p.accent else p.line, field)
        canvas.write(x + 2, y + 1, "⌕", if (focused) p.accent else p.subtext, field, BOLD)
        if (tui.searchText.isEmpty()) {
            canvas.write(x + 4, y + 1, "Songs, artists, playlists — or paste a link", p.faint, field, ITALIC, max = w - 6)
        } else {
            val shown = tui.searchText.takeLast(w - 8)
            val used = canvas.write(x + 4, y + 1, shown, p.text, field, max = w - 7)
            if (focused) canvas.set(x + 4 + used, y + 1, "▏", p.accent, field, BOLD)
        }
        tui.clickTargets += Tui.ClickTarget(x, y, w, 3) { tui.searchFocused = true }
        bang(tui, canvas, x + w - 2, y + 1, field)
        // The service chips, Tab cycles them; a bang typed lights its service's chip instead.
        var cx = x + 1
        val names = modeNames(tui.state.ui.value.activeSearchMode, w - 2, perChip = 3)
        SearchMode.entries.forEach { mode ->
            val active = tui.state.ui.value.activeSearchMode == mode
            val label = " ${names.getValue(mode)} "
            val used = canvas.write(cx, y + 3, label, if (active) p.onAccent else p.subtext, if (active) p.accent else null, if (active) BOLD else 0)
            val target = mode
            tui.clickTargets += Tui.ClickTarget(cx, y + 3, used, 1) { tui.state.setSearchMode(target) }
            cx += used + 1
        }
    }

    /**
     * The search box as the Windows themes draw it: a white field sunk into the face, and the services to ask as a
     * row of radio buttons under it.
     */
    private fun skinnedSearchBox(tui: Tui, canvas: Canvas, x: Int, y: Int, w: Int) {
        val p = tui.palette
        val focused = tui.searchFocused
        Skin.well(canvas, p, x + 1, y + 1, w - 2, 1, foot = true)
        canvas.write(x + 2, y + 1, "⌕", if (focused) p.accent else Skin.greyText(p), null, BOLD)
        if (tui.searchText.isEmpty()) {
            canvas.write(x + 4, y + 1, "Songs, artists, playlists — or paste a link", Skin.greyText(p), null, ITALIC, max = w - 6)
        } else {
            val used = canvas.write(x + 4, y + 1, tui.searchText.takeLast(w - 8), Skin.text(p), null, max = w - 7)
            if (focused) canvas.set(x + 4 + used, y + 1, "▏", Skin.text(p), null, BOLD)
        }
        tui.clickTargets += Tui.ClickTarget(x, y, w, 3) { tui.searchFocused = true }
        bang(tui, canvas, x + w - 2, y + 1, Skin.window(p))
        var cx = x + 1
        val names = modeNames(tui.state.ui.value.activeSearchMode, w - 2, perChip = 5)
        SearchMode.entries.forEach { mode ->
            val active = tui.state.ui.value.activeSearchMode == mode
            Skin.radio(canvas, p, cx, y + 3, active)
            val used = 2 + canvas.write(cx + 2, y + 3, names.getValue(mode), Skin.text(p), null, if (active) BOLD else 0)
            val target = mode
            tui.clickTargets += Tui.ClickTarget(cx, y + 3, used, 1) { tui.state.setSearchMode(target) }
            cx += used + 3
        }
    }

    /**
     * What each search mode's chip says across [room] cells, each taking [perChip] more than its words: every one by
     * its name while they all fit, and otherwise the one in force by its name and the rest by their badges' letters --
     * ten services' names do not fit across most terminals.
     */
    internal fun modeNames(active: SearchMode, room: Int, perChip: Int): Map<SearchMode, String> {
        val full = SearchMode.entries.associateWith { it.displayName }
        if (full.values.sumOf { Canvas.displayWidth(it) + perChip } <= room) return full
        return SearchMode.entries.associateWith { mode ->
            if (mode == active) mode.displayName
            else ProviderType.entries.firstOrNull { it.name == mode.name }?.badge() ?: mode.displayName
        }
    }

    /**
     * The bang in force, at the right end of the search box ending before [right]: "!sc → SoundCloud", so it is
     * plain where this one search goes whatever the chips below say.
     */
    private fun bang(tui: Tui, canvas: Canvas, right: Int, y: Int, field: Rgb) {
        val p = tui.palette
        val ui = tui.state.ui.value
        val bang = ui.searchBang ?: return
        val label = " ${bang.typed} → ${bang.mode.displayName} "
        if (p.skinned) canvas.writeRight(right, y, label, Skin.selectionText(p), Skin.selection(p), BOLD)
        else canvas.writeRight(right, y, label, p.onAccent, p.accent, BOLD)
    }

    /** Keys while typing in the search box. True when the key was the box's. */
    fun searchInput(tui: Tui, input: Input): Boolean {
        when (input) {
            is Input.Key -> when (input.key) {
                Keys.ENTER, Keys.DOWN -> {
                    tui.searchFocused = false
                    val text = tui.searchText.trim()
                    if (input.key == Keys.ENTER && looksLikeLink(text)) {
                        tui.state.openLink(text)
                        tui.toast("Opening the link…")
                    } else if (text.isNotEmpty()) {
                        tui.state.search(text)
                    }
                    return true
                }
                Keys.ESCAPE -> { tui.searchFocused = false; return true }
                Keys.BACKSPACE -> {
                    if (tui.searchText.isNotEmpty()) {
                        tui.searchText = tui.searchText.substring(0, tui.searchText.offsetByCodePoints(tui.searchText.length, -1))
                        if (!looksLikeLink(tui.searchText)) tui.state.search(tui.searchText)
                    }
                    return true
                }
                Keys.TAB -> { cycleSearchMode(tui); return true }
                else -> return false
            }
            is Input.Text -> {
                if (input.char == "^u") { tui.searchText = ""; tui.state.search(""); return true }
                if (input.char.startsWith("^") && input.char.length == 2) return false
                if (input.alt) return false
                tui.searchText += input.char
                // Search as it is typed: core waits for a pause in the typing before it asks anybody.
                if (!looksLikeLink(tui.searchText)) tui.state.search(tui.searchText)
                tui.list("SEARCH").selected = 0
                return true
            }
            else -> return false
        }
    }

    private fun cycleSearchMode(tui: Tui) {
        val modes = SearchMode.entries
        tui.state.setSearchMode(modes[(tui.state.ui.value.searchMode.ordinal + 1) % modes.size])
    }

    /** Whether what was typed is an address to open rather than words to look for. */
    fun looksLikeLink(text: String) = text.startsWith("http://") || text.startsWith("https://") ||
        text.startsWith("music.youtube.com") || text.startsWith("soundcloud.com") || text.startsWith("youtu.be") ||
        // Bandcamp's addresses are the artist's own, artist.bandcamp.com/album/…, and pasted without the https.
        ('/' in text && text.substringBefore('/').endsWith(".bandcamp.com"))

    fun handle(tui: Tui, input: Input): Boolean {
        if (tui.page == Page.NOW_PLAYING) return NowPlaying.handle(tui, input)
        if (tui.page == Page.SETTINGS && !tui.keysOpen) {
            // The settings search: its box has the keys while it is being typed in; the search key opens it.
            if (tui.settingsSearchFocused && SettingsIndex.input(tui, input)) return true
            if (input is Input.Text && tui.keys.matches(input.char, KeyAction.SEARCH)) { SettingsIndex.open(tui); return true }
            if (tui.settingsQuery != null && input is Input.Key && input.key == Keys.ESCAPE) { SettingsIndex.close(tui); return true }
        }
        val rows = rows(tui)
        val list = tui.list(key(tui))
        list.clamp(rows)
        val row = rows.getOrNull(list.selected)
        val pageSize = (tui.screen.height - 10).coerceAtLeast(3)
        if (input is Input.Key) {
            when (input.key) {
                Keys.UP -> {
                    val first = list.selected <= rows.indexOfFirst { it.selectable }
                    when {
                        tui.page == Page.SEARCH && first -> tui.searchFocused = true
                        searchingSettings(tui) && first -> tui.settingsSearchFocused = true
                        else -> list.move(rows, -1)
                    }
                    return true
                }
                Keys.DOWN -> { list.move(rows, 1); return true }
                Keys.PAGE_UP -> { list.move(rows, -pageSize); return true }
                Keys.PAGE_DOWN -> { list.move(rows, pageSize); return true }
                Keys.HOME -> { list.toEnd(rows, false); return true }
                Keys.END -> { list.toEnd(rows, true); return true }
                Keys.ENTER -> { row?.let { activate(tui, it) }; return true }
                Keys.ESCAPE, Keys.BACKSPACE -> {
                    if (tui.page == Page.LIBRARY && tui.libraryOpen) {
                        tui.libraryOpen = false
                        tui.state.closePlaylist()
                        tui.state.closeLocalPlaylist()
                        return true
                    }
                    if (tui.page == Page.SETTINGS && tui.keysOpen) {
                        tui.keysOpen = false
                        return true
                    }
                    return input.key == Keys.BACKSPACE
                }
                Keys.DELETE -> if (row is Row.Action && row.remove != null) { row.remove.invoke(); return true }
                Keys.LEFT, Keys.RIGHT -> {
                    if (row is Row.Action && row.step != null) {
                        row.step.invoke(if (input.key == Keys.RIGHT) 1 else -1)
                        return true
                    }
                    return false
                }
                Keys.TAB -> if (tui.page == Page.SEARCH) { cycleSearchMode(tui); return true }
                else -> Unit
            }
        }
        if (input is Input.Text) {
            val keys = tui.keys
            if (row is Row.Song && Tracks.handle(tui, row, input.char)) return true
            // The playlist key on a playlist does nothing, rather than reaching whatever is bound everywhere.
            if (row is Row.PlaylistItem && keys.matches(input.char, KeyAction.ADD_TO_PLAYLIST)) return true
            if (tui.page == Page.LIBRARY && Tracks.playlistKeys(tui, input.char)) return true
            if (tui.page == Page.QUEUE) {
                when (keys.action(input.char, KeyScope.QUEUE)) {
                    KeyAction.CLEAR_QUEUE -> clearQueue(tui)
                    KeyAction.SHUFFLE_UPCOMING -> shuffleUpcoming(tui)
                    KeyAction.CLEAR_UPCOMING -> clearUpcoming(tui)
                    KeyAction.SAVE_QUEUE -> saveQueue(tui)
                    KeyAction.REFRESH_SUGGESTIONS -> refreshSuggestions(tui)
                    KeyAction.CLEAR_ALL_BUT_CURRENT -> clearAllButCurrent(tui)
                    else -> return false
                }
                return true
            }
            if (tui.page == Page.DOWNLOADS && keys.matches(input.char, KeyAction.DELETE_ALL_DOWNLOADS)) {
                tui.overlays.addLast(Overlay.Confirm("Delete every kept track?", "They can be downloaded again any time.") { tui.state.deleteAllDownloads() })
                return true
            }
            if (tui.page == Page.HOME && keys.matches(input.char, KeyAction.REFRESH_HOME)) {
                tui.state.refreshHome()
                tui.toast("Refreshing your home…")
                return true
            }
        }
        return false
    }

    private fun activate(tui: Tui, row: Row) {
        val state = tui.state
        when (row) {
            is Row.Song -> Tracks.play(tui, row)
            is Row.PlaylistItem -> {
                tui.page = Page.LIBRARY
                tui.libraryOpen = true
                state.openPlaylist(row.playlist)
            }
            is Row.LocalItem -> {
                tui.page = Page.LIBRARY
                tui.libraryOpen = true
                state.openLocalPlaylist(row.playlist)
            }
            is Row.Action -> row.run()
            else -> Unit
        }
    }

    fun scroll(tui: Tui, by: Int) {
        if (tui.page == Page.NOW_PLAYING) {
            if (tui.preferences.nowPlaying == TuiNowPlaying.PLAYLIST) PlaylistLayout.scroll(tui, by) else NowPlaying.scroll(by)
            return
        }
        val rows = rows(tui)
        tui.list(key(tui)).move(rows, by)
    }

    fun click(tui: Tui, x: Int, y: Int) {
        if (tui.page == Page.NOW_PLAYING) return
        val index = tui.listView.rowAt(y) ?: return
        if (x < tui.listView.left || x >= tui.listView.left + tui.listView.width) return
        val rows = rows(tui)
        val row = rows.getOrNull(index) ?: return
        if (!row.selectable) return
        val list = tui.list(key(tui))
        if (tui.page == Page.SEARCH) tui.searchFocused = false
        if (tui.page == Page.SETTINGS) tui.settingsSearchFocused = false
        if (list.selected == index) activate(tui, row) else list.selected = index
    }
}

/** What can be done to a track wherever it is listed. */
object Tracks {
    /** The artist of [track], opened in the library as their songs, from their page on the song's service. */
    internal fun goToArtist(tui: Tui, track: app.noctorium.domain.Track) {
        if (track.artistLine.isBlank() || track.provider == ProviderType.RADIO || track.provider == ProviderType.LOCAL) {
            tui.toast("No artist to open", Row.Tone.WARN)
            return
        }
        tui.page = Page.LIBRARY
        tui.libraryOpen = true
        tui.state.openArtistOf(track)
    }

    fun play(tui: Tui, row: Row.Song) {
        val state = tui.state
        when {
            // One of autoplay's songs: it and those before it join the queue, and it plays.
            row.suggestion != null -> state.playSuggestion(row.suggestion)
            row.queueIndex != null -> state.jumpToQueueItem(row.queueIndex)
            row.inPlaylist != null -> state.playPlaylist(row.inPlaylist, startAt = row.track)
            row.inLocalPlaylist != null -> state.playLocalPlaylist(row.inLocalPlaylist, startAt = row.track)
            tui.page == Page.DOWNLOADS -> state.playDownloads(row.track)
            // A song from Home or a search plays as the listener chose: a radio started from it, or the songs around it.
            row.origin == PlaybackOrigin.HOME -> state.playFromHome(row.track, row.list)
            row.origin == PlaybackOrigin.SEARCH -> state.playFromSearch(row.track, row.list)
            else -> state.play(row.track, row.origin, row.list)
        }
    }

    fun handle(tui: Tui, row: Row.Song, key: String): Boolean {
        val state = tui.state
        val track = row.track
        val action = tui.keys.action(key, KeyScope.TRACK)
        // One of autoplay's songs is not in the queue yet: adding it keeps it there, taking it out drops it, and
        // the rest keep autoplay's order.
        if (row.suggestion != null) when (action) {
            KeyAction.ADD_TO_QUEUE -> { state.keepSuggestion(row.suggestion); tui.toast("Kept in the queue: ${track.title}"); return true }
            KeyAction.PLAY_NEXT -> { state.removeSuggestion(row.suggestion); state.playNext(track); tui.toast("Playing next: ${track.title}"); return true }
            KeyAction.REMOVE -> { state.removeSuggestion(row.suggestion); return true }
            KeyAction.MOVE_DOWN, KeyAction.MOVE_UP -> {
                tui.toast("Autoplay's songs keep their order; ${tui.key(KeyAction.ADD_TO_QUEUE)} keeps one in the queue", Row.Tone.QUIET)
                return true
            }
            else -> Unit
        }
        when (action) {
            KeyAction.ADD_TO_QUEUE -> { state.addToQueue(track); tui.toast("Added to the queue: ${track.title}") }
            KeyAction.PLAY_NEXT -> { state.playNext(track); tui.toast("Playing next: ${track.title}") }
            KeyAction.LIKE -> tui.like(track)
            KeyAction.DOWNLOAD -> if (!state.canKeep(track)) notKept(tui, track) else { state.downloadTrack(track); tui.toast("Downloading ${track.title}…") }
            KeyAction.SAVE_MP3 -> when {
                !state.canKeep(track) -> notKept(tui, track)
                state.canSaveAsMp3() -> { state.exportTrack(track); tui.toast("Saving ${track.title} as an MP3…") }
                else -> tui.toast("Saving as MP3 needs mpv", Row.Tone.WARN)
            }
            KeyAction.COPY_LINK -> state.copyTrackLink(track)
            KeyAction.OPEN_PAGE -> state.openExternalUrl(track.pageUrl)
            KeyAction.GO_TO_ARTIST -> goToArtist(tui, track)
            KeyAction.PIN -> { val pinned = state.isPinned(track); state.togglePin(track); tui.toast(if (pinned) "Unpinned from Home" else "Pinned to Home") }
            KeyAction.ADD_TO_PLAYLIST -> tui.overlays.addLast(addToPlaylist(tui, track))
            KeyAction.REMOVE -> remove(tui, row)
            KeyAction.MOVE_DOWN -> move(tui, row, 1)
            KeyAction.MOVE_UP -> move(tui, row, -1)
            else -> return false
        }
        return true
    }

    /**
     * What the download and save keys say on a track that may not be kept (see AppState.canKeep): Bandcamp's,
     * streamed to be heard on the way to being bought. Said here rather than left to core, which would refuse as well, so that "Downloading…" is never
     * shown for a download that is not going to happen.
     */
    @Suppress("UNUSED_PARAMETER")
    fun notKept(tui: Tui, track: Track) = tui.toast(
        "Bandcamp's songs are for listening here; to keep one, buy it on its page (${tui.key(KeyAction.OPEN_PAGE)} opens it)",
        Row.Tone.WARN,
        6,
    )

    private fun remove(tui: Tui, row: Row.Song) {
        val state = tui.state
        val track = row.track
        when {
            row.queueIndex != null -> state.removeQueueItem(row.queueIndex)
            row.inLocalPlaylist != null -> state.removeTrackFromPlaylist(row.inLocalPlaylist.id, track.queueKey)
            row.inPlaylist != null && row.inPlaylist.editableOnService() -> tui.overlays.addLast(
                Overlay.Confirm("Take \"${track.title}\" out of ${row.inPlaylist.title}?", "This changes the playlist on ${row.inPlaylist.provider.displayName}.") {
                    when (row.inPlaylist.provider) {
                        ProviderType.SOUNDCLOUD -> state.removeTrackFromSoundCloudPlaylist(row.inPlaylist.id, track.id)
                        else -> state.removeTrackFromYouTubePlaylist(row.inPlaylist.id, track.id)
                    }
                },
            )
            tui.page == Page.DOWNLOADS -> state.deleteDownload(track.queueKey)
            else -> tui.toast("Nothing to remove it from here", Row.Tone.QUIET)
        }
    }

    private fun move(tui: Tui, row: Row.Song, by: Int) {
        val state = tui.state
        val list = tui.lists.values
        when {
            row.queueIndex != null -> {
                val to = row.queueIndex + by
                if (to in state.queue.state.value.tracks.indices && to > state.queue.state.value.currentIndex) {
                    state.moveQueueItem(row.queueIndex, to)
                    list.forEach { it.selected += by }
                }
            }
            row.inLocalPlaylist != null && row.playlistIndex != null -> {
                val to = row.playlistIndex + by
                if (to in row.inLocalPlaylist.tracks.indices) {
                    state.moveInLocalPlaylist(row.inLocalPlaylist.id, row.playlistIndex, to)
                    tui.list(currentKey(tui)).selected += by
                }
            }
            row.inPlaylist != null && row.playlistIndex != null && row.inPlaylist.provider != ProviderType.SOUNDCLOUD && row.inPlaylist.editableOnService() -> {
                val to = row.playlistIndex + by
                if (to in row.inPlaylist.tracks.indices) {
                    state.moveInYouTubePlaylist(row.playlistIndex, to)
                    tui.list(currentKey(tui)).selected += by
                }
            }
            else -> tui.toast("This list cannot be reordered", Row.Tone.QUIET)
        }
    }

    private fun currentKey(tui: Tui): String =
        "library:" + (tui.state.library.value.openLocalPlaylist?.id ?: tui.state.library.value.openPlaylist?.playlistKey)

    fun addToPlaylist(tui: Tui, track: Track): Overlay {
        val state = tui.state
        val library = state.library.value
        val sameService = library.playlists.filter { playlist ->
            playlist.editableOnService() && when (track.provider) {
                ProviderType.SOUNDCLOUD -> playlist.provider == ProviderType.SOUNDCLOUD
                ProviderType.YOUTUBE_MUSIC, ProviderType.YOUTUBE_VIDEO -> playlist.provider != ProviderType.SOUNDCLOUD
                else -> false
            }
        }
        val options = buildList<Pair<String, () -> Unit>> {
            sameService.forEach { playlist ->
                add("${playlist.provider.badge()}  ${playlist.title}" to {
                    state.addTrackToPlaylist(playlist, track)
                    tui.toast("Added to ${playlist.title}", Row.Tone.GOOD)
                })
            }
            library.madeHere.filter { it.smart == null }.forEach { playlist ->
                add("♪   ${playlist.title}" to {
                    state.addTrackToPlaylist(playlist.id, track)
                    tui.toast("Added to ${playlist.title}", Row.Tone.GOOD)
                })
            }
            if (track.provider in setOf(ProviderType.SOUNDCLOUD, ProviderType.YOUTUBE_MUSIC, ProviderType.YOUTUBE_VIDEO)) {
                add("+   New playlist on ${track.provider.displayName}…" to { newPlaylist(tui, track, track.provider) })
            }
            add("+   New playlist on this computer…" to { newPlaylist(tui, track, null) })
        }
        return Overlay.Picker("Add to a playlist", options, if (!library.loaded) "Your playlists are still loading." else null)
    }

    fun newPlaylist(tui: Tui, track: Track?, provider: ProviderType? = null) {
        val state = tui.state
        if (provider == null && track == null) {
            // From the library: which kind first.
            tui.overlays.addLast(
                Overlay.Picker(
                    "New playlist",
                    listOf(
                        "On YouTube Music" to { newPlaylist(tui, null, ProviderType.YOUTUBE_MUSIC) },
                        "On SoundCloud" to { newPlaylist(tui, null, ProviderType.SOUNDCLOUD) },
                        "On this computer only" to { prompt(tui, null, null) },
                    ),
                ),
            )
            return
        }
        prompt(tui, track, provider)
    }

    private fun prompt(tui: Tui, track: Track?, provider: ProviderType?) {
        val state = tui.state
        tui.overlays.addLast(
            Overlay.Prompt(
                if (provider != null) "New playlist on ${provider.displayName}" else "New playlist on this computer",
                if (provider != null) "Private to begin with; V on it makes it public." else "Kept in Noctorium on this computer.",
            ) { title ->
                if (title.isBlank()) return@Prompt
                if (provider != null) {
                    state.createPlaylist(title, provider, listOfNotNull(track))
                } else {
                    state.createPlaylist(title, track)
                }
                tui.toast("Made \"$title\"", Row.Tone.GOOD)
            },
        )
    }

    /** R, V and D on the library page: rename, public or private, delete, for the open playlist or the one chosen. */
    fun playlistKeys(tui: Tui, key: String): Boolean {
        val state = tui.state
        val library = state.library.value
        val rows = Pages.rows(tui)
        val selected = rows.getOrNull(tui.list(if (tui.libraryOpen) currentKey(tui) else "LIBRARY").selected)
        val local = if (tui.libraryOpen) library.openLocalPlaylist else (selected as? Row.LocalItem)?.playlist
        val service: Playlist? = if (tui.libraryOpen) library.openPlaylist?.takeIf { library.openLocalPlaylist == null } else (selected as? Row.PlaylistItem)?.playlist
        val action = tui.keys.action(key, KeyScope.LIBRARY)
        if (local?.isLikes == true && (action == KeyAction.RENAME_PLAYLIST || action == KeyAction.DELETE_PLAYLIST)) {
            tui.toast("Likes stays as it is: take songs out of it with ${tui.key(KeyAction.LIKE)}", Row.Tone.WARN)
            return true
        }
        when (action) {
            KeyAction.NEW_PLAYLIST -> { newPlaylist(tui, null); return true }
            KeyAction.SHUFFLE_PLAYLIST -> {
                val playlist = service ?: return false
                if (!state.queue.state.value.shuffleEnabled) state.toggleShuffle()
                state.playPlaylist(playlist)
                return true
            }
            KeyAction.RENAME_PLAYLIST -> {
                if (local != null) {
                    tui.overlays.addLast(Overlay.Prompt("Rename", "A new name for this playlist.", local.title) { if (it.isNotBlank()) state.renamePlaylist(local.id, it) })
                    return true
                }
                val playlist = service?.takeIf { it.editableOnService() } ?: return false
                tui.overlays.addLast(
                    Overlay.Prompt("Rename", "Renamed on ${playlist.provider.displayName} too.", playlist.title) { title ->
                        if (title.isBlank()) return@Prompt
                        when (playlist.provider) {
                            ProviderType.SOUNDCLOUD -> state.renameSoundCloudPlaylist(playlist.id, title)
                            else -> state.renameYouTubePlaylist(playlist.id, title)
                        }
                    },
                )
                return true
            }
            KeyAction.PLAYLIST_VISIBILITY -> {
                val playlist = service?.takeIf { it.editableOnService() } ?: return false
                val makePublic = playlist.isPublic != true
                when (playlist.provider) {
                    ProviderType.SOUNDCLOUD -> state.setSoundCloudPlaylistVisibility(playlist.id, makePublic)
                    else -> state.setYouTubePlaylistVisibility(playlist.id, makePublic)
                }
                tui.toast(if (makePublic) "Making it public…" else "Making it private…")
                return true
            }
            KeyAction.DELETE_PLAYLIST -> {
                if (local != null) {
                    tui.overlays.addLast(Overlay.Confirm("Delete \"${local.title}\"?", "It is only on this computer.") {
                        state.deletePlaylist(local.id)
                        tui.libraryOpen = false
                    })
                    return true
                }
                val playlist = service?.takeIf { it.editableOnService() } ?: return false
                tui.overlays.addLast(
                    Overlay.Confirm("Delete \"${playlist.title}\"?", "It is deleted from ${playlist.provider.displayName}, not only from here.") {
                        when (playlist.provider) {
                            ProviderType.SOUNDCLOUD -> state.deleteSoundCloudPlaylist(playlist.id)
                            else -> state.deleteYouTubePlaylist(playlist.id)
                        }
                        tui.libraryOpen = false
                        state.closePlaylist()
                    },
                )
                return true
            }
            else -> Unit
        }
        return false
    }
}

/** The lyrics provider's status, as a mark on its chip. */
fun LyricsProviderStatus.mark(): String = when (this) {
    LyricsProviderStatus.SEARCHING -> "…"
    LyricsProviderStatus.FOUND -> "✓"
    LyricsProviderStatus.LINK_ONLY -> "↗"
    LyricsProviderStatus.NOT_FOUND -> "·"
    LyricsProviderStatus.NEEDS_KEY -> "×"
    LyricsProviderStatus.ERROR -> "!"
}
