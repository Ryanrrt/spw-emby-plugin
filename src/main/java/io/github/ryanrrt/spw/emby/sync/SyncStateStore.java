package io.github.ryanrrt.spw.emby.sync;

import io.github.ryanrrt.spw.emby.net.Json;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/**
 * 持久化 Emby ⇄ SPW 原生曲库映射与双向同步基线（防回环、冷启动秒解析封面与流媒体）。
 */
public final class SyncStateStore {
    public static final String FAVORITES_PLAYLIST_ID = "__spw_emby_favorites__";
    public static final String FAVORITES_PLAYLIST_TITLE = "Emby 收藏";
    public static final String RECENT_PLAYLIST_ID = "__spw_emby_recent__";
    public static final int RECENT_PLAYLIST_LIMIT = 50;

    public record SyncedTrack(
            String spwTrackId,
            String embySongId,
            String mediaSourceId,
            String coverItemId,
            String coverTag,
            boolean lastSyncedFavorite) {}

    public record SyncedArtist(
            String artistName,
            String embyArtistId,
            String coverTag,
            boolean lastSyncedFavorite) {}

    public record SyncedPlaylist(
            String spwPlaylistId,
            String embyPlaylistId,
            String name,
            List<String> trackIds,
            Map<String, String> entryIdsBySongId) {}

    public static final class State {
        public String serverIdentity = "";
        public List<String> selectedLibraryIds = new ArrayList<>();
        public boolean autoSyncOnStartup = true;
        public boolean syncArtistCovers = true;
        public boolean syncFavoritesAsPlaylist = true;
        public boolean syncRecentAsPlaylist = false;
        public int autoSyncIntervalMinutes = 0;
        public boolean enableEmbyLyrics = true;
        public boolean enableAdminActions = false;
        public boolean bidirectionalSync = true;
        public boolean autoPushNewPlaylists = false;
        public long lastSyncEpochMs = 0L;
        public final Map<String, SyncedTrack> tracksBySpwId = new LinkedHashMap<>();
        public final Map<String, SyncedTrack> tracksByEmbyId = new LinkedHashMap<>();
        public final Map<String, SyncedArtist> artistsByName = new LinkedHashMap<>();
        public final Map<String, SyncedArtist> artistsByEmbyId = new LinkedHashMap<>();
        public final Map<String, SyncedPlaylist> playlistsBySpwId = new LinkedHashMap<>();
        public final Map<String, SyncedPlaylist> playlistsByEmbyId = new LinkedHashMap<>();

        public void putTrack(SyncedTrack t) {
            tracksBySpwId.put(t.spwTrackId(), t);
            tracksByEmbyId.put(t.embySongId(), t);
        }

        public void removeTrackBySpwId(String spwId) {
            SyncedTrack old = tracksBySpwId.remove(spwId);
            if (old != null) tracksByEmbyId.remove(old.embySongId());
        }

        public void putArtist(SyncedArtist a) {
            artistsByName.put(a.artistName(), a);
            artistsByEmbyId.put(a.embyArtistId(), a);
        }

        public void putPlaylist(SyncedPlaylist p) {
            playlistsBySpwId.put(p.spwPlaylistId(), p);
            playlistsByEmbyId.put(p.embyPlaylistId(), p);
        }

        public void removePlaylistBySpwId(String spwId) {
            SyncedPlaylist old = playlistsBySpwId.remove(spwId);
            if (old != null) playlistsByEmbyId.remove(old.embyPlaylistId());
        }

        public void clearSyncedData() {
            tracksBySpwId.clear();
            tracksByEmbyId.clear();
            artistsByName.clear();
            artistsByEmbyId.clear();
            playlistsBySpwId.clear();
            playlistsByEmbyId.clear();
            lastSyncEpochMs = 0L;
        }
    }

    private final Path file;
    private final State state = new State();

    public SyncStateStore(Path directory) {
        this.file = directory.toAbsolutePath().normalize().resolve("sync-state.json");
        loadQuietly();
    }

    public synchronized State snapshot() {
        return state;
    }

    public synchronized SyncedTrack findTrackByEmbyId(String embySongId) {
        return state.tracksByEmbyId.get(embySongId);
    }

    public synchronized SyncedTrack findTrackBySpwId(String spwTrackId) {
        return state.tracksBySpwId.get(spwTrackId);
    }

    public synchronized SyncedArtist findArtistByEmbyId(String embyArtistId) {
        return state.artistsByEmbyId.get(embyArtistId);
    }

    public synchronized SyncedArtist findArtistByName(String name) {
        return state.artistsByName.get(name);
    }

    public synchronized void loadQuietly() {
        if (!Files.isRegularFile(file)) return;
        try {
            byte[] bytes = Files.readAllBytes(file);
            if (bytes.length > 32 * 1024 * 1024) return;
            Map<String, Object> root = Json.object(Json.parse(new String(bytes, StandardCharsets.UTF_8)));
            state.serverIdentity = Json.str(root, "serverIdentity");
            state.selectedLibraryIds = new ArrayList<>(Json.strings(root.get("selectedLibraryIds")));
            if (root.containsKey("autoSyncOnStartup"))
                state.autoSyncOnStartup = Json.bool(root, "autoSyncOnStartup");
            if (root.containsKey("syncArtistCovers"))
                state.syncArtistCovers = Json.bool(root, "syncArtistCovers");
            if (root.containsKey("syncFavoritesAsPlaylist"))
                state.syncFavoritesAsPlaylist = Json.bool(root, "syncFavoritesAsPlaylist");
            if (root.containsKey("syncRecentAsPlaylist"))
                state.syncRecentAsPlaylist = Json.bool(root, "syncRecentAsPlaylist");
            if (root.containsKey("autoSyncIntervalMinutes")) {
                int mins = (int) Json.number(root, "autoSyncIntervalMinutes");
                state.autoSyncIntervalMinutes = (mins == 30 || mins == 60) ? mins : 0;
            }
            if (root.containsKey("enableEmbyLyrics"))
                state.enableEmbyLyrics = Json.bool(root, "enableEmbyLyrics");
            if (root.containsKey("enableAdminActions"))
                state.enableAdminActions = Json.bool(root, "enableAdminActions");
            if (root.containsKey("bidirectionalSync"))
                state.bidirectionalSync = Json.bool(root, "bidirectionalSync");
            if (root.containsKey("autoPushNewPlaylists"))
                state.autoPushNewPlaylists = Json.bool(root, "autoPushNewPlaylists");
            state.lastSyncEpochMs = Json.number(root, "lastSyncEpochMs");

            state.tracksBySpwId.clear();
            state.tracksByEmbyId.clear();
            for (var m : Json.objects(root.get("tracks"))) {
                String spwId = Json.str(m, "spwTrackId");
                String embyId = Json.str(m, "embySongId");
                if (spwId.isBlank() || embyId.isBlank()) continue;
                state.putTrack(
                        new SyncedTrack(
                                spwId,
                                embyId,
                                Json.str(m, "mediaSourceId"),
                                Json.str(m, "coverItemId"),
                                Json.str(m, "coverTag"),
                                Json.bool(m, "fav")));
            }
            state.artistsByName.clear();
            state.artistsByEmbyId.clear();
            for (var m : Json.objects(root.get("artists"))) {
                String name = Json.str(m, "name");
                String embyId = Json.str(m, "embyArtistId");
                if (name.isBlank() || embyId.isBlank()) continue;
                state.putArtist(
                        new SyncedArtist(
                                name, embyId, Json.str(m, "coverTag"), Json.bool(m, "fav")));
            }
            state.playlistsBySpwId.clear();
            state.playlistsByEmbyId.clear();
            for (var m : Json.objects(root.get("playlists"))) {
                String spwId = Json.str(m, "spwPlaylistId");
                String embyId = Json.str(m, "embyPlaylistId");
                if (spwId.isBlank() || embyId.isBlank()) continue;
                Map<String, String> entries = new LinkedHashMap<>();
                for (var e : Json.object(m.get("entries")).entrySet()) {
                    if (e.getValue() != null) entries.put(e.getKey(), e.getValue().toString());
                }
                state.putPlaylist(
                        new SyncedPlaylist(
                                spwId,
                                embyId,
                                Json.str(m, "name"),
                                Json.strings(m.get("trackIds")),
                                entries));
            }
        } catch (Exception e) {
            System.err.println("[SPW Emby] Failed to load sync-state.json: " + e.getMessage());
        }
    }

    public synchronized void save() throws IOException {
        StringBuilder sb = new StringBuilder(4096);
        sb.append('{');
        sb.append("\"version\":1");
        sb.append(",\"serverIdentity\":").append(Json.quote(state.serverIdentity));
        sb.append(",\"autoSyncOnStartup\":").append(state.autoSyncOnStartup);
        sb.append(",\"syncArtistCovers\":").append(state.syncArtistCovers);
        sb.append(",\"syncFavoritesAsPlaylist\":").append(state.syncFavoritesAsPlaylist);
        sb.append(",\"syncRecentAsPlaylist\":").append(state.syncRecentAsPlaylist);
        sb.append(",\"autoSyncIntervalMinutes\":").append(state.autoSyncIntervalMinutes);
        sb.append(",\"enableEmbyLyrics\":").append(state.enableEmbyLyrics);
        sb.append(",\"enableAdminActions\":").append(state.enableAdminActions);
        sb.append(",\"bidirectionalSync\":").append(state.bidirectionalSync);
        sb.append(",\"autoPushNewPlaylists\":").append(state.autoPushNewPlaylists);
        sb.append(",\"lastSyncEpochMs\":").append(state.lastSyncEpochMs);
        sb.append(",\"selectedLibraryIds\":");
        appendStringArray(sb, state.selectedLibraryIds);

        sb.append(",\"tracks\":[");
        boolean first = true;
        for (SyncedTrack t : state.tracksBySpwId.values()) {
            if (!first) sb.append(',');
            first = false;
            sb.append("{\"spwTrackId\":").append(Json.quote(t.spwTrackId()));
            sb.append(",\"embySongId\":").append(Json.quote(t.embySongId()));
            sb.append(",\"mediaSourceId\":").append(Json.quote(t.mediaSourceId()));
            sb.append(",\"coverItemId\":").append(Json.quote(t.coverItemId()));
            sb.append(",\"coverTag\":").append(Json.quote(t.coverTag()));
            sb.append(",\"fav\":").append(t.lastSyncedFavorite()).append('}');
        }
        sb.append(']');

        sb.append(",\"artists\":[");
        first = true;
        for (SyncedArtist a : state.artistsByName.values()) {
            if (!first) sb.append(',');
            first = false;
            sb.append("{\"name\":").append(Json.quote(a.artistName()));
            sb.append(",\"embyArtistId\":").append(Json.quote(a.embyArtistId()));
            sb.append(",\"coverTag\":").append(Json.quote(a.coverTag()));
            sb.append(",\"fav\":").append(a.lastSyncedFavorite()).append('}');
        }
        sb.append(']');

        sb.append(",\"playlists\":[");
        first = true;
        for (SyncedPlaylist p : state.playlistsBySpwId.values()) {
            if (!first) sb.append(',');
            first = false;
            sb.append("{\"spwPlaylistId\":").append(Json.quote(p.spwPlaylistId()));
            sb.append(",\"embyPlaylistId\":").append(Json.quote(p.embyPlaylistId()));
            sb.append(",\"name\":").append(Json.quote(p.name()));
            sb.append(",\"trackIds\":");
            appendStringArray(sb, p.trackIds());
            sb.append(",\"entries\":{");
            boolean ef = true;
            for (var e : p.entryIdsBySongId().entrySet()) {
                if (!ef) sb.append(',');
                ef = false;
                sb.append(Json.quote(e.getKey())).append(':').append(Json.quote(e.getValue()));
            }
            sb.append("}}");
        }
        sb.append("]}");

        Files.createDirectories(file.getParent());
        Path tmp = Files.createTempFile(file.getParent(), "sync-state-", ".tmp");
        try {
            Files.writeString(tmp, sb.toString(), StandardCharsets.UTF_8);
            Files.move(
                    tmp,
                    file,
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    private static void appendStringArray(StringBuilder sb, List<String> items) {
        sb.append('[');
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(Json.quote(items.get(i)));
        }
        sb.append(']');
    }
}
