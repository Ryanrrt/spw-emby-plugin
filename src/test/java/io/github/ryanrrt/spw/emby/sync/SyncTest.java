package io.github.ryanrrt.spw.emby.sync;

import io.github.ryanrrt.spw.emby.MockEmbyServer;
import io.github.ryanrrt.spw.emby.MockEmbyServer.MockSong;
import io.github.ryanrrt.spw.emby.i18n.AppLang;
import io.github.ryanrrt.spw.emby.i18n.HostLocale;
import io.github.ryanrrt.spw.emby.i18n.I18n;
import io.github.ryanrrt.spw.emby.model.EmbyUri;
import io.github.ryanrrt.spw.emby.net.EmbyClient;
import io.github.ryanrrt.spw.emby.stream.ArtworkCache;
import io.github.ryanrrt.spw.emby.sync.NativeLibraryPort.*;
import io.github.ryanrrt.spw.emby.sync.SyncStateStore.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

/** v0.2 全量回归测试：虚拟 URI、封面磁盘缓存、同步状态持久化、M1 原生曲库同步（含本地隔离）与 M2 双向写回。 */
public final class SyncTest {
    /** 模拟 SPW Room 数据库与 RepoService 自动派生 Artist 行为。 */
    private static final class InMemorySpwLibrary implements NativeLibraryPort {
        final Map<String, TrackRecord> tracks = new LinkedHashMap<>();
        final Map<String, ArtistRecord> artists = new LinkedHashMap<>();
        final Map<String, PlaylistRecord> playlists = new LinkedHashMap<>();
        private final AtomicInteger plSeq = new AtomicInteger(1);
        final AtomicInteger rebuildCalls = new AtomicInteger(0);
        final AtomicInteger playlistMetadataUpdates = new AtomicInteger(0);

        @Override
        public void rebuildDerivedLibraries() {
            rebuildCalls.incrementAndGet();
        }

        @Override
        public synchronized List<TrackRecord> readAllTracks() {
            return new ArrayList<>(tracks.values());
        }

        @Override
        public synchronized void insertTracks(List<TrackRecord> list) {
            for (TrackRecord t : list) {
                tracks.putIfAbsent(t.id(), t);
                // 模拟 SPW RepoService.autoUpdateOtherRepo 根据 Track 自动派生 Artist（默认封面为 track.path）
                if (!t.artist().isBlank() && !artists.containsKey(t.artist())) {
                    artists.put(
                            t.artist(),
                            new ArtistRecord(
                                    t.artist(), true, t.path(), 0L, 0, "", "", false, false));
                }
            }
        }

        @Override
        public synchronized void updateTracks(List<TrackRecord> list) {
            for (TrackRecord t : list) tracks.put(t.id(), t);
        }

        @Override
        public synchronized void updateTrackFavorite(String trackId, boolean favorite) {
            TrackRecord old = tracks.get(trackId);
            if (old == null) return;
            tracks.put(
                    trackId,
                    new TrackRecord(
                            old.id(),
                            old.title(),
                            old.artist(),
                            old.album(),
                            old.albumArtist(),
                            old.genre(),
                            old.year(),
                            old.number(),
                            favorite,
                            old.playCount(),
                            old.order(),
                            old.path(),
                            old.readable(),
                            old.sizeBytes(),
                            old.addedTimeMs(),
                            old.modifiedTimeMs(),
                            old.coverRevision(),
                            old.durationMs(),
                            old.bitsPerSample(),
                            old.sampleRate(),
                            old.bitrateKbps()));
        }

        @Override
        public synchronized void deleteTrackIds(List<String> trackIds) {
            for (String id : trackIds) tracks.remove(id);
        }

        @Override
        public synchronized List<ArtistRecord> readAllArtists() {
            return new ArrayList<>(artists.values());
        }

        @Override
        public synchronized void updateArtists(List<ArtistRecord> list) {
            for (ArtistRecord a : list) artists.put(a.name(), a);
        }

        @Override
        public synchronized void updateArtistFavorite(String artistName, boolean favorite) {
            ArtistRecord old = artists.get(artistName);
            if (old == null) return;
            artists.put(
                    artistName,
                    new ArtistRecord(
                            old.name(),
                            old.albumArtist(),
                            old.cover(),
                            old.coverModifiedTime(),
                            old.coverRevision(),
                            old.about(),
                            old.website(),
                            favorite,
                            old.userEdited()));
        }

        @Override
        public synchronized List<PlaylistRecord> readAllPlaylists() {
            return new ArrayList<>(playlists.values());
        }

        @Override
        public synchronized String createPlaylist(
                String title, String description, List<String> trackIds) {
            if (new HashSet<>(trackIds).size() != trackIds.size()) {
                throw new IllegalStateException("Imported playlist contains duplicate tracks");
            }
            String id = "spw-pl-" + plSeq.getAndIncrement();
            playlists.put(id, new PlaylistRecord(id, title, description, new ArrayList<>(trackIds)));
            return id;
        }

        @Override
        public synchronized void updatePlaylistMetadata(
                String playlistId, String title, String description) {
            PlaylistRecord old = playlists.get(playlistId);
            if (old == null) return;
            playlistMetadataUpdates.incrementAndGet();
            playlists.put(
                    playlistId,
                    new PlaylistRecord(old.id(), title, description, new ArrayList<>(old.trackIds())));
        }

        @Override
        public synchronized void addTracksToPlaylist(String playlistId, List<String> trackIds) {
            PlaylistRecord old = playlists.get(playlistId);
            if (old == null) return;
            List<String> merged = new ArrayList<>(old.trackIds());
            for (String tid : trackIds) if (!merged.contains(tid)) merged.add(tid);
            playlists.put(playlistId, new PlaylistRecord(old.id(), old.title(), old.description(), merged));
        }

        @Override
        public synchronized void removeTracksFromPlaylist(String playlistId, List<String> trackIds) {
            PlaylistRecord old = playlists.get(playlistId);
            if (old == null) return;
            List<String> remaining = new ArrayList<>(old.trackIds());
            remaining.removeAll(trackIds);
            playlists.put(
                    playlistId, new PlaylistRecord(old.id(), old.title(), old.description(), remaining));
        }

        @Override
        public synchronized void deletePlaylists(List<String> playlistIds) {
            for (String id : playlistIds) playlists.remove(id);
        }
    }

    public static void main(String[] args) throws Exception {
        testEmbyUri();
        testArtworkCache();
        testSyncStateStore();
        testSyncEngineAndBidirectional();
        System.out.println("PASS SyncTest (EmbyUri, ArtworkCache, SyncStateStore, M1 Sync, M2 Bidirectional)");
    }

    private static void testEmbyUri() {
        String id1 = "http://nas:8096|user-1";
        String uri = EmbyUri.songUri(id1, "song-42");
        check(uri.startsWith("https://spw-emby.local/"), "Song URI uses https virtual host");
        check(EmbyUri.isEmbyUri(uri), "isEmbyUri true");
        check(!EmbyUri.isEmbyUri("file:///D:/Music/a.flac"), "Local file is not Emby URI");

        EmbyUri.Parsed parsed = EmbyUri.parse(uri);
        check(parsed != null && parsed.kind().equals("song") && parsed.itemId().equals("song-42"), "Parse song URI");
        check(parsed.serverKey().equals(EmbyUri.serverKey(id1)), "Server key matches");

        String artistUri = EmbyUri.artistUri(id1, "art-7");
        EmbyUri.Parsed parsedArtist = EmbyUri.parse(artistUri);
        check(parsedArtist != null && parsedArtist.kind().equals("artist") && parsedArtist.itemId().equals("art-7"), "Parse artist URI");

        String tid = EmbyUri.trackId(id1, "song-42");
        check(EmbyUri.isEmbyTrackId(tid), "Track ID has spw-emby prefix");
        check(!EmbyUri.isEmbyTrackId("local-uuid-123"), "Local track ID rejected");
    }

    private static void testArtworkCache() throws Exception {
        Path tmp = Files.createTempDirectory("spw-emby-art-test");
        try {
            ArtworkCache cache = new ArtworkCache(tmp, 1024 * 1024);
            AtomicInteger loads = new AtomicInteger();
            String key = ArtworkCache.cacheKey("srv|u1", "song:s1", "tag1", 600);
            byte[] payload = new byte[] {(byte) 0x89, 0x50, 0x4E, 0x47, 1, 2, 3, 4};

            byte[] first =
                    cache.getOrLoad(
                            key,
                            () -> {
                                loads.incrementAndGet();
                                return payload;
                            });
            check(Arrays.equals(first, payload) && loads.get() == 1, "Initial load populates cache");
            check(cache.sizeBytes() == payload.length, "ArtworkCache.sizeBytes reports disk size");

            byte[] second =
                    cache.getOrLoad(
                            key,
                            () -> {
                                loads.incrementAndGet();
                                return new byte[] {9, 9};
                            });
            check(Arrays.equals(second, payload) && loads.get() == 1, "Second read hits disk cache");

            // 新实例冷启动直接命中磁盘缓存
            ArtworkCache reopened = new ArtworkCache(tmp, 1024 * 1024);
            byte[] third = reopened.getOrLoad(key, () -> null);
            check(Arrays.equals(third, payload), "Reopened cache hits disk");

            reopened.clear();
            check(reopened.sizeBytes() == 0L, "ArtworkCache.sizeBytes resets to 0 after clear");
            check(reopened.getOrLoad(key, () -> null) == null, "Clear wipes artwork cache");
        } finally {
            deleteTree(tmp);
        }
    }

    private static void testSyncStateStore() throws Exception {
        Path tmp = Files.createTempDirectory("spw-emby-store-test");
        try {
            SyncStateStore store = new SyncStateStore(tmp);
            State st = store.snapshot();
            st.serverIdentity = "http://nas:8096|u1";
            st.selectedLibraryIds = new ArrayList<>(List.of("lib-1", "lib-2"));
            st.autoSyncOnStartup = false;
            st.syncRecentAsPlaylist = true;
            st.autoSyncIntervalMinutes = 30;
            st.enableEmbyLyrics = false;
            st.enableAdminActions = true;
            st.autoPushNewPlaylists = true;
            st.lastSyncEpochMs = 1730000000000L;
            st.putTrack(new SyncedTrack("spw-emby-abc", "s1", "ms-1", "alb-1", "t1", true));
            st.putArtist(new SyncedArtist("Hikaru Utada", "art-1", "atag-1", true));
            st.putPlaylist(
                    new SyncedPlaylist(
                            "spw-pl-1",
                            "pl-1",
                            "My List",
                            List.of("spw-emby-abc"),
                            Map.of("s1", "ent-1")));
            store.save();

            SyncStateStore reloaded = new SyncStateStore(tmp);
            State r = reloaded.snapshot();
            check(r.serverIdentity.equals("http://nas:8096|u1"), "serverIdentity persisted");
            check(r.selectedLibraryIds.equals(List.of("lib-1", "lib-2")), "selectedLibraryIds persisted");
            check(!r.autoSyncOnStartup && r.autoPushNewPlaylists, "booleans persisted");
            check(
                    r.syncRecentAsPlaylist
                            && r.autoSyncIntervalMinutes == 30
                            && !r.enableEmbyLyrics
                            && r.enableAdminActions,
                    "v0.3.1 & v0.4.1 options persisted");
            check(r.lastSyncEpochMs == 1730000000000L, "lastSyncEpochMs persisted");
            check(reloaded.findTrackByEmbyId("s1").lastSyncedFavorite(), "track baseline persisted");
            check(reloaded.findArtistByName("Hikaru Utada").coverTag().equals("atag-1"), "artist persisted");
            check(
                    r.playlistsByEmbyId.get("pl-1").entryIdsBySongId().get("s1").equals("ent-1"),
                    "playlist entryIds persisted");
        } finally {
            deleteTree(tmp);
        }
    }

    private static void testSyncEngineAndBidirectional() throws Exception {
        Path tmp = Files.createTempDirectory("spw-emby-sync-test");
        try (var server = new MockEmbyServer("/emby");
                var client = new EmbyClient(server.baseUrl(), "dev-sync", true)) {
            client.authenticate("ryan", "secret123".toCharArray());

            InMemorySpwLibrary lib = new InMemorySpwLibrary();
            // 预先放入一首本地歌曲、一个本地歌单、以及一个用户手动编辑过头像的艺术家，验证隔离与保护！
            lib.tracks.put(
                    "local-track-1",
                    new TrackRecord(
                            "local-track-1",
                            "Local Song",
                            "Local Band",
                            "Local Album",
                            "Local Band",
                            "Rock",
                            2020,
                            1,
                            true,
                            5,
                            1,
                            "D:\\Music\\local.flac",
                            true,
                            10_000_000L,
                            1000L,
                            1000L,
                            0,
                            200_000L,
                            24,
                            96000,
                            2500f));
            lib.artists.put(
                    "Keiichi Okabe",
                    new ArtistRecord(
                            "Keiichi Okabe",
                            true,
                            "D:\\CustomAvatars\\okabe.jpg",
                            100L,
                            7,
                            "Custom bio",
                            "",
                            false,
                            true));
            lib.playlists.put(
                    "local-pl-1",
                    new PlaylistRecord("local-pl-1", "My Local Mix", "", List.of("local-track-1")));

            SyncStateStore store = new SyncStateStore(tmp);
            EmbySyncEngine engine = new EmbySyncEngine(lib, store);
            BidirectionalSyncWatcher watcher = new BidirectionalSyncWatcher(lib, store, engine);

            // 1. 首次全量同步（故意在模拟歌单里加入重复曲目 s1，验证去重以兼容 SPW PlaylistDao 校验）
            var dupEntry = new MockEmbyServer.MockPlaylistEntry("s1", "ent-dup");
            server.playlists.get("pl-1").entries.add(dupEntry);
            EmbySyncEngine.SyncSummary s1 = engine.sync(client, msg -> {});
            server.playlists.get("pl-1").entries.remove(dupEntry);
            check(lib.rebuildCalls.get() == 1, "Derived library rebuild triggered on sync");
            // 同步了 1 个 Emby 歌单 + 1 个「Emby 收藏」红心歌单 = 2
            check(s1.tracks() == 4 && s1.playlists() == 2 && s1.removedTracks() == 0, "Initial sync counts");
            check(lib.tracks.containsKey("local-track-1"), "Local track untouched");
            check(lib.playlists.containsKey("local-pl-1"), "Local playlist untouched");

            String s1SpwId = EmbyUri.trackId(client.identity(), "s1");
            String s2SpwId = EmbyUri.trackId(client.identity(), "s2");
            String s3SpwId = EmbyUri.trackId(client.identity(), "s3");
            SyncedPlaylist favPlMap =
                    store.snapshot().playlistsByEmbyId.get(SyncStateStore.FAVORITES_PLAYLIST_ID);
            check(favPlMap != null, "Favorites playlist created in SPW");
            PlaylistRecord favPl = lib.playlists.get(favPlMap.spwPlaylistId());
            check(
                    favPl != null
                            && favPl.title().equals(I18n.current().favoritesPlaylistTitle)
                            && favPl.trackIds().equals(List.of(s1SpwId)),
                    "Favorites playlist contains Emby favorite song s1");
            TrackRecord t1 = lib.tracks.get(s1SpwId);
            check(t1 != null && t1.favorite() && t1.bitsPerSample() == 16 && t1.sampleRate() == 44100, "Emby track metadata synced");
            check(EmbyUri.isEmbyUri(t1.path()), "Emby track uses virtual URI");

            // 艺术家头图与红心同步 + userEdited 保护
            ArtistRecord utada = lib.artists.get("Hikaru Utada");
            check(
                    utada != null
                            && utada.favorite()
                            && utada.cover().equals(EmbyUri.artistUri(client.identity(), "art-1")),
                    "Artist cover and favorite synced");
            ArtistRecord okabe = lib.artists.get("Keiichi Okabe");
            check(
                    okabe.cover().equals("D:\\CustomAvatars\\okabe.jpg") && okabe.userEdited(),
                    "User-edited artist avatar protected");

            // 2. 双向同步测试：无变更时 pollOnce 返回 0（防回环）
            check(watcher.pollOnce(client, msg -> {}) == 0, "Zero changes right after sync (anti-echo)");

            // 在 SPW 中取消 s1 红心、给 s2 点红心、取消 Hikaru Utada 红心
            lib.updateTrackFavorite(s1SpwId, false);
            lib.updateTrackFavorite(s2SpwId, true);
            lib.updateArtistFavorite("Hikaru Utada", false);
            // 模拟 SPW RepoService 把 Hikaru Utada 封面重置回了曲目路径
            lib.updateArtists(
                    List.of(
                            new ArtistRecord(
                                    utada.name(),
                                    true,
                                    t1.path(),
                                    0L,
                                    0,
                                    "",
                                    "",
                                    false,
                                    false)));

            // 在 SPW 中修改已同步歌单（添加 s3、删除 s1）
            String syncedPlId = store.snapshot().playlistsByEmbyId.get("pl-1").spwPlaylistId();
            lib.addTracksToPlaylist(syncedPlId, List.of(s3SpwId));
            lib.removeTracksFromPlaylist(syncedPlId, List.of(s1SpwId));

            // 在 SPW「Emby 收藏」红心歌单中加入 s3、移出 s1，验证双向写回 Emby 红心
            lib.addTracksToPlaylist(favPlMap.spwPlaylistId(), List.of(s3SpwId));
            lib.removeTracksFromPlaylist(favPlMap.spwPlaylistId(), List.of(s1SpwId));

            int pushed = watcher.pollOnce(client, msg -> {});
            check(pushed >= 7, "Bidirectional watcher pushed track favs, artist fav, playlist & favorites playlist changes");
            check(
                    !server.songs.get("s1").favorite
                            && server.songs.get("s2").favorite
                            && server.songs.get("s3").favorite,
                    "Emby server song favorites updated (including via Emby 收藏 playlist)");
            check(!server.artists.get("art-1").favorite, "Emby server artist favorite updated");
            check(
                    lib.artists.get("Hikaru Utada").cover().equals(EmbyUri.artistUri(client.identity(), "art-1")),
                    "Artist cover guard restored Emby portrait");
            List<String> remotePlSongIds =
                    server.playlists.get("pl-1").entries.stream().map(e -> e.songId).toList();
            check(
                    remotePlSongIds.equals(List.of("s2", "s3")),
                    "Emby playlist updated via add + EntryId remove: " + remotePlSongIds);
            check(watcher.pollOnce(client, msg -> {}) == 0, "Second poll is idempotent (no echo)");

            // 3. 手动推送新建 SPW 歌单到 Emby
            String manualPlId = lib.createPlaylist("通勤精选", "", List.of(s2SpwId, s3SpwId));
            String pushMsg = watcher.pushPlaylistToEmby(client, manualPlId);
            check(pushMsg.contains("通勤精选"), "Manual playlist push succeeded");
            check(store.snapshot().playlistsBySpwId.containsKey(manualPlId), "Pushed playlist mapped in store");
            check(server.playlists.size() == 2, "New playlist created on Emby server");

            // 4. 开启自动推送新建纯 Emby 歌单
            store.snapshot().autoPushNewPlaylists = true;
            String autoPlId = lib.createPlaylist("自动同步歌单", "", List.of(s1SpwId));
            int autoPushed = watcher.pollOnce(client, msg -> {});
            check(autoPushed == 1 && server.playlists.size() == 3, "Auto-push created new Emby playlist");
            check(store.snapshot().playlistsBySpwId.containsKey(autoPlId), "Auto-pushed playlist mapped");

            // 5. Emby 远端增删歌曲后的增量同步
            server.removeSong("s4");
            server.addSong(new MockSong("s5", "Flavor Of Life", "Hikaru Utada", "HEART STATION", true));
            EmbySyncEngine.SyncSummary s2 = engine.sync(client, msg -> {});
            check(s2.tracks() == 4 && s2.removedTracks() == 1, "Incremental sync removed s4 and added s5");
            check(!lib.tracks.containsKey(EmbyUri.trackId(client.identity(), "s4")), "Deleted remote track removed from SPW");
            check(lib.tracks.containsKey(EmbyUri.trackId(client.identity(), "s5")), "New remote track added to SPW");
            check(lib.tracks.containsKey("local-track-1"), "Local track still intact");

            // 关闭红心歌单同步开关后，下次同步自动移除虚拟的「Emby 收藏」歌单
            store.snapshot().syncFavoritesAsPlaylist = false;
            // 开启「Emby 最近新增」智能歌单，验证按 DateCreated 倒序创建且双向同步忽略其修改（只读）
            store.snapshot().syncRecentAsPlaylist = true;
            engine.sync(client, msg -> {});
            check(
                    !store.snapshot().playlistsByEmbyId.containsKey(SyncStateStore.FAVORITES_PLAYLIST_ID),
                    "Favorites playlist cleanly removed when toggle disabled");
            SyncedPlaylist recentPlMap =
                    store.snapshot().playlistsByEmbyId.get(SyncStateStore.RECENT_PLAYLIST_ID);
            check(recentPlMap != null, "Recently Added smart playlist created");
            PlaylistRecord recentPl = lib.playlists.get(recentPlMap.spwPlaylistId());
            check(
                    recentPl != null
                            && recentPl.title().equals(I18n.current().recentPlaylistTitle)
                            && !recentPl.trackIds().isEmpty(),
                    "Recently Added smart playlist populated");
            // 修改只读的「Emby 最近新增」歌单，双向同步应忽略（不向 Emby 发请求、不报错）
            lib.removeTracksFromPlaylist(recentPl.id(), List.of(recentPl.trackIds().getFirst()));
            check(watcher.pollOnce(client, msg -> {}) == 0, "Read-only Recent playlist ignored by bidirectional watcher");

            // 5b. 虚拟歌单随 SPW 语言切换原地更新标题与简介（保留歌单 ID 与曲目）
            store.snapshot().syncFavoritesAsPlaylist = true;
            store.snapshot().syncRecentAsPlaylist = true;
            try {
                HostLocale.setOverrideForTest(AppLang.ZH_CN);
                engine.sync(client, msg -> {});
                String favSpwId =
                        store.snapshot()
                                .playlistsByEmbyId
                                .get(SyncStateStore.FAVORITES_PLAYLIST_ID)
                                .spwPlaylistId();
                String recentSpwId =
                        store.snapshot()
                                .playlistsByEmbyId
                                .get(SyncStateStore.RECENT_PLAYLIST_ID)
                                .spwPlaylistId();
                check(
                        lib.playlists.get(favSpwId).title().equals(I18n.of(AppLang.ZH_CN).favoritesPlaylistTitle)
                                && lib.playlists.get(favSpwId).description().equals(I18n.of(AppLang.ZH_CN).favoritesPlaylistDesc),
                        "Favorites playlist localized to ZH_CN");
                check(
                        lib.playlists.get(recentSpwId).title().equals(I18n.of(AppLang.ZH_CN).recentPlaylistTitle)
                                && lib.playlists.get(recentSpwId).description().equals(I18n.of(AppLang.ZH_CN).recentPlaylistDesc),
                        "Recent playlist localized to ZH_CN");

                int updatesBeforeSameLang = lib.playlistMetadataUpdates.get();
                engine.sync(client, msg -> {});
                check(
                        lib.playlistMetadataUpdates.get() == updatesBeforeSameLang,
                        "No redundant playlist metadata updates when language unchanged");

                // 切换为 English 后同步：原地更新标题与简介，不重建歌单 ID
                HostLocale.setOverrideForTest(AppLang.EN);
                engine.sync(client, msg -> {});
                check(
                        store.snapshot()
                                .playlistsByEmbyId
                                .get(SyncStateStore.FAVORITES_PLAYLIST_ID)
                                .spwPlaylistId()
                                .equals(favSpwId),
                        "Favorites playlist ID preserved across language switch");
                check(
                        store.snapshot()
                                .playlistsByEmbyId
                                .get(SyncStateStore.RECENT_PLAYLIST_ID)
                                .spwPlaylistId()
                                .equals(recentSpwId),
                        "Recent playlist ID preserved across language switch");
                check(
                        lib.playlistMetadataUpdates.get() == updatesBeforeSameLang + 2,
                        "Both virtual playlists updated in-place on EN switch");
                check(
                        lib.playlists.get(favSpwId).title().equals(I18n.of(AppLang.EN).favoritesPlaylistTitle)
                                && lib.playlists.get(favSpwId).description().equals(I18n.of(AppLang.EN).favoritesPlaylistDesc),
                        "Favorites playlist title & desc updated to EN");
                check(
                        lib.playlists.get(recentSpwId).title().equals(I18n.of(AppLang.EN).recentPlaylistTitle)
                                && lib.playlists.get(recentSpwId).description().equals(I18n.of(AppLang.EN).recentPlaylistDesc),
                        "Recent playlist title & desc updated to EN");

                // 再切换为繁體中文后同步
                HostLocale.setOverrideForTest(AppLang.ZH_TW);
                engine.sync(client, msg -> {});
                check(
                        lib.playlistMetadataUpdates.get() == updatesBeforeSameLang + 4,
                        "Both virtual playlists updated in-place on ZH_TW switch");
                check(
                        lib.playlists.get(favSpwId).title().equals(I18n.of(AppLang.ZH_TW).favoritesPlaylistTitle)
                                && lib.playlists.get(favSpwId).description().equals(I18n.of(AppLang.ZH_TW).favoritesPlaylistDesc),
                        "Favorites playlist title & desc updated to ZH_TW");
                check(
                        lib.playlists.get(recentSpwId).title().equals(I18n.of(AppLang.ZH_TW).recentPlaylistTitle)
                                && lib.playlists.get(recentSpwId).description().equals(I18n.of(AppLang.ZH_TW).recentPlaylistDesc),
                        "Recent playlist title & desc updated to ZH_TW");
            } finally {
                HostLocale.clearForTest();
            }

            // 关闭「Emby 最近新增」后下次同步自动清理
            store.snapshot().syncFavoritesAsPlaylist = false;
            store.snapshot().syncRecentAsPlaylist = false;
            engine.sync(client, msg -> {});
            check(
                    !store.snapshot().playlistsByEmbyId.containsKey(SyncStateStore.RECENT_PLAYLIST_ID),
                    "Recently Added playlist removed when disabled");
            check(lib.playlists.containsKey("local-pl-1"), "Local playlist still intact after disabling smart playlists");

            // 6. 一键清除已导入曲库
            engine.clearImportedLibrary(msg -> {});
            check(lib.tracks.size() == 1 && lib.tracks.containsKey("local-track-1"), "Only local track remains after clear");
            check(lib.playlists.size() == 1 && lib.playlists.containsKey("local-pl-1"), "Only local playlist remains after clear");
            check(lib.artists.get("Keiichi Okabe").cover().equals("D:\\CustomAvatars\\okabe.jpg"), "User-edited artist cover preserved after clear");
            check(lib.artists.get("Hikaru Utada").cover().isEmpty(), "Emby artist virtual cover cleared");
            check(store.snapshot().tracksBySpwId.isEmpty() && store.snapshot().playlistsBySpwId.isEmpty(), "Sync store cleared");
        } finally {
            deleteTree(tmp);
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError("FAILED: " + message);
    }

    private static void deleteTree(Path root) throws Exception {
        try (var s = Files.walk(root)) {
            s.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        }
    }
}
