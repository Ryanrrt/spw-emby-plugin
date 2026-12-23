package io.github.ryanrrt.spw.emby;

import io.github.ryanrrt.spw.emby.host.HostAdapter;
import io.github.ryanrrt.spw.emby.i18n.I18n;
import io.github.ryanrrt.spw.emby.model.EmbyModels.AuthSession;
import io.github.ryanrrt.spw.emby.model.EmbyModels.Song;
import io.github.ryanrrt.spw.emby.model.EmbyUri;
import io.github.ryanrrt.spw.emby.net.EmbyClient;
import io.github.ryanrrt.spw.emby.playback.EmbyPlaybackTracker;
import io.github.ryanrrt.spw.emby.stream.*;
import io.github.ryanrrt.spw.emby.sync.*;
import io.github.ryanrrt.spw.emby.sync.EmbySyncEngine.SyncSummary;
import io.github.ryanrrt.spw.emby.sync.NativeLibraryPort.PlaylistRecord;
import io.github.ryanrrt.spw.emby.sync.SyncStateStore.*;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;

/** 账户代次隔离迟到结果；统一协调 Emby 连接、原生曲库同步、封面 Hook、歌词扩展与播放上报。 */
public final class AppSession implements AutoCloseable {
    public static final long AUDIO_CACHE_CAPACITY = 512L * 1024 * 1024;

    private final HostAdapter host;
    private final AudioCache cache;
    private final ArtworkCache artworkCache;
    private final Path stateDir;
    private final SyncStateStore syncStore;
    private final NativeLibraryPort nativeLibrary;
    private final EmbySyncEngine syncEngine;
    private final BidirectionalSyncWatcher bidirectionalWatcher;

    private final AtomicLong epoch = new AtomicLong();
    private final ExecutorService network =
            Executors.newFixedThreadPool(3, r -> daemon(r, "emby-network"));
    private final ExecutorService syncWorker =
            Executors.newSingleThreadExecutor(r -> daemon(r, "emby-sync"));
    private final ScheduledExecutorService hostWorker =
            Executors.newSingleThreadScheduledExecutor(r -> daemon(r, "emby-host"));
    private final ScheduledExecutorService biSyncScheduler =
            Executors.newSingleThreadScheduledExecutor(r -> daemon(r, "emby-bisync"));
    private final Map<String, Song> queueSongs = new ConcurrentHashMap<>();
    private final Map<String, Song> playbackSongs = new ConcurrentHashMap<>();
    private final EmbyPlaybackTracker playbackTracker = new EmbyPlaybackTracker();
    private final ThreadPoolExecutor reporting =
            new ThreadPoolExecutor(
                    1,
                    1,
                    0,
                    TimeUnit.MILLISECONDS,
                    new ArrayBlockingQueue<>(32),
                    r -> daemon(r, "emby-reporting"));
    private boolean reportingUnavailable, reportingWarning;
    private final LinkedHashMap<String, NativeMetadata> metadata =
            new LinkedHashMap<>(32, 0.75f, true);
    private final Map<String, String> lyricsCache = new ConcurrentHashMap<>();

    private record NativeMetadata(byte[] cover, String lyrics) {}

    private Future<?> metadataRequest;
    private String metadataPublished, metadataObserved;
    private Object metadataObservedRevision;
    private volatile EmbyClient client, pending;
    private volatile LoopbackServer streams;
    private volatile boolean closed;
    private volatile String compatibility = I18n.current().compatChecking;
    private Consumer<String> notices = s -> {};
    private volatile Runnable syncStateListener = () -> {};

    public AppSession(HostAdapter host, Path cachePath) throws Exception {
        this(host, cachePath, cachePath.resolveSibling("artwork-cache"), cachePath.getParent(), null);
    }

    public AppSession(
            HostAdapter host,
            Path audioCachePath,
            Path artworkCachePath,
            Path stateDir,
            NativeLibraryPort nativeLibrary)
            throws Exception {
        this.host = host;
        this.cache = new AudioCache(audioCachePath, AUDIO_CACHE_CAPACITY);
        this.artworkCache = new ArtworkCache(artworkCachePath, ArtworkCache.DEFAULT_CAPACITY);
        this.stateDir = stateDir;
        this.syncStore = new SyncStateStore(stateDir);
        this.nativeLibrary = nativeLibrary;
        this.syncEngine =
                nativeLibrary == null ? null : new EmbySyncEngine(nativeLibrary, syncStore);
        this.bidirectionalWatcher =
                syncEngine == null
                        ? null
                        : new BidirectionalSyncWatcher(nativeLibrary, syncStore, syncEngine);

        hostWorker.execute(
                () -> {
                    try {
                        host.check();
                        compatibility =
                                nativeLibrary != null
                                        ? I18n.current().compatAllReady
                                        : I18n.current().compatPlaybackOnly;
                    } catch (Exception | LinkageError e) {
                        compatibility = I18n.current().compatUnavailable(safe(e));
                    }
                    notice(compatibility);
                });
        hostWorker.scheduleWithFixedDelay(this::refreshMetadata, 500, 500, TimeUnit.MILLISECONDS);
        hostWorker.scheduleWithFixedDelay(this::refreshPlayback, 500, 500, TimeUnit.MILLISECONDS);
        if (bidirectionalWatcher != null) {
            biSyncScheduler.scheduleWithFixedDelay(
                    this::pollBidirectional, 4, 4, TimeUnit.SECONDS);
        }
        if (syncEngine != null) {
            biSyncScheduler.scheduleWithFixedDelay(
                    this::maybeRunScheduledSync, 60, 60, TimeUnit.SECONDS);
        }
    }

    public SyncStateStore syncStore() {
        return syncStore;
    }

    public Executor coverExecutor() {
        return network;
    }

    public Path stateDir() {
        return stateDir;
    }

    public boolean librarySyncAvailable() {
        return syncEngine != null;
    }

    /** 供 EmbyPlaybackExtension 在切歌瞬间立刻唤醒封面与 SMTC 刷新（消除 500ms 轮询延迟）。 */
    public void triggerMetadataRefresh(String location) {
        if (closed || client == null || hostWorker.isShutdown()) return;
        if (location != null && !location.isBlank()) {
            LoopbackServer server = streams;
            boolean owned =
                    EmbyUri.isEmbyUri(location) || (server != null && server.owns(location));
            if (!owned) return;
        }
        try {
            hostWorker.execute(this::refreshMetadata);
            hostWorker.schedule(this::refreshMetadata, 120, TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException ignored) {
        }
    }

    /**
     * 供 WorkshopLibraryCoverBridge（SPW-island / spw-folia 等第三方插件）按 SPW trackId 解析 Emby 封面：
     * 同时支持已同步到 SPW 原生曲库的歌曲与「在线快览」正在播放的临时队列歌曲。
     */
    public byte[] resolveArtworkBytesForTrackId(String spwTrackId) {
        if (closed || spwTrackId == null || spwTrackId.isBlank()) return null;
        EmbyClient current = client;
        if (current == null) return null;
        SyncedTrack synced = syncStore.findTrackBySpwId(spwTrackId);
        if (synced != null && !synced.embySongId().isBlank()) {
            String uri = EmbyUri.songUri(current.identity(), synced.embySongId());
            return resolveArtworkBytes(uri);
        }
        String identity = current.identity();
        for (Map<String, Song> pool : List.of(queueSongs, playbackSongs)) {
            for (Song song : pool.values()) {
                if (spwTrackId.equals(EmbyUri.trackId(identity, song.id()))) {
                    return resolveArtworkBytes(EmbyUri.songUri(identity, song.id()));
                }
            }
        }
        return null;
    }

    /** 触发 Emby 服务端扫描媒体库（需登录 Emby 管理员账号且用户显式勾选管理员操作开关）。 */
    public void refreshEmbyLibrary(Consumer<String> success, Consumer<String> failure) {
        EmbyClient current = client;
        long generation = epoch.get();
        if (closed || current == null) {
            failure.accept(I18n.current().errConnectFirst);
            return;
        }
        boolean adminEnabled;
        synchronized (syncStore) {
            adminEnabled = syncStore.snapshot().enableAdminActions;
        }
        if (!current.isAdministrator() || !adminEnabled) {
            failure.accept(I18n.current().errAdminRequired);
            return;
        }
        network.execute(
                () -> {
                    try {
                        current.refreshLibrary();
                        String msg = I18n.current().noticeEmbyLibraryRefreshTriggered;
                        deliver(generation, () -> success.accept(msg));
                    } catch (Exception e) {
                        recordError("refreshEmbyLibrary", e);
                        deliver(
                                generation,
                                () ->
                                        failure.accept(
                                                I18n.current().errRefreshLibraryFailed(safe(e))));
                    }
                });
    }

    /** 在系统文件资源管理器中打开插件数据目录（缓存、配置与 last-error.log）。 */
    public String openDataDirectory() {
        if (stateDir == null) return null;
        try {
            java.nio.file.Files.createDirectories(stateDir);
            if (java.awt.Desktop.isDesktopSupported()
                    && java.awt.Desktop.getDesktop()
                            .isSupported(java.awt.Desktop.Action.OPEN)) {
                java.awt.Desktop.getDesktop().open(stateDir.toFile());
            } else {
                new ProcessBuilder("explorer.exe", stateDir.toAbsolutePath().toString()).start();
            }
            return null;
        } catch (Exception e) {
            return I18n.current().noticeOpenDataDirFailed(safe(e));
        }
    }

    /** 供 ReflectiveHost 在播放 SPW 原生曲库中的 https://spw-emby.local/... 歌曲时动态解析回环流 URL。 */
    public String resolveVirtualStreamUrl(String virtualUri) {
        if (closed || virtualUri == null) return null;
        EmbyUri.Parsed parsed = EmbyUri.parse(virtualUri);
        if (parsed == null || !"song".equals(parsed.kind())) return null;
        EmbyClient current = client;
        LoopbackServer server = streams;
        if (current == null || server == null) return null;
        if (!EmbyUri.serverKey(current.identity()).equals(parsed.serverKey())) return null;
        SyncedTrack synced = syncStore.findTrackByEmbyId(parsed.itemId());
        String mediaSourceId = synced != null ? synced.mediaSourceId() : parsed.itemId();
        return server.url(parsed.itemId(), mediaSourceId);
    }

    /** 供 CoverHook 拦截 TagParser.readImageToByteArray(Vri) 时按需加载并缓存 Emby 封面/艺术家头图。 */
    public byte[] resolveArtworkBytes(String virtualUri) {
        if (closed || virtualUri == null) return null;
        EmbyUri.Parsed parsed = EmbyUri.parse(virtualUri);
        if (parsed == null) return null;
        EmbyClient current = client;
        if (current == null) return null;
        if (!EmbyUri.serverKey(current.identity()).equals(parsed.serverKey())) return null;
        String identity = current.identity();
        if ("artist".equals(parsed.kind())) {
            SyncedArtist artist = syncStore.findArtistByEmbyId(parsed.itemId());
            String tag = artist == null ? "" : artist.coverTag();
            String key = ArtworkCache.cacheKey(identity, "artist:" + parsed.itemId(), tag, 600);
            return artworkCache.getOrLoad(
                    key,
                    () -> {
                        byte[] img = current.coverByType(parsed.itemId(), "Primary", tag, 600);
                        if (img != null) return img;
                        img = current.coverByType(parsed.itemId(), "Thumb", "", 600);
                        if (img != null) return img;
                        return current.coverByType(parsed.itemId(), "Backdrop", "", 600);
                    });
        }
        if ("song".equals(parsed.kind())) {
            String coverItemId = parsed.itemId();
            String coverTag = "";
            SyncedTrack synced = syncStore.findTrackByEmbyId(parsed.itemId());
            if (synced != null && !synced.coverItemId().isBlank()) {
                coverItemId = synced.coverItemId();
                coverTag = synced.coverTag();
            } else {
                Song q = queueSongs.get(virtualUri);
                if (q != null && q.hasCover()) {
                    coverItemId = q.coverItemId();
                    coverTag = q.coverTag();
                }
            }
            final String targetId = coverItemId;
            final String targetTag = coverTag;
            String key = ArtworkCache.cacheKey(identity, "song:" + targetId, targetTag, 600);
            return artworkCache.getOrLoad(
                    key,
                    () -> {
                        byte[] img = current.cover(targetId, targetTag, 600);
                        if (img != null) return img;
                        if (targetId.equals(parsed.itemId())) {
                            Song fetched = current.songById(parsed.itemId());
                            if (fetched.hasCover() && !fetched.coverItemId().equals(targetId)) {
                                return current.cover(fetched.coverItemId(), fetched.coverTag(), 600);
                            }
                        }
                        return null;
                    });
        }
        return null;
    }

    private Song resolveSongForLocation(String location) {
        if (location == null) return null;
        Song known = queueSongs.get(location);
        if (known != null) return known;
        known = playbackSongs.get(location);
        if (known != null) return known;
        EmbyUri.Parsed parsed = EmbyUri.parse(location);
        if (parsed == null || !"song".equals(parsed.kind())) return null;
        EmbyClient current = client;
        if (current == null || !EmbyUri.serverKey(current.identity()).equals(parsed.serverKey()))
            return null;
        SyncedTrack synced = syncStore.findTrackByEmbyId(parsed.itemId());
        String mediaSourceId = synced != null ? synced.mediaSourceId() : parsed.itemId();
        String coverItemId = synced != null ? synced.coverItemId() : parsed.itemId();
        String coverTag = synced != null ? synced.coverTag() : "";
        boolean fav = synced != null && synced.lastSyncedFavorite();
        Song synthetic =
                new Song(
                        parsed.itemId(),
                        "",
                        "",
                        "",
                        "",
                        "",
                        0L,
                        coverItemId,
                        coverTag,
                        mediaSourceId,
                        fav);
        playbackSongs.putIfAbsent(location, synthetic);
        return synthetic;
    }

    /**
     * 供 SPW 官方 PlaybackExtensionPoint.onAfterLoadLyrics 在 IO 线程调用：
     * 支持从 SPW 原生曲库（https://spw-emby.local/...）与插件临时队列播放的 Emby 歌曲。
     */
    public String loadLyricsForExtension(String location) {
        if (closed || location == null || location.isBlank()) return null;
        if (!syncStore.snapshot().enableEmbyLyrics) return null;
        EmbyClient current = client;
        if (current == null) return null;
        LoopbackServer server = streams;
        boolean owned = (server != null && server.owns(location)) || EmbyUri.isEmbyUri(location);
        if (!owned) return null;
        Song song = resolveSongForLocation(location);
        if (song == null) return null;
        String cached = lyricsCache.get(location);
        if (cached != null) return cached.isBlank() ? null : cached;
        long generation = epoch.get();
        try {
            String fetched = current.lyrics(song);
            String value = fetched == null ? "" : fetched;
            if (!closed && epoch.get() == generation) {
                lyricsCache.put(location, value);
            }
            return value.isBlank() ? null : value;
        } catch (Exception e) {
            System.err.println("[SPW Emby] Extension lyrics fetch failed");
            return null;
        }
    }

    private void pollBidirectional() {
        if (closed || bidirectionalWatcher == null) return;
        EmbyClient current = client;
        if (current == null) return;
        try {
            int count = bidirectionalWatcher.pollOnce(current, this::notice);
            if (count > 0) {
                System.out.println("[SPW Emby] Bidirectional sync pushed " + count + " change(s)");
                notifySyncStateChanged();
            }
        } catch (Exception e) {
            System.err.println("[SPW Emby] Bidirectional sync poll failed: " + e.getMessage());
        }
    }

    private void maybeRunScheduledSync() {
        if (closed || syncEngine == null || syncEngine.isSyncing()) return;
        EmbyClient current = client;
        if (current == null) return;
        int intervalMinutes;
        long lastSync;
        synchronized (syncStore) {
            State st = syncStore.snapshot();
            intervalMinutes = st.autoSyncIntervalMinutes;
            lastSync = st.lastSyncEpochMs;
        }
        if (intervalMinutes <= 0 || lastSync <= 0L) return;
        if (System.currentTimeMillis() - lastSync < intervalMinutes * 60_000L) return;
        long generation = epoch.get();
        syncWorker.execute(
                () -> {
                    if (closed || epoch.get() != generation || client != current) return;
                    if (syncEngine.isSyncing()) return;
                    try {
                        SyncSummary summary = syncEngine.sync(current, msg -> {});
                        if (!closed && epoch.get() == generation) {
                            notifySyncStateChanged();
                            notice(summary.message());
                        }
                    } catch (Exception | LinkageError e) {
                        recordError("scheduledSync", e);
                    }
                });
    }

    private synchronized void refreshPlayback() {
        if (closed || client == null || reportingUnavailable) return;
        try {
            HostAdapter.PlaybackSnapshot snapshot = host.playbackSnapshot();
            EmbyClient account = client;
            long generation = epoch.get();
            if (snapshot == null) {
                playbackTracker.suspend();
                return;
            }
            Song song = resolveSongForLocation(snapshot.location());
            List<EmbyPlaybackTracker.Event> events;
            if (song == null || snapshot.ended()) {
                events = playbackTracker.flushStop();
            } else {
                events =
                        playbackTracker.sample(
                                song,
                                snapshot.incarnation(),
                                snapshot.playing(),
                                snapshot.positionMs(),
                                TimeUnit.NANOSECONDS.toMillis(System.nanoTime()));
            }
            dispatchReports(account, generation, events);
        } catch (Exception | LinkageError e) {
            reportingUnavailable = true;
            playbackTracker.reset();
            reportFailure(epoch.get());
        }
    }

    private void dispatchReports(
            EmbyClient account, long generation, List<EmbyPlaybackTracker.Event> events) {
        if (events.isEmpty() || account == null) return;
        for (var event : events) {
            try {
                reporting.execute(
                        () -> {
                            if (closed || epoch.get() != generation || client != account) return;
                            try {
                                switch (event.kind()) {
                                    case START ->
                                            account.reportPlayingStart(
                                                    event.song(),
                                                    event.playSessionId(),
                                                    event.positionMs());
                                    case PROGRESS ->
                                            account.reportPlayingProgress(
                                                    event.song(),
                                                    event.playSessionId(),
                                                    event.positionMs(),
                                                    event.paused());
                                    case STOPPED ->
                                            account.reportPlayingStopped(
                                                    event.song(),
                                                    event.playSessionId(),
                                                    event.positionMs());
                                }
                            } catch (Exception e) {
                                reportFailure(generation);
                            }
                        });
            } catch (RejectedExecutionException e) {
                reportFailure(generation);
            }
        }
    }

    private synchronized void reportFailure(long generation) {
        if (closed || generation != epoch.get() || reportingWarning) return;
        reportingWarning = true;
        System.err.println("[SPW Emby] Playback reporting failed; audio playback is unaffected");
        notice(I18n.current().noticeReportingFailed);
    }

    private synchronized void refreshMetadata() {
        if (closed || client == null) return;
        try {
            String url = host.currentLocation();
            Object revision = host.metadataRevision();
            if (!Objects.equals(url, metadataObserved)
                    || !Objects.equals(revision, metadataObservedRevision)) {
                metadataObserved = url;
                metadataObservedRevision = revision;
                metadataPublished = null;
            }
            Song song = resolveSongForLocation(url);
            if (song == null) {
                metadataPublished = null;
                return;
            }
            if (url.equals(metadataPublished)) return;
            NativeMetadata ready = metadata.get(url);
            if (ready != null) {
                if (host.publishMetadata(url, revision, ready.cover(), ready.lyrics()))
                    metadataPublished = url;
                return;
            }
            if (metadataRequest != null && !metadataRequest.isDone()) return;
            EmbyClient current = client;
            long generation = epoch.get();
            boolean lyricsEnabled = syncStore.snapshot().enableEmbyLyrics;
            metadataRequest =
                    network.submit(
                            () -> {
                                byte[] cover = null;
                                String lyrics = lyricsEnabled ? lyricsCache.get(url) : "";
                                try {
                                    if (song.hasCover()) {
                                        String key =
                                                ArtworkCache.cacheKey(
                                                        current.identity(),
                                                        "hd:" + song.coverItemId(),
                                                        song.coverTag(),
                                                        1024);
                                        cover =
                                                artworkCache.getOrLoad(
                                                        key,
                                                        () ->
                                                                current.cover(
                                                                        song.coverItemId(),
                                                                        song.coverTag(),
                                                                        1024));
                                    }
                                } catch (Exception e) {
                                    System.err.println("[SPW Emby] Native cover fetch failed");
                                }
                                if (lyricsEnabled && lyrics == null) {
                                    try {
                                        lyrics = current.lyrics(song);
                                    } catch (Exception e) {
                                        lyrics = "";
                                        System.err.println("[SPW Emby] Native lyrics fetch failed");
                                    }
                                    if (!closed && epoch.get() == generation) {
                                        lyricsCache.put(url, lyrics);
                                    }
                                }
                                final String finalLyrics = lyrics == null ? "" : lyrics;
                                synchronized (AppSession.this) {
                                    if (closed || epoch.get() != generation) return;
                                    metadata.put(url, new NativeMetadata(cover, finalLyrics));
                                    while (metadata.size() > 24)
                                        metadata.remove(metadata.keySet().iterator().next());
                                }
                            });
        } catch (Exception | LinkageError e) {
            System.err.println(
                    "[SPW Emby] Native metadata update failed: " + e.getClass().getSimpleName());
            queueSongs.clear();
            notice(I18n.current().noticeMetadataFailed);
        }
    }

    private static Thread daemon(Runnable r, String name) {
        Thread t = new Thread(r, name);
        t.setDaemon(true);
        return t;
    }

    public void onNotice(Consumer<String> listener) {
        notices = listener;
    }

    public void onSyncStateChanged(Runnable listener) {
        syncStateListener = listener == null ? () -> {} : listener;
    }

    private void notifySyncStateChanged() {
        SwingUtilities.invokeLater(
                () -> {
                    if (!closed) syncStateListener.run();
                });
    }

    public synchronized void clearLyricsCache() {
        lyricsCache.clear();
        metadata.clear();
        metadataPublished = null;
    }

    private void notice(String text) {
        SwingUtilities.invokeLater(
                () -> {
                    if (!closed) notices.accept(text);
                });
    }

    public String compatibility() {
        return compatibility;
    }

    public boolean connected() {
        return client != null;
    }

    public long epoch() {
        return epoch.get();
    }

    public long cacheBytes() {
        return cache.size();
    }

    public long audioCacheBytes() {
        return cache.size();
    }

    public long audioCacheCapacityBytes() {
        return AUDIO_CACHE_CAPACITY;
    }

    public long artworkCacheBytes() {
        return artworkCache.sizeBytes();
    }

    public long artworkCacheCapacityBytes() {
        return artworkCache.capacityBytes();
    }

    private void activateStreamResolver(long generation) {
        if (hostWorker.isShutdown()) return;
        hostWorker.execute(
                () -> {
                    if (closed || epoch.get() != generation) return;
                    try {
                        host.attachStreamResolver(this::resolveVirtualStreamUrl);
                    } catch (Exception | LinkageError e) {
                        System.err.println(
                                "[SPW Emby] Stream resolver attach failed: "
                                        + e.getClass().getSimpleName());
                    }
                });
    }

    public void login(
            String address,
            String username,
            char[] password,
            String deviceId,
            boolean http,
            Consumer<AuthSession> success,
            Consumer<String> failure) {
        disconnect();
        long generation = epoch.get();
        EmbyClient candidate;
        char[] secret = password.clone();
        Arrays.fill(password, '\0');
        try {
            candidate = new EmbyClient(address, deviceId, http);
        } catch (Exception e) {
            Arrays.fill(secret, '\0');
            failure.accept(safe(e));
            return;
        }
        pending = candidate;
        network.execute(
                () -> {
                    LoopbackServer server = null;
                    try {
                        AuthSession auth = candidate.authenticate(username, secret);
                        server =
                                new LoopbackServer(
                                        candidate,
                                        cache,
                                        message -> {
                                            if (epoch.get() == generation) notice(message);
                                        });
                        synchronized (this) {
                            if (closed || epoch.get() != generation) {
                                server.close();
                                candidate.close();
                                return;
                            }
                            client = candidate;
                            streams = server;
                            pending = null;
                        }
                        activateStreamResolver(generation);
                        deliver(generation, () -> success.accept(auth));
                    } catch (Exception e) {
                        Arrays.fill(secret, '\0');
                        if (server != null) server.close();
                        candidate.close();
                        if (pending == candidate) pending = null;
                        deliver(generation, () -> failure.accept(safe(e)));
                    }
                });
    }

    public void restore(
            String address,
            String deviceId,
            String userId,
            String username,
            String accessToken,
            boolean http,
            Consumer<AuthSession> success,
            Consumer<String> failure) {
        disconnect();
        long generation = epoch.get();
        EmbyClient candidate;
        try {
            candidate = new EmbyClient(address, deviceId, userId, username, accessToken, http);
        } catch (Exception e) {
            failure.accept(safe(e));
            return;
        }
        pending = candidate;
        network.execute(
                () -> {
                    LoopbackServer server = null;
                    try {
                        AuthSession auth = candidate.validateSession();
                        server =
                                new LoopbackServer(
                                        candidate,
                                        cache,
                                        message -> {
                                            if (epoch.get() == generation) notice(message);
                                        });
                        synchronized (this) {
                            if (closed || epoch.get() != generation) {
                                server.close();
                                candidate.close();
                                return;
                            }
                            client = candidate;
                            streams = server;
                            pending = null;
                        }
                        activateStreamResolver(generation);
                        deliver(generation, () -> success.accept(auth));
                    } catch (Exception e) {
                        if (server != null) server.close();
                        candidate.close();
                        if (pending == candidate) pending = null;
                        deliver(generation, () -> failure.accept(safe(e)));
                    }
                });
    }

    /** 触发 Emby → SPW 原生曲库同步（M1）。 */
    public void syncNow(
            Consumer<String> progress, Consumer<SyncSummary> success, Consumer<String> failure) {
        EmbyClient current = client;
        long generation = epoch.get();
        if (closed || current == null) {
            failure.accept(I18n.current().errConnectFirst);
            return;
        }
        if (syncEngine == null) {
            failure.accept(I18n.current().errBridgeUnavailable);
            return;
        }
        syncWorker.execute(
                () -> {
                    try {
                        SyncSummary summary =
                                syncEngine.sync(
                                        current,
                                        msg -> deliver(generation, () -> progress.accept(msg)));
                        deliver(generation, () -> success.accept(summary));
                    } catch (Exception | LinkageError e) {
                        recordError("syncNow", e);
                        deliver(
                                generation,
                                () -> failure.accept(I18n.current().errSyncFailed(safe(e))));
                    }
                });
    }

    /** 一键清空 SPW 中所有已导入的 Emby 曲目与同步歌单。 */
    public void clearImportedLibrary(
            Consumer<String> progress, Runnable success, Consumer<String> failure) {
        if (syncEngine == null) {
            failure.accept(I18n.current().errBridgeUnavailable);
            return;
        }
        long generation = epoch.get();
        syncWorker.execute(
                () -> {
                    try {
                        syncEngine.clearImportedLibrary(
                                msg -> deliver(generation, () -> progress.accept(msg)));
                        deliver(generation, success);
                    } catch (Exception | LinkageError e) {
                        recordError("clearImportedLibrary", e);
                        deliver(
                                generation,
                                () -> failure.accept(I18n.current().errClearFailed(safe(e))));
                    }
                });
    }

    /** 列出 SPW 中包含 Emby 歌曲但尚未关联到 Emby 的新建歌单，供一键推送。 */
    public void listPushablePlaylists(
            Consumer<List<PlaylistRecord>> success, Consumer<String> failure) {
        if (nativeLibrary == null) {
            success.accept(List.of());
            return;
        }
        long generation = epoch.get();
        syncWorker.execute(
                () -> {
                    try {
                        State st = syncStore.snapshot();
                        List<PlaylistRecord> result = new ArrayList<>();
                        for (PlaylistRecord pl : nativeLibrary.readAllPlaylists()) {
                            if (st.playlistsBySpwId.containsKey(pl.id())) continue;
                            boolean hasEmby =
                                    pl.trackIds().stream().anyMatch(st.tracksBySpwId::containsKey);
                            if (hasEmby) result.add(pl);
                        }
                        deliver(generation, () -> success.accept(List.copyOf(result)));
                    } catch (Exception e) {
                        deliver(generation, () -> failure.accept(safe(e)));
                    }
                });
    }

    /** 手动将指定 SPW 歌单推送到 Emby 服务器。 */
    public void pushPlaylistToEmby(
            String spwPlaylistId, Consumer<String> success, Consumer<String> failure) {
        EmbyClient current = client;
        long generation = epoch.get();
        if (closed || current == null || bidirectionalWatcher == null) {
            failure.accept(I18n.current().errConnectFirst);
            return;
        }
        syncWorker.execute(
                () -> {
                    try {
                        String msg = bidirectionalWatcher.pushPlaylistToEmby(current, spwPlaylistId);
                        deliver(generation, () -> success.accept(msg));
                    } catch (Exception e) {
                        recordError("pushPlaylistToEmby", e);
                        deliver(
                                generation,
                                () -> failure.accept(I18n.current().errPushFailed(safe(e))));
                    }
                });
    }

    /** 卸载插件时同步清理 SPW 中导入的 Emby 曲库（尽力而为）。 */
    public void clearOnUninstall() {
        if (syncEngine == null) return;
        try {
            syncEngine.clearImportedLibrary(msg -> System.out.println("[SPW Emby] " + msg));
        } catch (Exception e) {
            System.err.println("[SPW Emby] Cleanup on uninstall failed: " + e.getMessage());
        }
    }

    public synchronized void disconnect() {
        host.invalidateMetadata();
        List<EmbyPlaybackTracker.Event> stopEvents = playbackTracker.flushStop();
        EmbyClient old = client;
        if (old != null && !stopEvents.isEmpty()) {
            var stopEvent = stopEvents.getFirst();
            Thread notifier =
                    daemon(
                            () -> {
                                try {
                                    old.reportPlayingStopped(
                                            stopEvent.song(),
                                            stopEvent.playSessionId(),
                                            stopEvent.positionMs());
                                } catch (Exception ignored) {
                                } finally {
                                    old.close();
                                }
                            },
                            "emby-stop-flush");
            notifier.start();
        } else if (old != null) {
            old.close();
        }
        queueSongs.clear();
        playbackSongs.clear();
        lyricsCache.clear();
        reporting.getQueue().clear();
        reportingUnavailable = reportingWarning = false;
        metadata.clear();
        metadataPublished = null;
        metadataObserved = null;
        epoch.incrementAndGet();
        client = null;
        EmbyClient waiting = pending;
        pending = null;
        LoopbackServer server = streams;
        streams = null;
        if (waiting != null) waiting.close();
        if (!hostWorker.isShutdown())
            hostWorker.execute(
                    () -> {
                        try {
                            host.detach();
                        } catch (Exception e) {
                            System.err.println(
                                    "[SPW Emby] Host detach failed: "
                                            + e.getClass().getSimpleName());
                        } finally {
                            if (server != null) server.close();
                        }
                    });
        try {
            cache.clear();
        } catch (Exception e) {
            notice(I18n.current().noticeCacheClearFailed);
        }
    }

    @FunctionalInterface
    public interface Request<T> {
        T run(EmbyClient c) throws Exception;
    }

    public <T> Future<?> request(Request<T> work, Consumer<T> success, Consumer<String> failure) {
        EmbyClient current = client;
        long generation = epoch.get();
        if (closed || current == null) {
            failure.accept(I18n.current().errConnectFirst);
            return CompletableFuture.completedFuture(null);
        }
        return network.submit(
                () -> {
                    try {
                        T value = work.run(current);
                        deliver(generation, () -> success.accept(value));
                    } catch (Exception e) {
                        deliver(generation, () -> failure.accept(safe(e)));
                    }
                });
    }

    private void deliver(long generation, Runnable callback) {
        SwingUtilities.invokeLater(
                () -> {
                    if (!closed && generation == epoch.get()) callback.run();
                });
    }

    public void play(List<Song> songs, int index, Consumer<String> status) {
        EmbyClient current = client;
        LoopbackServer server = streams;
        long generation = epoch.get();
        if (current == null || server == null) {
            status.accept(I18n.current().errConnectFirst);
            return;
        }
        List<Song> snapshot = List.copyOf(songs);
        status.accept(I18n.current().statusSubmittingQueue);
        hostWorker.execute(
                () -> {
                    synchronized (AppSession.this) {
                        if (closed || epoch.get() != generation) return;
                        try {
                            List<EmbyPlaybackTracker.Event> stopEvents =
                                    playbackTracker.flushStop();
                            dispatchReports(current, generation, stopEvents);
                            queueSongs.clear();
                            playbackSongs.clear();
                            lyricsCache.clear();
                            String identity = current.identity();
                            for (Song song : snapshot) {
                                String uri = EmbyUri.songUri(identity, song.id());
                                String loopback = server.url(song);
                                queueSongs.put(uri, song);
                                queueSongs.put(loopback, song);
                                playbackSongs.put(uri, song);
                                playbackSongs.put(loopback, song);
                            }
                            reportingUnavailable = false;
                            metadataPublished = null;
                            host.attachStreamResolver(this::resolveVirtualStreamUrl);
                            host.play(snapshot, index, identity, server);
                            deliver(
                                    generation,
                                    () ->
                                            status.accept(
                                                    I18n.current()
                                                            .statusQueueSubmitted(snapshot.size())));
                        } catch (Exception | LinkageError e) {
                            deliver(
                                    generation,
                                    () -> status.accept(I18n.current().errPlayFailed(safe(e))));
                        }
                    }
                });
    }

    public void clearCache(Consumer<String> result) {
        network.execute(
                () -> {
                    try {
                        cache.clear();
                        artworkCache.clear();
                        String clearedMsg = I18n.current().noticeCacheCleared;
                        notice(clearedMsg);
                        deliver(epoch.get(), () -> result.accept(clearedMsg));
                    } catch (Exception e) {
                        notice(I18n.current().noticeCacheClearFailed);
                    }
                });
    }

    private void recordError(String phase, Throwable error) {
        System.err.println("[SPW Emby] " + phase + " failed:");
        error.printStackTrace(System.err);
        if (stateDir == null) return;
        try {
            java.nio.file.Files.createDirectories(stateDir);
            var sw = new java.io.StringWriter();
            sw.write("[" + java.time.Instant.now() + "] " + phase + "\n");
            error.printStackTrace(new java.io.PrintWriter(sw));
            java.nio.file.Files.writeString(
                    stateDir.resolve("last-error.log"),
                    sw.toString(),
                    java.nio.charset.StandardCharsets.UTF_8);
        } catch (Exception ignored) {
        }
    }

    public static String safe(Throwable error) {
        while (error instanceof java.lang.reflect.InvocationTargetException
                && error.getCause() != null) {
            error = error.getCause();
        }
        if (error instanceof EmbyClient.ApiException
                || error instanceof IllegalArgumentException
                || error instanceof IllegalStateException) return error.getMessage();
        if (error instanceof java.io.IOException e)
            return EmbyClient.connectionError(e).getMessage();
        return I18n.current().errGenericOperation(error.getClass().getSimpleName());
    }

    @Override
    public synchronized void close() {
        if (closed) return;
        closed = true;
        disconnect();
        network.shutdownNow();
        syncWorker.shutdownNow();
        biSyncScheduler.shutdownNow();
        reporting.shutdownNow();
        hostWorker.execute(
                () -> {
                    try {
                        host.close();
                    } catch (Exception e) {
                        System.err.println("[SPW Emby] Host cleanup failed");
                    }
                });
        hostWorker.shutdown();
        try {
            cache.close();
        } catch (Exception ignored) {
        }
    }
}
