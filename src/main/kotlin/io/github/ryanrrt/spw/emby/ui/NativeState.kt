package io.github.ryanrrt.spw.emby.ui

import androidx.compose.runtime.*
import io.github.ryanrrt.spw.emby.AppSession
import io.github.ryanrrt.spw.emby.credentials.CredentialStore
import io.github.ryanrrt.spw.emby.i18n.I18n
import io.github.ryanrrt.spw.emby.model.EmbyModels
import io.github.ryanrrt.spw.emby.net.EmbyClient
import io.github.ryanrrt.spw.emby.sync.NativeLibraryPort
import io.github.ryanrrt.spw.emby.sync.SyncStateStore
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.Future

/** 页面状态与 IO 分离；支持原生曲库同步控制台、双向同步设置、定时增量同步、歌词开关、缓存可视化与在线快览。 */
class NativeState(val session: AppSession, private val store: CredentialStore) : AutoCloseable {
    var address by mutableStateOf("")
    var username by mutableStateOf("")
    var password by mutableStateOf("")
    var allowHttp by mutableStateOf(false)
    var serverSummary by mutableStateOf("")
    var query by mutableStateOf("")
    var error by mutableStateOf(false)
    var credentialError by mutableStateOf(false)
    var credentialSaving by mutableStateOf(false)
    var accountExpanded by mutableStateOf(false)
    var restoring by mutableStateOf(true)
    var credentialOverride by mutableStateOf<String?>(null)
    var customSelectionTitle by mutableStateOf<String?>(null)
    var selectedCollectionId by mutableStateOf("")
    val showAccount: Boolean
        get() = !restoring && (!connected || accountExpanded)

    var statusOverride by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)
    var connected by mutableStateOf(false)
    var showQuickBrowse by mutableStateOf(false)
    var mode by mutableStateOf("albums")
    var albumSort by mutableStateOf(EmbyModels.AlbumSort.NAME)
    var libraries by mutableStateOf<List<EmbyModels.Library>>(listOf(EmbyModels.Library.ALL))
    var selectedLibrary by mutableStateOf(EmbyModels.Library.ALL)
    var collections by mutableStateOf<List<EmbyModels.Collection>>(emptyList())
    var songs by mutableStateOf<List<EmbyModels.Song>>(emptyList())
    var selected by mutableStateOf(-1)
    var more by mutableStateOf(false)

    // 原生曲库同步控制台状态
    var syncing by mutableStateOf(false)
    var syncError by mutableStateOf(false)
    var syncOverride by mutableStateOf<String?>(null)
    var syncedTracksCount by mutableStateOf(0)
    var syncedArtistsCount by mutableStateOf(0)
    var syncedPlaylistsCount by mutableStateOf(0)
    var lastSyncEpochMs by mutableStateOf(0L)
    var autoSyncOnStartup by mutableStateOf(true)
    var autoSyncIntervalMinutes by mutableStateOf(0)
    var syncArtistCovers by mutableStateOf(true)
    var syncFavoritesAsPlaylist by mutableStateOf(true)
    var syncRecentAsPlaylist by mutableStateOf(false)
    var enableEmbyLyrics by mutableStateOf(true)
    var enableAdminActions by mutableStateOf(false)
    var isEmbyAdmin by mutableStateOf(false)
    var refreshingEmbyLibrary by mutableStateOf(false)
    var bidirectionalSync by mutableStateOf(true)
    var autoPushNewPlaylists by mutableStateOf(false)
    var selectedSyncLibraryIds by mutableStateOf<Set<String>>(emptySet())
    var pushablePlaylists by mutableStateOf<List<NativeLibraryPort.PlaylistRecord>>(emptyList())
    var pushingPlaylistId by mutableStateOf("")

    // 磁盘缓存占用统计
    var audioCacheBytes by mutableStateOf(0L)
    var artworkCacheBytes by mutableStateOf(0L)
    val audioCacheCapacityBytes: Long = session.audioCacheCapacityBytes()
    val artworkCacheCapacityBytes: Long = session.artworkCacheCapacityBytes()

    private var deviceId = UUID.randomUUID().toString()
    private var offset = 0
    private var searchTerm = ""
    private val requests = ViewRequest()
    private var request: Future<*>? = null
    private val account = Any()
    private var generation = 0L
    private var closed = false
    private val secrets = Executors.newSingleThreadExecutor { r ->
        Thread(r, "emby-credentials").apply { isDaemon = true }
    }

    init {
        refreshSyncSnapshot()
        refreshCacheStats()
        session.onNotice { msg ->
            if (msg != session.compatibility()) {
                statusOverride = msg
            }
        }
        session.onSyncStateChanged {
            if (!closed) {
                refreshSyncSnapshot()
                refreshCacheStats()
                refreshPushablePlaylists()
            }
        }
        val initial = synchronized(account) { generation }
        secrets.execute {
            try {
                store.load().ifPresent { saved ->
                    saved.use {
                        synchronized(account) {
                            if (!closed && generation == initial) {
                                address = it.address()
                                username = it.username()
                                allowHttp = it.allowHttp()
                                deviceId = it.deviceId()
                                restoreSession(
                                    it.address(),
                                    it.deviceId(),
                                    it.userId(),
                                    it.username(),
                                    it.accessTokenString(),
                                    it.allowHttp(),
                                )
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                synchronized(account) {
                    if (!closed && generation == initial) {
                        error = true
                        credentialError = true
                        statusOverride = I18n.current().statusCredRestoreFailed
                        credentialOverride = I18n.current().credentialRestoreFailed
                    }
                }
            } finally {
                synchronized(account) { if (!closed && !busy) restoring = false }
            }
        }
    }

    fun displayStatus(t: I18n.Strings): String {
        val current = statusOverride
        if (current != null) return current
        return if (connected) t.statusConnected(serverSummary) else t.statusWelcome
    }

    fun displayCredentialStatus(t: I18n.Strings): String =
        credentialOverride ?: t.credentialDefaultHint

    fun displaySyncStatus(t: I18n.Strings): String = syncOverride ?: t.syncDefaultHint

    fun displaySelectionTitle(t: I18n.Strings): String {
        val custom = customSelectionTitle
        if (custom != null) return custom
        return when (mode) {
            "playlists" -> t.selectPlaylistHint
            "artists" -> t.selectArtistHint
            "favorites" -> t.tabFavorites
            "search" -> t.searchTitle(searchTerm)
            else -> t.selectAlbumHint
        }
    }

    fun refreshCacheStats() {
        if (closed) return
        try {
            secrets.execute {
                if (closed) return@execute
                val audio = session.audioCacheBytes()
                val art = session.artworkCacheBytes()
                if (!closed) {
                    audioCacheBytes = audio
                    artworkCacheBytes = art
                }
            }
        } catch (_: Exception) {
        }
    }

    fun clearCache() {
        session.clearCache { msg ->
            if (!closed) {
                statusOverride = msg
                refreshCacheStats()
            }
        }
    }

    fun openDataDirectory() {
        val err = session.openDataDirectory()
        if (err != null && !closed) {
            error = true
            statusOverride = err
        }
    }

    fun refreshEmbyLibrary() {
        if (!connected || !isEmbyAdmin || !enableAdminActions || refreshingEmbyLibrary) return
        refreshingEmbyLibrary = true
        syncError = false
        syncOverride = I18n.current().btnRefreshingEmbyLibrary
        session.refreshEmbyLibrary(
            { msg ->
                if (!closed) {
                    refreshingEmbyLibrary = false
                    syncError = false
                    syncOverride = msg
                    statusOverride = msg
                }
            },
            { err ->
                if (!closed) {
                    refreshingEmbyLibrary = false
                    syncError = true
                    syncOverride = err
                    statusOverride = err
                }
            },
        )
    }

    fun refreshSyncSnapshot() {
        val syncStore = session.syncStore()
        synchronized(syncStore) {
            val st = syncStore.snapshot()
            syncedTracksCount = st.tracksBySpwId.size
            syncedArtistsCount = st.artistsByName.size
            syncedPlaylistsCount = st.playlistsBySpwId.size
            lastSyncEpochMs = st.lastSyncEpochMs
            autoSyncOnStartup = st.autoSyncOnStartup
            autoSyncIntervalMinutes = st.autoSyncIntervalMinutes
            syncArtistCovers = st.syncArtistCovers
            syncFavoritesAsPlaylist = st.syncFavoritesAsPlaylist
            syncRecentAsPlaylist = st.syncRecentAsPlaylist
            enableEmbyLyrics = st.enableEmbyLyrics
            enableAdminActions = st.enableAdminActions
            bidirectionalSync = st.bidirectionalSync
            autoPushNewPlaylists = st.autoPushNewPlaylists
            selectedSyncLibraryIds = st.selectedLibraryIds.toSet()
        }
    }

    private fun updateSyncConfig(mutate: (SyncStateStore.State) -> Unit) {
        val syncStore = session.syncStore()
        try {
            synchronized(syncStore) {
                mutate(syncStore.snapshot())
                syncStore.save()
            }
            refreshSyncSnapshot()
            syncError = false
        } catch (e: Exception) {
            syncError = true
            syncOverride = I18n.current().syncConfigSaveFailed
        }
    }

    fun toggleSyncLibrary(libraryId: String) {
        if (syncing) return
        updateSyncConfig { st ->
            if (libraryId.isBlank()) {
                st.selectedLibraryIds.clear()
            } else if (st.selectedLibraryIds.contains(libraryId)) {
                st.selectedLibraryIds.remove(libraryId)
            } else {
                st.selectedLibraryIds.add(libraryId)
            }
        }
    }

    fun setAutoSyncOnStartupOption(enabled: Boolean) {
        updateSyncConfig { it.autoSyncOnStartup = enabled }
    }

    fun setAutoSyncIntervalOption(minutes: Int) {
        val normalized = if (minutes == 30 || minutes == 60) minutes else 0
        updateSyncConfig { it.autoSyncIntervalMinutes = normalized }
    }

    fun setSyncArtistCoversOption(enabled: Boolean) {
        updateSyncConfig { it.syncArtistCovers = enabled }
    }

    fun setSyncFavoritesAsPlaylistOption(enabled: Boolean) {
        updateSyncConfig { it.syncFavoritesAsPlaylist = enabled }
    }

    fun setSyncRecentAsPlaylistOption(enabled: Boolean) {
        updateSyncConfig { it.syncRecentAsPlaylist = enabled }
    }

    fun setEnableEmbyLyricsOption(enabled: Boolean) {
        updateSyncConfig { it.enableEmbyLyrics = enabled }
        session.clearLyricsCache()
    }

    fun setEnableAdminActionsOption(enabled: Boolean) {
        updateSyncConfig { it.enableAdminActions = enabled }
    }

    fun setBidirectionalSyncOption(enabled: Boolean) {
        updateSyncConfig { it.bidirectionalSync = enabled }
    }

    fun setAutoPushNewPlaylistsOption(enabled: Boolean) {
        updateSyncConfig { it.autoPushNewPlaylists = enabled }
    }

    fun syncNow(automatic: Boolean = false) {
        val t = I18n.current()
        if (!connected) {
            syncError = true
            syncOverride = t.errConnectFirst
            return
        }
        if (!session.librarySyncAvailable()) {
            syncError = true
            syncOverride = t.syncBridgeUnavailableBrowseHint
            return
        }
        if (syncing) return
        syncing = true
        syncError = false
        syncOverride = if (automatic) t.syncStartingAuto else t.syncStartingManual
        session.syncNow(
            { progress ->
                if (!closed) syncOverride = progress
            },
            { summary ->
                if (!closed) {
                    syncing = false
                    syncError = false
                    refreshSyncSnapshot()
                    refreshCacheStats()
                    val msg = summary.message()
                    syncOverride = msg
                    statusOverride = msg
                    refreshPushablePlaylists()
                }
            },
            { err ->
                if (!closed) {
                    syncing = false
                    syncError = true
                    syncOverride = err
                    statusOverride = err
                }
            },
        )
    }

    fun clearImportedLibrary() {
        if (syncing || !session.librarySyncAvailable()) return
        syncing = true
        syncError = false
        syncOverride = I18n.current().syncProgressClearing
        session.clearImportedLibrary(
            { progress -> if (!closed) syncOverride = progress },
            {
                if (!closed) {
                    syncing = false
                    syncError = false
                    refreshSyncSnapshot()
                    refreshCacheStats()
                    pushablePlaylists = emptyList()
                    val msg = I18n.current().syncClearedNotice
                    syncOverride = msg
                    statusOverride = msg
                }
            },
            { err ->
                if (!closed) {
                    syncing = false
                    syncError = true
                    syncOverride = err
                    statusOverride = err
                }
            },
        )
    }

    fun refreshPushablePlaylists() {
        if (!session.librarySyncAvailable()) {
            pushablePlaylists = emptyList()
            return
        }
        session.listPushablePlaylists(
            { list -> if (!closed) pushablePlaylists = list },
            { /* 列表读取失败静默忽略，不影响主流程 */ },
        )
    }

    fun pushPlaylist(spwPlaylistId: String) {
        if (!connected || syncing || pushingPlaylistId.isNotEmpty()) return
        pushingPlaylistId = spwPlaylistId
        syncError = false
        syncOverride = I18n.current().syncPushingPlaylist
        session.pushPlaylistToEmby(
            spwPlaylistId,
            { msg ->
                if (!closed) {
                    pushingPlaylistId = ""
                    syncOverride = msg
                    statusOverride = msg
                    refreshSyncSnapshot()
                    refreshPushablePlaylists()
                }
            },
            { err ->
                if (!closed) {
                    pushingPlaylistId = ""
                    syncError = true
                    syncOverride = err
                    statusOverride = err
                }
            },
        )
    }

    private fun invalidate(): Long {
        request?.cancel(true)
        busy = false
        return requests.begin()
    }

    fun login() {
        val secret = password.toCharArray()
        password = ""
        val token = synchronized(account) { ++generation }
        prepareConnectState()
        val a = address.trim()
        val u = username.trim()
        val h = allowHttp
        val dev = deviceId.ifBlank { UUID.randomUUID().toString().also { deviceId = it } }
        session.login(
            a,
            u,
            secret,
            dev,
            h,
            { auth -> onConnected(token, a, dev, h, auth, save = true) },
            { message -> onConnectFailure(token, message) },
        )
    }

    private fun restoreSession(
        addr: String,
        dev: String,
        uid: String,
        uname: String,
        accessToken: String,
        http: Boolean,
    ) {
        val token = synchronized(account) { ++generation }
        prepareConnectState()
        session.restore(
            addr,
            dev,
            uid,
            uname,
            accessToken,
            http,
            { auth -> onConnected(token, addr, dev, http, auth, save = false) },
            { message -> onConnectFailure(token, message) },
        )
    }

    private fun prepareConnectState() {
        error = false
        credentialError = false
        invalidate()
        libraries = listOf(EmbyModels.Library.ALL)
        selectedLibrary = EmbyModels.Library.ALL
        collections = emptyList()
        songs = emptyList()
        selected = -1
        more = false
        connected = false
        isEmbyAdmin = false
        refreshingEmbyLibrary = false
        serverSummary = ""
        busy = true
        statusOverride = I18n.current().statusConnecting
    }

    private fun onConnected(
        token: Long,
        addr: String,
        dev: String,
        http: Boolean,
        auth: EmbyModels.AuthSession,
        save: Boolean,
    ) {
        synchronized(account) {
            if (closed || generation != token) return
            val t = I18n.current()
            connected = true
            restoring = false
            accountExpanded = false
            busy = false
            username = auth.username()
            isEmbyAdmin = auth.administrator()
            serverSummary = auth.summary()
            statusOverride = null
            credentialSaving = save
            credentialOverride = if (save) t.credentialSaving else t.credentialRestored
            if (save) {
                val tokenChars = auth.accessToken().toCharArray()
                secrets.execute {
                    try {
                        store.save(addr, auth.username(), auth.userId(), dev, tokenChars, http)
                        synchronized(account) {
                            if (!closed && generation == token) {
                                credentialSaving = false
                                credentialOverride = I18n.current().credentialSaved
                            }
                        }
                    } catch (e: Exception) {
                        synchronized(account) {
                            if (!closed && generation == token) {
                                credentialSaving = false
                                credentialError = true
                                credentialOverride = I18n.current().credentialSaveFailed
                            }
                        }
                    } finally {
                        tokenChars.fill('\u0000')
                    }
                }
            }
            refreshSyncSnapshot()
            refreshCacheStats()
            loadLibrariesThenBrowse()
            refreshPushablePlaylists()
            if (autoSyncOnStartup && session.librarySyncAvailable()) {
                syncNow(automatic = true)
            } else if (!session.librarySyncAvailable()) {
                syncOverride = t.syncConnectedNoBridge
            }
        }
    }

    private fun onConnectFailure(token: Long, message: String) {
        synchronized(account) {
            if (closed || generation != token) return
            busy = false
            restoring = false
            accountExpanded = true
            error = true
            statusOverride = message
        }
    }

    private fun loadLibrariesThenBrowse() {
        session.request(
            AppSession.Request { c -> c.musicLibraries() },
            { libs ->
                libraries = listOf(EmbyModels.Library.ALL) + libs
                if (libraries.none { it.id() == selectedLibrary.id() }) {
                    selectedLibrary = EmbyModels.Library.ALL
                }
            },
            { /* 音乐库列表加载失败不影响全局浏览 */ },
        )
        browse("albums")
    }

    fun selectLibrary(library: EmbyModels.Library) {
        if (selectedLibrary.id() == library.id()) return
        selectedLibrary = library
        if (mode == "search") search() else browse(mode)
    }

    fun selectAlbumSort(sort: EmbyModels.AlbumSort) {
        if (albumSort == sort && mode == "albums") return
        albumSort = sort
        if (connected) browse("albums")
    }

    fun logout() {
        val token =
            synchronized(account) {
                ++generation
                session.disconnect()
                connected = false
                isEmbyAdmin = false
                refreshingEmbyLibrary = false
                restoring = false
                accountExpanded = true
                credentialError = false
                credentialSaving = true
                error = false
                serverSummary = ""
                credentialOverride = I18n.current().credentialForgetting
                password = ""
                invalidate()
                libraries = listOf(EmbyModels.Library.ALL)
                selectedLibrary = EmbyModels.Library.ALL
                collections = emptyList()
                songs = emptyList()
                pushablePlaylists = emptyList()
                selected = -1
                more = false
                generation
            }
        secrets.execute {
            try {
                store.clear()
                synchronized(account) {
                    if (!closed && generation == token) {
                        credentialSaving = false
                        credentialOverride = I18n.current().credentialForgotten
                        statusOverride = I18n.current().statusLoggedOut
                    }
                }
                refreshCacheStats()
            } catch (e: Exception) {
                synchronized(account) {
                    if (!closed && generation == token) {
                        credentialSaving = false
                        credentialError = true
                        credentialOverride = I18n.current().credentialDeleteFailed
                    }
                }
            }
        }
    }

    private fun <T> load(work: AppSession.Request<T>, apply: (T) -> Unit) {
        error = false
        val token = invalidate()
        more = false
        busy = true
        statusOverride = I18n.current().statusLoading
        request =
            session.request(
                work,
                { value ->
                    if (requests.accept(token)) {
                        busy = false
                        apply(value)
                    }
                },
                { err ->
                    if (requests.accept(token)) {
                        busy = false
                        error = true
                        statusOverride = err
                    }
                },
            )
    }

    fun browse(target: String, append: Boolean = false) {
        if (!connected) {
            statusOverride = I18n.current().errConnectFirst
            return
        }
        val libId = selectedLibrary.id()
        if (!append) {
            mode = target
            customSelectionTitle = null
            selectedCollectionId = ""
            offset = 0
            collections = emptyList()
            songs = emptyList()
            selected = -1
        }
        val start = offset
        if (target == "favorites") {
            load(AppSession.Request { c -> c.favoriteSongs(libId, start) }) { rows ->
                songs = songs + rows
                offset = start + rows.size
                more = rows.size == EmbyClient.PAGE_SIZE
                val t = I18n.current()
                statusOverride =
                    if (songs.isEmpty()) t.statusNoFavorites
                    else t.statusLoadedFavorites(songs.size)
            }
            return
        }
        val sort = albumSort
        load(
            AppSession.Request { c ->
                when (target) {
                    "playlists" -> c.playlists(start)
                    "artists" -> c.artists(libId, start)
                    else -> c.albums(libId, sort, start)
                }
            },
        ) { rows ->
            collections = collections + rows
            offset = start + rows.size
            more = rows.size == EmbyClient.PAGE_SIZE
            statusOverride = I18n.current().statusLoadedItems(collections.size)
        }
    }

    fun open(item: EmbyModels.Collection) {
        val previousMore = more
        val libId = selectedLibrary.id()
        customSelectionTitle = item.name()
        selectedCollectionId = item.id()
        selected = -1
        songs = emptyList()
        load(
            AppSession.Request { c ->
                when (item.kind()) {
                    "playlist" -> c.playlistSongs(item.id())
                    "artist" -> c.artistSongs(item.id(), libId)
                    else -> c.albumSongs(item.id())
                }
            },
        ) { rows ->
            songs = rows
            more = previousMore
            statusOverride = I18n.current().statusItemTrackCount(item.name(), rows.size)
        }
    }

    fun search(append: Boolean = false) {
        if (!connected) {
            statusOverride = I18n.current().errConnectFirst
            return
        }
        val libId = selectedLibrary.id()
        if (!append) {
            searchTerm = query.trim()
            if (searchTerm.isEmpty()) {
                error = true
                statusOverride = I18n.current().statusEnterSearchTerm
                return
            }
            invalidate()
            mode = "search"
            customSelectionTitle = null
            selectedCollectionId = ""
            offset = 0
            collections = emptyList()
            songs = emptyList()
            selected = -1
        }
        val start = offset
        val term = searchTerm
        load(AppSession.Request { c -> c.searchSongs(libId, term, start) }) { rows ->
            songs = songs + rows
            offset = start + rows.size
            more = rows.size == EmbyClient.PAGE_SIZE
            statusOverride = I18n.current().statusLoadedSongs(songs.size)
        }
    }

    fun next() {
        if (mode == "search") search(true) else browse(mode, true)
    }

    fun play() {
        if (selected !in songs.indices) {
            statusOverride = I18n.current().statusSelectSongFirst
            return
        }
        session.play(songs, selected) { statusOverride = it }
    }

    override fun close() {
        synchronized(account) {
            closed = true
            ++generation
            requests.close()
            request?.cancel(true)
            password = ""
            session.onNotice {}
            session.onSyncStateChanged {}
        }
        secrets.shutdown()
    }
}
