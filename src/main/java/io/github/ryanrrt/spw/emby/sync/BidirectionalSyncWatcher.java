package io.github.ryanrrt.spw.emby.sync;

import io.github.ryanrrt.spw.emby.i18n.I18n;
import io.github.ryanrrt.spw.emby.model.EmbyModels.Song;
import io.github.ryanrrt.spw.emby.model.EmbyUri;
import io.github.ryanrrt.spw.emby.net.EmbyClient;
import io.github.ryanrrt.spw.emby.sync.NativeLibraryPort.*;
import io.github.ryanrrt.spw.emby.sync.SyncStateStore.*;
import java.util.*;
import java.util.function.Consumer;

/**
 * M2 双向同步监听与写回器：
 * - 检测 SPW 原生界面中用户对歌曲红心、艺术家红心、歌单增删歌曲（及新建歌单）的修改；
 * - 对比 SyncStateStore 基线防回环，异步写回 Emby 服务端；
 * - 若 SPW RepoService 重置了 Emby 艺术家的默认封面，自动补回 Emby 艺术家头图。
 */
public final class BidirectionalSyncWatcher {
    private final NativeLibraryPort library;
    private final SyncStateStore store;
    private final EmbySyncEngine engine;

    public BidirectionalSyncWatcher(
            NativeLibraryPort library, SyncStateStore store, EmbySyncEngine engine) {
        this.library = library;
        this.store = store;
        this.engine = engine;
    }

    /** 执行一次增量变更检测与写回，返回本次向 Emby 推送的变更条数。 */
    public int pollOnce(EmbyClient client, Consumer<String> notice) throws Exception {
        if (client == null || engine.isSyncing()) return 0;
        State st = store.snapshot();
        if (!st.bidirectionalSync || st.tracksBySpwId.isEmpty()) return 0;
        if (!client.identity().equals(st.serverIdentity)) return 0;

        synchronized (engine.lock()) {
            if (engine.isSyncing()) return 0;
            int pushed = 0;
            boolean dirty = false;

            // 1. 歌曲红心写回
            for (TrackRecord tr : library.readAllTracks()) {
                SyncedTrack synced = st.tracksBySpwId.get(tr.id());
                if (synced == null) continue;
                if (tr.favorite() != synced.lastSyncedFavorite()) {
                    client.setFavorite(synced.embySongId(), tr.favorite());
                    st.putTrack(
                            new SyncedTrack(
                                    synced.spwTrackId(),
                                    synced.embySongId(),
                                    synced.mediaSourceId(),
                                    synced.coverItemId(),
                                    synced.coverTag(),
                                    tr.favorite()));
                    pushed++;
                    dirty = true;
                }
            }

            // 2. 艺术家红心写回 + 艺术家头图守护（防止 RepoService 重建时覆盖回曲目封面）
            List<ArtistRecord> coverRestores = new ArrayList<>();
            for (ArtistRecord a : library.readAllArtists()) {
                SyncedArtist synced = st.artistsByName.get(a.name());
                if (synced == null) continue;
                if (a.favorite() != synced.lastSyncedFavorite()) {
                    client.setFavorite(synced.embyArtistId(), a.favorite());
                    st.putArtist(
                            new SyncedArtist(
                                    synced.artistName(),
                                    synced.embyArtistId(),
                                    synced.coverTag(),
                                    a.favorite()));
                    pushed++;
                    dirty = true;
                }
                if (st.syncArtistCovers && !synced.coverTag().isBlank() && !a.userEdited()) {
                    String expected = EmbyUri.artistUri(st.serverIdentity, synced.embyArtistId());
                    if (!expected.equals(a.cover())) {
                        coverRestores.add(
                                new ArtistRecord(
                                        a.name(),
                                        a.albumArtist(),
                                        expected,
                                        System.currentTimeMillis(),
                                        Math.abs((synced.coverTag() + "#emby-art-v3").hashCode()),
                                        a.about(),
                                        a.website(),
                                        a.favorite(),
                                        false));
                    }
                }
            }
            if (!coverRestores.isEmpty()) library.updateArtists(coverRestores);

            // 3. 歌单增删曲目写回 & 新建纯 Emby 歌单可选自动推送
            for (PlaylistRecord pl : library.readAllPlaylists()) {
                SyncedPlaylist synced = st.playlistsBySpwId.get(pl.id());
                if (synced != null) {
                    pushed += syncPlaylistDiff(client, pl, synced, st);
                    if (pushed > 0) dirty = true;
                } else if (st.autoPushNewPlaylists && !pl.trackIds().isEmpty()) {
                    boolean allEmby = pl.trackIds().stream().allMatch(st.tracksBySpwId::containsKey);
                    if (allEmby) {
                        pushNewPlaylistLocked(client, pl, st);
                        pushed++;
                        dirty = true;
                        notice.accept(I18n.current().noticeAutoPushedPlaylist(pl.title()));
                    }
                }
            }

            if (dirty) store.save();
            return pushed;
        }
    }

    /** 手动将 SPW 中的指定歌单推送到 Emby（即使未开启自动推送）。 */
    public String pushPlaylistToEmby(EmbyClient client, String spwPlaylistId) throws Exception {
        synchronized (engine.lock()) {
            State st = store.snapshot();
            for (PlaylistRecord pl : library.readAllPlaylists()) {
                if (!pl.id().equals(spwPlaylistId)) continue;
                if (st.playlistsBySpwId.containsKey(pl.id())) {
                    return I18n.current().playlistAlreadyLinked(pl.title());
                }
                pushNewPlaylistLocked(client, pl, st);
                store.save();
                return I18n.current().playlistPushed(pl.title());
            }
            throw new IllegalArgumentException(I18n.current().errPlaylistNotFound);
        }
    }

    private void pushNewPlaylistLocked(EmbyClient client, PlaylistRecord pl, State st)
            throws Exception {
        List<String> songIds = new ArrayList<>();
        List<String> syncedTrackIds = new ArrayList<>();
        for (String tid : pl.trackIds()) {
            SyncedTrack t = st.tracksBySpwId.get(tid);
            if (t != null) {
                songIds.add(t.embySongId());
                syncedTrackIds.add(tid);
            }
        }
        if (songIds.isEmpty())
            throw new IllegalArgumentException(I18n.current().errPlaylistNoEmbySongs);
        String embyId = client.createPlaylist(pl.title(), songIds);
        Map<String, String> entryMap = fetchEntryIds(client, embyId);
        st.putPlaylist(
                new SyncedPlaylist(pl.id(), embyId, pl.title(), syncedTrackIds, entryMap));
    }

    private int syncPlaylistDiff(
            EmbyClient client, PlaylistRecord pl, SyncedPlaylist synced, State st)
            throws Exception {
        // 「Emby 最近新增」为只读智能歌单，不向 Emby 写回变更。
        if (SyncStateStore.RECENT_PLAYLIST_ID.equals(synced.embyPlaylistId())) {
            return 0;
        }
        List<String> currentEmbyTrackIds =
                pl.trackIds().stream().filter(st.tracksBySpwId::containsKey).toList();
        Set<String> currentSet = new LinkedHashSet<>(currentEmbyTrackIds);
        Set<String> baselineSet = new LinkedHashSet<>(synced.trackIds());
        if (currentSet.equals(baselineSet)) return 0;

        List<String> addedSongIds = new ArrayList<>();
        for (String tid : currentEmbyTrackIds) {
            if (!baselineSet.contains(tid)) {
                SyncedTrack t = st.tracksBySpwId.get(tid);
                if (t != null) addedSongIds.add(t.embySongId());
            }
        }
        List<String> removedSongIds = new ArrayList<>();
        for (String tid : synced.trackIds()) {
            if (!currentSet.contains(tid)) {
                SyncedTrack t = st.tracksBySpwId.get(tid);
                if (t != null) removedSongIds.add(t.embySongId());
            }
        }

        int ops = 0;
        if (SyncStateStore.FAVORITES_PLAYLIST_ID.equals(synced.embyPlaylistId())) {
            // 「Emby 收藏」虚拟歌单：增删歌曲直接双向写回 Emby 歌曲红心状态
            for (String tid : currentEmbyTrackIds) {
                if (!baselineSet.contains(tid)) {
                    SyncedTrack t = st.tracksBySpwId.get(tid);
                    if (t != null) {
                        client.setFavorite(t.embySongId(), true);
                        st.putTrack(
                                new SyncedTrack(
                                        t.spwTrackId(),
                                        t.embySongId(),
                                        t.mediaSourceId(),
                                        t.coverItemId(),
                                        t.coverTag(),
                                        true));
                        library.updateTrackFavorite(tid, true);
                        ops++;
                    }
                }
            }
            for (String tid : synced.trackIds()) {
                if (!currentSet.contains(tid)) {
                    SyncedTrack t = st.tracksBySpwId.get(tid);
                    if (t != null) {
                        client.setFavorite(t.embySongId(), false);
                        st.putTrack(
                                new SyncedTrack(
                                        t.spwTrackId(),
                                        t.embySongId(),
                                        t.mediaSourceId(),
                                        t.coverItemId(),
                                        t.coverTag(),
                                        false));
                        library.updateTrackFavorite(tid, false);
                        ops++;
                    }
                }
            }
            st.putPlaylist(
                    new SyncedPlaylist(
                            pl.id(),
                            SyncStateStore.FAVORITES_PLAYLIST_ID,
                            pl.title(),
                            currentEmbyTrackIds,
                            Map.of()));
            return ops;
        }
        if (!addedSongIds.isEmpty()) {
            client.addPlaylistItems(synced.embyPlaylistId(), addedSongIds);
            ops++;
        }
        if (!removedSongIds.isEmpty()) {
            Map<String, String> entryIds = synced.entryIdsBySongId();
            if (entryIds.isEmpty()) entryIds = fetchEntryIds(client, synced.embyPlaylistId());
            List<String> toDeleteEntries = new ArrayList<>();
            for (String songId : removedSongIds) {
                String entryId = entryIds.get(songId);
                if (entryId != null && !entryId.isBlank()) toDeleteEntries.add(entryId);
            }
            if (!toDeleteEntries.isEmpty()) {
                client.removePlaylistItems(synced.embyPlaylistId(), toDeleteEntries);
                ops++;
            }
        }
        Map<String, String> refreshedEntries = fetchEntryIds(client, synced.embyPlaylistId());
        st.putPlaylist(
                new SyncedPlaylist(
                        pl.id(),
                        synced.embyPlaylistId(),
                        pl.title(),
                        currentEmbyTrackIds,
                        refreshedEntries));
        return ops;
    }

    private static Map<String, String> fetchEntryIds(EmbyClient client, String embyPlaylistId) {
        Map<String, String> map = new LinkedHashMap<>();
        try {
            for (Song s : client.playlistSongs(embyPlaylistId)) {
                if (!s.playlistItemId().isBlank()) map.put(s.id(), s.playlistItemId());
            }
        } catch (Exception ignored) {
        }
        return map;
    }
}
