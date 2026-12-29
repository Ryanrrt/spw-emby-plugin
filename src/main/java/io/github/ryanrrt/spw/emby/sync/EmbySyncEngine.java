package io.github.ryanrrt.spw.emby.sync;

import io.github.ryanrrt.spw.emby.i18n.I18n;
import io.github.ryanrrt.spw.emby.model.EmbyModels;
import io.github.ryanrrt.spw.emby.model.EmbyModels.*;
import io.github.ryanrrt.spw.emby.model.EmbyUri;
import io.github.ryanrrt.spw.emby.net.EmbyClient;
import io.github.ryanrrt.spw.emby.sync.NativeLibraryPort.*;
import io.github.ryanrrt.spw.emby.sync.SyncStateStore.*;
import java.util.*;
import java.util.function.Consumer;

/**
 * M1 单向/增量同步引擎：将 Emby 音乐库（曲目、音质、红心、艺术家头图与红心、歌单）
 * 安全同步到 SPW 原生曲库，严格与用户本地文件隔离，并支持一键彻底清理。
 */
public final class EmbySyncEngine {
    public record SyncSummary(int tracks, int artists, int playlists, int removedTracks) {
        public String message() {
            return I18n.current().syncSummary(tracks, artists, playlists, removedTracks);
        }
    }

    private final NativeLibraryPort library;
    private final SyncStateStore store;
    private final Object syncLock = new Object();
    private volatile boolean syncing;

    public EmbySyncEngine(NativeLibraryPort library, SyncStateStore store) {
        this.library = library;
        this.store = store;
    }

    public boolean isSyncing() {
        return syncing;
    }

    public Object lock() {
        return syncLock;
    }

    /** 执行全量/增量同步：Emby → SPW 原生 Track / Album / Artist / Playlist。 */
    public SyncSummary sync(EmbyClient client, Consumer<String> progress) throws Exception {
        synchronized (syncLock) {
            syncing = true;
            try {
                String identity = client.identity();
                State st = store.snapshot();
                if (!st.serverIdentity.isBlank() && !st.serverIdentity.equals(identity)) {
                    // 切换了不同的 Emby 服务器或账号：先清理旧服务器导入的曲目，避免跨账号串库。
                    clearImportedLocked(progress);
                }
                st.serverIdentity = identity;

                // 1. 拉取 Emby 音频曲目
                progress.accept(I18n.current().syncProgressFetchingSongs);
                List<String> libs =
                        st.selectedLibraryIds.isEmpty() ? List.of("") : List.copyOf(st.selectedLibraryIds);
                Map<String, Song> remoteSongs = new LinkedHashMap<>();
                for (String libId : libs) {
                    int offset = 0;
                    while (true) {
                        List<Song> page = client.allSongs(libId, offset, EmbyClient.SYNC_PAGE_SIZE);
                        for (Song s : page) remoteSongs.putIfAbsent(s.id(), s);
                        if (page.size() < EmbyClient.SYNC_PAGE_SIZE) break;
                        offset += page.size();
                        progress.accept(
                                I18n.current().syncProgressFetchingSongsCount(remoteSongs.size()));
                    }
                }

                // 2. 与 SPW 现有 Track 对比（只处理 spw-emby- 前缀，绝不触碰本地文件）
                progress.accept(I18n.current().syncProgressSyncingTracks(remoteSongs.size()));
                List<TrackRecord> existingAll = library.readAllTracks();
                Map<String, TrackRecord> existingEmby = new LinkedHashMap<>();
                int maxOrder = 0;
                for (TrackRecord tr : existingAll) {
                    if (tr.order() > maxOrder) maxOrder = tr.order();
                    if (EmbyUri.isEmbyTrackId(tr.id())) existingEmby.put(tr.id(), tr);
                }

                List<TrackRecord> toInsert = new ArrayList<>();
                List<TrackRecord> toUpdate = new ArrayList<>();
                List<TrackRecord> favUpdates = new ArrayList<>();
                Set<String> activeSpwTrackIds = new HashSet<>();
                Map<String, String> embyToSpwTrackId = new HashMap<>(remoteSongs.size());

                int nextOrder = maxOrder + 1;
                long now = System.currentTimeMillis();
                for (Song song : remoteSongs.values()) {
                    String spwId = EmbyUri.trackId(identity, song.id());
                    activeSpwTrackIds.add(spwId);
                    embyToSpwTrackId.put(song.id(), spwId);
                    String uri = EmbyUri.songUri(identity, song.id());
                    // 附带 #emby-v3 盐值确保启用原生 Coil3 封面桥接后刷新此前写入的 Coil3 负缓存
                    int coverRev =
                            song.coverTag().isBlank()
                                    ? 3
                                    : Math.abs((song.coverTag() + "#emby-v3").hashCode());
                    TrackRecord old = existingEmby.get(spwId);
                    int order = old != null ? old.order() : nextOrder++;
                    long added = song.addedTimeMs() > 0 ? song.addedTimeMs() : (old != null ? old.addedTimeMs() : now);
                    TrackRecord record =
                            new TrackRecord(
                                    spwId,
                                    song.title(),
                                    song.artist(),
                                    song.album(),
                                    song.albumArtist().isBlank() ? song.artist() : song.albumArtist(),
                                    song.genre(),
                                    song.year(),
                                    song.spwTrackNumber(),
                                    song.favorite(),
                                    Math.max(song.playCount(), old != null ? old.playCount() : 0),
                                    order,
                                    uri,
                                    true,
                                    song.sizeBytes(),
                                    added,
                                    added,
                                    coverRev,
                                    song.durationMs(),
                                    song.bitsPerSample(),
                                    song.sampleRate(),
                                    song.bitrateKbps());
                    if (old == null) {
                        toInsert.add(record);
                    } else {
                        if (!sameMetadata(old, record)) toUpdate.add(record);
                        if (old.favorite() != record.favorite()) favUpdates.add(record);
                    }
                    st.putTrack(
                            new SyncedTrack(
                                    spwId,
                                    song.id(),
                                    song.mediaSourceId(),
                                    song.coverItemId(),
                                    song.coverTag(),
                                    song.favorite()));
                }

                List<String> removedTrackIds = new ArrayList<>();
                for (String existingId : existingEmby.keySet()) {
                    if (!activeSpwTrackIds.contains(existingId)) {
                        removedTrackIds.add(existingId);
                        st.removeTrackBySpwId(existingId);
                    }
                }

                if (!removedTrackIds.isEmpty()) library.deleteTrackIds(removedTrackIds);
                if (!toInsert.isEmpty()) library.insertTracks(toInsert);
                if (!toUpdate.isEmpty()) library.updateTracks(toUpdate);
                for (TrackRecord f : favUpdates) {
                    library.updateTrackFavorite(f.id(), f.favorite());
                }

                // 触发 SPW 重建 Genre / Album / Artist / TrackArtist 派生表（防止首次发射跳过导致专辑与艺术家栏为空）
                boolean tracksChanged =
                        !removedTrackIds.isEmpty() || !toInsert.isEmpty() || !toUpdate.isEmpty();
                boolean needsRebuild =
                        tracksChanged
                                || (!remoteSongs.isEmpty() && library.readAllArtists().isEmpty());
                if (needsRebuild) {
                    progress.accept(I18n.current().syncProgressRebuildingIndex);
                    library.rebuildDerivedLibraries();
                }

                // 3. 拉取 Emby 艺术家信息（合并 Artists 与 AlbumArtists）并同步头图与红心
                progress.accept(I18n.current().syncProgressSyncingArtists);
                Map<String, ArtistInfo> remoteArtists = new LinkedHashMap<>();
                for (String libId : libs) {
                    collectArtists(client, libId, false, remoteArtists);
                    collectArtists(client, libId, true, remoteArtists);
                }
                int syncedArtists = applyArtists(identity, remoteArtists, st);

                // 4. 拉取 Emby 歌单并同步到 SPW 原生歌单
                progress.accept(I18n.current().syncProgressSyncingPlaylists);
                List<PlaylistInfo> remotePlaylists = new ArrayList<>();
                int plOffset = 0;
                while (true) {
                    List<PlaylistInfo> page = client.allPlaylists(plOffset, EmbyClient.SYNC_PAGE_SIZE);
                    remotePlaylists.addAll(page);
                    if (page.size() < EmbyClient.SYNC_PAGE_SIZE) break;
                    plOffset += page.size();
                }
                List<String> favoriteTrackIds = new ArrayList<>();
                for (Song song : remoteSongs.values()) {
                    if (song.favorite()) {
                        String spwId = embyToSpwTrackId.get(song.id());
                        if (spwId != null) favoriteTrackIds.add(spwId);
                    }
                }
                List<String> recentTrackIds =
                        st.syncRecentAsPlaylist
                                ? collectRecentTrackIds(client, libs, embyToSpwTrackId)
                                : List.of();
                int syncedPlaylists =
                        applyPlaylists(
                                client,
                                remotePlaylists,
                                embyToSpwTrackId,
                                favoriteTrackIds,
                                recentTrackIds,
                                st);

                st.lastSyncEpochMs = System.currentTimeMillis();
                store.save();
                SyncSummary summary =
                        new SyncSummary(
                                remoteSongs.size(),
                                syncedArtists,
                                syncedPlaylists,
                                removedTrackIds.size());
                progress.accept(summary.message());
                return summary;
            } finally {
                syncing = false;
            }
        }
    }

    private int applyArtists(
            String identity, Map<String, ArtistInfo> remoteArtists, State st) throws Exception {
        for (ArtistInfo info : remoteArtists.values()) {
            st.putArtist(
                    new SyncedArtist(info.name(), info.id(), info.coverTag(), info.favorite()));
        }
        // 等待 SPW RepoService.rebuildMusicLibrary() 异步重建完 Artist 表（最多 6 秒，检测到非空且数量稳定即继续）
        List<ArtistRecord> currentArtists = library.readAllArtists();
        if (!remoteArtists.isEmpty()) {
            int lastCount = currentArtists.size();
            int stableRounds = 0;
            for (int attempt = 0; attempt < 24; attempt++) {
                if (lastCount > 0 && stableRounds >= 1) break;
                Thread.sleep(250);
                currentArtists = library.readAllArtists();
                int nowCount = currentArtists.size();
                if (nowCount > 0 && nowCount == lastCount) {
                    stableRounds++;
                } else {
                    stableRounds = 0;
                    lastCount = nowCount;
                }
            }
        }
        Map<String, ArtistRecord> byName = new HashMap<>(currentArtists.size());
        for (ArtistRecord a : currentArtists) byName.put(a.name(), a);

        List<ArtistRecord> coverUpdates = new ArrayList<>();
        int count = 0;
        for (ArtistInfo info : remoteArtists.values()) {
            ArtistRecord existing = byName.get(info.name());
            if (existing == null) continue;
            count++;
            boolean favChanged = existing.favorite() != info.favorite();
            if (favChanged) {
                library.updateArtistFavorite(info.name(), info.favorite());
            }
            if (st.syncArtistCovers && info.hasCover() && !existing.userEdited()) {
                String artistUri = EmbyUri.artistUri(identity, info.id());
                int rev = Math.abs((info.coverTag() + "#emby-art-v3").hashCode());
                if (!artistUri.equals(existing.cover()) || existing.coverRevision() != rev) {
                    coverUpdates.add(
                            new ArtistRecord(
                                    existing.name(),
                                    existing.albumArtist(),
                                    artistUri,
                                    System.currentTimeMillis(),
                                    rev,
                                    existing.about().isBlank() ? info.overview() : existing.about(),
                                    existing.website(),
                                    info.favorite(),
                                    false));
                }
            }
        }
        if (!coverUpdates.isEmpty()) library.updateArtists(coverUpdates);
        return count;
    }

    private static void collectArtists(
            EmbyClient client,
            String libId,
            boolean albumArtists,
            Map<String, ArtistInfo> target)
            throws Exception {
        int offset = 0;
        while (true) {
            List<ArtistInfo> page =
                    albumArtists
                            ? client.allAlbumArtists(libId, offset, EmbyClient.SYNC_PAGE_SIZE)
                            : client.allArtists(libId, offset, EmbyClient.SYNC_PAGE_SIZE);
            for (ArtistInfo a : page) {
                if (a.name().isBlank()) continue;
                ArtistInfo existing = target.get(a.name());
                if (existing == null || (!existing.hasCover() && a.hasCover())) {
                    target.put(a.name(), a);
                }
            }
            if (page.size() < EmbyClient.SYNC_PAGE_SIZE) break;
            offset += page.size();
        }
    }

    private static List<String> collectRecentTrackIds(
            EmbyClient client, List<String> libs, Map<String, String> embyToSpwTrackId)
            throws Exception {
        Map<String, Song> merged = new LinkedHashMap<>();
        for (String libId : libs) {
            for (Song s : client.recentSongs(libId, SyncStateStore.RECENT_PLAYLIST_LIMIT)) {
                merged.putIfAbsent(s.id(), s);
            }
        }
        List<Song> ordered = new ArrayList<>(merged.values());
        if (libs.size() > 1) {
            ordered.sort(Comparator.comparingLong(Song::addedTimeMs).reversed());
        }
        Set<String> trackIds = new LinkedHashSet<>();
        for (Song s : ordered) {
            String spwId = embyToSpwTrackId.get(s.id());
            if (spwId != null) {
                trackIds.add(spwId);
                if (trackIds.size() >= SyncStateStore.RECENT_PLAYLIST_LIMIT) break;
            }
        }
        return new ArrayList<>(trackIds);
    }

    private int applyPlaylists(
            EmbyClient client,
            List<PlaylistInfo> remotePlaylists,
            Map<String, String> embyToSpwTrackId,
            List<String> favoriteTrackIds,
            List<String> recentTrackIds,
            State st)
            throws Exception {
        List<PlaylistRecord> spwPlaylists = library.readAllPlaylists();
        Map<String, PlaylistRecord> spwById = new HashMap<>(spwPlaylists.size());
        for (PlaylistRecord p : spwPlaylists) spwById.put(p.id(), p);

        Set<String> activeEmbyPlaylistIds = new HashSet<>();
        int count = 0;

        // 4a. 可选将 Emby 红心（收藏）歌曲同步为 SPW 原生歌单「Emby 收藏」
        if (st.syncFavoritesAsPlaylist) {
            List<String> dedupFavs = new ArrayList<>(new LinkedHashSet<>(favoriteTrackIds));
            SyncedPlaylist existingMapped =
                    st.playlistsByEmbyId.get(SyncStateStore.FAVORITES_PLAYLIST_ID);
            if (!dedupFavs.isEmpty() || existingMapped != null) {
                activeEmbyPlaylistIds.add(SyncStateStore.FAVORITES_PLAYLIST_ID);
                syncSinglePlaylist(
                        SyncStateStore.FAVORITES_PLAYLIST_ID,
                        I18n.current().favoritesPlaylistTitle,
                        I18n.current().favoritesPlaylistDesc,
                        dedupFavs,
                        Map.of(),
                        spwById,
                        st,
                        true);
                count++;
            }
        }

        // 4b. 可选将 Emby 最近新增的前 50 首歌曲同步为只读智能歌单「Emby 最近新增」
        if (st.syncRecentAsPlaylist) {
            List<String> dedupRecent = new ArrayList<>(new LinkedHashSet<>(recentTrackIds));
            SyncedPlaylist existingMapped =
                    st.playlistsByEmbyId.get(SyncStateStore.RECENT_PLAYLIST_ID);
            if (!dedupRecent.isEmpty() || existingMapped != null) {
                activeEmbyPlaylistIds.add(SyncStateStore.RECENT_PLAYLIST_ID);
                syncSinglePlaylist(
                        SyncStateStore.RECENT_PLAYLIST_ID,
                        I18n.current().recentPlaylistTitle,
                        I18n.current().recentPlaylistDesc,
                        dedupRecent,
                        Map.of(),
                        spwById,
                        st,
                        true);
                count++;
            }
        }

        for (PlaylistInfo pl : remotePlaylists) {
            activeEmbyPlaylistIds.add(pl.id());
            List<Song> plSongs = client.playlistSongs(pl.id());
            // SPW PlaylistDao.insertImportedPlaylist 禁止重复曲目，按原顺序去重后再导入
            Set<String> seenTrackIds = new LinkedHashSet<>(plSongs.size());
            Map<String, String> entriesBySongId = new LinkedHashMap<>();
            for (Song s : plSongs) {
                String spwTrackId = embyToSpwTrackId.get(s.id());
                if (spwTrackId != null && seenTrackIds.add(spwTrackId)) {
                    if (!s.playlistItemId().isBlank()) {
                        entriesBySongId.put(s.id(), s.playlistItemId());
                    }
                }
            }
            List<String> targetTrackIds = new ArrayList<>(seenTrackIds);
            syncSinglePlaylist(
                    pl.id(),
                    pl.name(),
                    pl.overview(),
                    targetTrackIds,
                    entriesBySongId,
                    spwById,
                    st,
                    false);
            count++;
        }

        // 仅删除曾经由本插件同步且在 Emby 端已删除（或已关闭红心歌单）的歌单，绝不删除用户本地歌单
        List<String> toDeleteSpwIds = new ArrayList<>();
        for (SyncedPlaylist p : new ArrayList<>(st.playlistsBySpwId.values())) {
            if (!activeEmbyPlaylistIds.contains(p.embyPlaylistId())) {
                toDeleteSpwIds.add(p.spwPlaylistId());
                st.removePlaylistBySpwId(p.spwPlaylistId());
            }
        }
        if (!toDeleteSpwIds.isEmpty()) library.deletePlaylists(toDeleteSpwIds);
        return count;
    }

    private void syncSinglePlaylist(
            String embyPlaylistId,
            String name,
            String description,
            List<String> targetTrackIds,
            Map<String, String> entriesBySongId,
            Map<String, PlaylistRecord> spwById,
            State st,
            boolean updateMetadataIfChanged)
            throws Exception {
        String safeTitle = name == null ? "" : name;
        String safeDesc = description == null ? "" : description;
        SyncedPlaylist mapped = st.playlistsByEmbyId.get(embyPlaylistId);
        PlaylistRecord existing = mapped == null ? null : spwById.get(mapped.spwPlaylistId());
        if (existing == null) {
            if (mapped != null) st.removePlaylistBySpwId(mapped.spwPlaylistId());
            String createdId = library.createPlaylist(safeTitle, safeDesc, targetTrackIds);
            st.putPlaylist(
                    new SyncedPlaylist(
                            createdId,
                            embyPlaylistId,
                            safeTitle,
                            List.copyOf(targetTrackIds),
                            entriesBySongId));
        } else {
            if (updateMetadataIfChanged
                    && (!Objects.equals(existing.title(), safeTitle)
                            || !Objects.equals(existing.description(), safeDesc))) {
                library.updatePlaylistMetadata(existing.id(), safeTitle, safeDesc);
            }
            Set<String> currentSet = new LinkedHashSet<>(existing.trackIds());
            Set<String> targetSet = new LinkedHashSet<>(targetTrackIds);
            List<String> toAdd =
                    targetTrackIds.stream().filter(id -> !currentSet.contains(id)).toList();
            List<String> toRemove =
                    existing.trackIds().stream()
                            .filter(id -> EmbyUri.isEmbyTrackId(id) && !targetSet.contains(id))
                            .toList();
            if (!toAdd.isEmpty()) library.addTracksToPlaylist(existing.id(), toAdd);
            if (!toRemove.isEmpty()) library.removeTracksFromPlaylist(existing.id(), toRemove);
            st.putPlaylist(
                    new SyncedPlaylist(
                            existing.id(),
                            embyPlaylistId,
                            safeTitle,
                            List.copyOf(targetTrackIds),
                            entriesBySongId));
        }
    }

    /** 一键彻底清理本插件导入到 SPW 的全部曲目与同步歌单，不触碰用户本地文件。 */
    public void clearImportedLibrary(Consumer<String> progress) throws Exception {
        synchronized (syncLock) {
            syncing = true;
            try {
                clearImportedLocked(progress);
            } finally {
                syncing = false;
            }
        }
    }

    private void clearImportedLocked(Consumer<String> progress) throws Exception {
        progress.accept(I18n.current().syncProgressClearing);
        State st = store.snapshot();
        List<String> syncedPlaylistIds = new ArrayList<>(st.playlistsBySpwId.keySet());
        if (!syncedPlaylistIds.isEmpty()) {
            library.deletePlaylists(syncedPlaylistIds);
        }
        List<String> embyTrackIds = new ArrayList<>();
        for (TrackRecord tr : library.readAllTracks()) {
            if (EmbyUri.isEmbyTrackId(tr.id()) || EmbyUri.isEmbyUri(tr.path())) {
                embyTrackIds.add(tr.id());
            }
        }
        if (!embyTrackIds.isEmpty()) {
            library.deleteTrackIds(embyTrackIds);
        }
        // 清理残留的 Emby 艺术家虚拟封面指针，保留本地艺术家
        List<ArtistRecord> artistCleanups = new ArrayList<>();
        for (ArtistRecord a : library.readAllArtists()) {
            if (EmbyUri.isEmbyUri(a.cover())) {
                artistCleanups.add(
                        new ArtistRecord(
                                a.name(),
                                a.albumArtist(),
                                "",
                                System.currentTimeMillis(),
                                a.coverRevision() + 1,
                                a.about(),
                                a.website(),
                                a.favorite(),
                                a.userEdited()));
            }
        }
        if (!artistCleanups.isEmpty()) library.updateArtists(artistCleanups);
        if (!embyTrackIds.isEmpty()) library.rebuildDerivedLibraries();
        st.clearSyncedData();
        store.save();
        progress.accept(I18n.current().syncProgressCleared(embyTrackIds.size()));
    }

    private static boolean sameMetadata(TrackRecord a, TrackRecord b) {
        return Objects.equals(a.title(), b.title())
                && Objects.equals(a.artist(), b.artist())
                && Objects.equals(a.album(), b.album())
                && Objects.equals(a.albumArtist(), b.albumArtist())
                && Objects.equals(a.genre(), b.genre())
                && a.year() == b.year()
                && a.number() == b.number()
                && Objects.equals(a.path(), b.path())
                && a.readable() == b.readable()
                && a.durationMs() == b.durationMs()
                && a.coverRevision() == b.coverRevision()
                && a.bitsPerSample() == b.bitsPerSample()
                && a.sampleRate() == b.sampleRate();
    }
}
