package io.github.ryanrrt.spw.emby.ui

import androidx.compose.runtime.*
import io.github.ryanrrt.spw.emby.AppSession
import io.github.ryanrrt.spw.emby.credentials.CredentialStore
import io.github.ryanrrt.spw.emby.model.EmbyModels
import io.github.ryanrrt.spw.emby.net.EmbyClient
import io.github.ryanrrt.spw.emby.sync.NativeLibraryPort
import io.github.ryanrrt.spw.emby.sync.SyncStateStore
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.Future

/** 页面状态与 IO 分离；支持原生曲库同步控制台、双向同步设置、歌单推送与在线快览。 */
class NativeState(val session: AppSession, private val store: CredentialStore) : AutoCloseable {
    var address by mutableStateOf("")
    var username by mutableStateOf("")
    var password by mutableStateOf("")
    var allowHttp by mutableStateOf(false)
    var serverSummary by mutableStateOf("")
    var query by mutableStateOf("")
    var error by mutableStateOf(false)
    var credentialError by mutableStateOf(false)
    var accountExpanded by mutableStateOf(false)
    var restoring by mutableStateOf(true)
    var credentialStatus by mutableStateOf("仅保存 Windows DPAPI 加密会话令牌，不保存明文密码。")
    var selectionTitle by mutableStateOf("选择专辑查看歌曲")
    var selectedCollectionId by mutableStateOf("")
    val showAccount: Boolean
        get() = !restoring && (!connected || accountExpanded)

    var status by mutableStateOf("请输入 Emby 服务器地址和账号，登录后将使用 Windows 加密保存会话。")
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

    // v0.2 原生曲库同步控制台状态
    var syncing by mutableStateOf(false)
    var syncError by mutableStateOf(false)
    var syncStatus by mutableStateOf("连接 Emby 后可将曲库、艺术家头图与歌单直接同步到 SPW 原生曲库。")
    var syncedTracksCount by mutableStateOf(0)
    var syncedArtistsCount by mutableStateOf(0)
    var syncedPlaylistsCount by mutableStateOf(0)
    var lastSyncEpochMs by mutableStateOf(0L)
    var autoSyncOnStartup by mutableStateOf(true)
    var syncArtistCovers by mutableStateOf(true)
    var syncFavoritesAsPlaylist by mutableStateOf(true)
    var bidirectionalSync by mutableStateOf(true)
    var autoPushNewPlaylists by mutableStateOf(false)
    var selectedSyncLibraryIds by mutableStateOf<Set<String>>(emptySet())
    var pushablePlaylists by mutableStateOf<List<NativeLibraryPort.PlaylistRecord>>(emptyList())
    var pushingPlaylistId by mutableStateOf("")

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
        session.onNotice { msg ->
            if (msg != session.compatibility()) {
                status = msg
                if (msg.contains("双向同步") || msg.contains("Emby") && msg.contains("同步")) {
                    refreshSyncSnapshot()
                }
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
                        status = "无法恢复加密凭据，请重新登录 Emby。"
                        credentialStatus = "加密凭据恢复失败，请重新输入账号密码。"
                    }
                }
            } finally {
                synchronized(account) { if (!closed && !busy) restoring = false }
            }
        }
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
            syncArtistCovers = st.syncArtistCovers
            syncFavoritesAsPlaylist = st.syncFavoritesAsPlaylist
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
            syncStatus = "同步配置保存失败，请检查磁盘权限。"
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

    fun setSyncArtistCoversOption(enabled: Boolean) {
        updateSyncConfig { it.syncArtistCovers = enabled }
    }

    fun setSyncFavoritesAsPlaylistOption(enabled: Boolean) {
        updateSyncConfig { it.syncFavoritesAsPlaylist = enabled }
    }

    fun setBidirectionalSyncOption(enabled: Boolean) {
        updateSyncConfig { it.bidirectionalSync = enabled }
    }

    fun setAutoPushNewPlaylistsOption(enabled: Boolean) {
        updateSyncConfig { it.autoPushNewPlaylists = enabled }
    }

    fun syncNow(automatic: Boolean = false) {
        if (!connected) {
            syncError = true
            syncStatus = "请先连接 Emby 服务器"
            return
        }
        if (!session.librarySyncAvailable()) {
            syncError = true
            syncStatus = "当前 SPW 版本的原生曲库桥接不可用，仍可使用「在线快览」播放。"
            return
        }
        if (syncing) return
        syncing = true
        syncError = false
        syncStatus = if (automatic) "启动自动同步中…" else "正在开始 Emby → SPW 原生曲库同步…"
        session.syncNow(
            { progress ->
                if (!closed) syncStatus = progress
            },
            { summary ->
                if (!closed) {
                    syncing = false
                    syncError = false
                    refreshSyncSnapshot()
                    val msg = summary.message()
                    syncStatus = msg
                    status = msg
                    refreshPushablePlaylists()
                }
            },
            { err ->
                if (!closed) {
                    syncing = false
                    syncError = true
                    syncStatus = err
                    status = err
                }
            },
        )
    }

    fun clearImportedLibrary() {
        if (syncing || !session.librarySyncAvailable()) return
        syncing = true
        syncError = false
        syncStatus = "正在清理已导入的 Emby 曲库…"
        session.clearImportedLibrary(
            { progress -> if (!closed) syncStatus = progress },
            {
                if (!closed) {
                    syncing = false
                    syncError = false
                    refreshSyncSnapshot()
                    pushablePlaylists = emptyList()
                    syncStatus = "已清除所有从 Emby 导入的曲目与同步歌单（本地文件未受影响）。"
                    status = syncStatus
                }
            },
            { err ->
                if (!closed) {
                    syncing = false
                    syncError = true
                    syncStatus = err
                    status = err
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
        syncStatus = "正在将 SPW 歌单推送到 Emby…"
        session.pushPlaylistToEmby(
            spwPlaylistId,
            { msg ->
                if (!closed) {
                    pushingPlaylistId = ""
                    syncStatus = msg
                    status = msg
                    refreshSyncSnapshot()
                    refreshPushablePlaylists()
                }
            },
            { err ->
                if (!closed) {
                    pushingPlaylistId = ""
                    syncError = true
                    syncStatus = err
                    status = err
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
        serverSummary = ""
        busy = true
        status = "正在连接 Emby 服务器…"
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
            connected = true
            restoring = false
            accountExpanded = false
            busy = false
            username = auth.username()
            serverSummary = auth.summary()
            status = "已连接：${auth.summary()}"
            credentialStatus = if (save) "正在加密保存 Emby 会话令牌…" else "已恢复此设备保存的 Emby 会话。"
            if (save) {
                val tokenChars = auth.accessToken().toCharArray()
                secrets.execute {
                    try {
                        store.save(addr, auth.username(), auth.userId(), dev, tokenChars, http)
                        synchronized(account) {
                            if (!closed && generation == token)
                                credentialStatus = "Emby 会话令牌已使用 Windows 加密保存。"
                        }
                    } catch (e: Exception) {
                        synchronized(account) {
                            if (!closed && generation == token) {
                                credentialError = true
                                credentialStatus = "加密凭据保存失败；旧凭据仍保留。"
                            }
                        }
                    } finally {
                        tokenChars.fill('\u0000')
                    }
                }
            }
            refreshSyncSnapshot()
            loadLibrariesThenBrowse()
            refreshPushablePlaylists()
            if (autoSyncOnStartup && session.librarySyncAvailable()) {
                syncNow(automatic = true)
            } else if (!session.librarySyncAvailable()) {
                syncStatus = "已连接 Emby；当前环境未启用原生曲库桥接，可使用「在线快览」。"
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
            status = message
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
                restoring = false
                accountExpanded = true
                credentialError = false
                error = false
                serverSummary = ""
                credentialStatus = "正在忘记此设备的 Emby 会话…"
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
                        credentialStatus = "已忘记此设备的 Emby 会话凭据。"
                        status = "已退出，请重新连接 Emby 服务器。"
                    }
                }
            } catch (e: Exception) {
                synchronized(account) {
                    if (!closed && generation == token) {
                        credentialError = true
                        credentialStatus = "凭据删除失败，请检查磁盘权限。"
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
        status = "正在加载…"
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
                        status = err
                    }
                },
            )
    }

    fun browse(target: String, append: Boolean = false) {
        if (!connected) {
            status = "请先连接 Emby 服务器"
            return
        }
        val libId = selectedLibrary.id()
        if (!append) {
            mode = target
            selectionTitle =
                when (target) {
                    "playlists" -> "选择歌单查看歌曲"
                    "artists" -> "选择艺术家查看歌曲"
                    "favorites" -> "收藏歌曲"
                    else -> "选择专辑查看歌曲"
                }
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
                status =
                    if (songs.isEmpty()) "当前音乐库暂无收藏歌曲。"
                    else "已加载 ${songs.size} 首收藏歌曲。"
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
            status = "已加载 ${collections.size} 项；选择条目查看歌曲。"
        }
    }

    fun open(item: EmbyModels.Collection) {
        val previousMore = more
        val libId = selectedLibrary.id()
        selectionTitle = item.name()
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
            status = "${item.name()} · ${rows.size} 首"
        }
    }

    fun search(append: Boolean = false) {
        if (!connected) {
            status = "请先连接 Emby 服务器"
            return
        }
        val libId = selectedLibrary.id()
        if (!append) {
            searchTerm = query.trim()
            if (searchTerm.isEmpty()) {
                error = true
                status = "请输入搜索词"
                return
            }
            invalidate()
            mode = "search"
            selectionTitle = "搜索：$searchTerm"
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
            status = "已加载 ${songs.size} 首歌曲"
        }
    }

    fun next() {
        if (mode == "search") search(true) else browse(mode, true)
    }

    fun play() {
        if (selected !in songs.indices) {
            status = "请先选择歌曲"
            return
        }
        session.play(songs, selected) { status = it }
    }

    override fun close() {
        synchronized(account) {
            closed = true
            ++generation
            requests.close()
            request?.cancel(true)
            password = ""
            session.onNotice {}
        }
        secrets.shutdown()
    }
}
