package io.github.ryanrrt.spw.emby.model;

import io.github.ryanrrt.spw.emby.i18n.I18n;
import io.github.ryanrrt.spw.emby.net.Json;
import java.time.Instant;
import java.util.*;

/** Emby 音乐库领域模型（支持完整曲库同步、艺术家头图/红心与歌单写回）。 */
public final class EmbyModels {
    private EmbyModels() {}

    public enum AlbumSort {
        NAME("名称", "SortName", "Ascending"),
        DATE_ADDED("最近添加", "DateCreated", "Descending"),
        YEAR("发行年份", "ProductionYear,SortName", "Descending"),
        RANDOM("随机发现", "Random", "Ascending");

        public final String label;
        public final String sortBy;
        public final String sortOrder;

        AlbumSort(String label, String sortBy, String sortOrder) {
            this.label = label;
            this.sortBy = sortBy;
            this.sortOrder = sortOrder;
        }
    }

    public record Library(String id, String name, String collectionType) {
        public static final Library ALL = new Library("", "全部音乐库", "music");

        public static Library from(Map<String, Object> m) {
            String id = Json.str(m, "Id");
            String name = Json.str(m, "Name");
            String type = Json.str(m, "CollectionType");
            return new Library(id, name.isBlank() ? I18n.current().unnamedLibrary : name, type);
        }
    }

    public record Song(
            String id,
            String title,
            String artist,
            String album,
            String albumArtist,
            String albumId,
            long durationMs,
            String coverItemId,
            String coverTag,
            String mediaSourceId,
            boolean favorite,
            String genre,
            int year,
            int discNumber,
            int trackNumber,
            int playCount,
            long addedTimeMs,
            long sizeBytes,
            int bitsPerSample,
            int sampleRate,
            float bitrateKbps,
            String playlistItemId) {

        /** 兼容 v0.1 构造器。 */
        public Song(
                String id,
                String title,
                String artist,
                String album,
                String albumArtist,
                String albumId,
                long durationMs,
                String coverItemId,
                String coverTag,
                String mediaSourceId,
                boolean favorite) {
            this(
                    id,
                    title,
                    artist,
                    album,
                    albumArtist,
                    albumId,
                    durationMs,
                    coverItemId,
                    coverTag,
                    mediaSourceId,
                    favorite,
                    "",
                    0,
                    0,
                    0,
                    0,
                    0L,
                    0L,
                    0,
                    0,
                    0f,
                    "");
        }

        public boolean hasCover() {
            return !coverItemId.isBlank();
        }

        /** SPW Track.number 约定：光盘号 * 1000 + 曲目号。 */
        public int spwTrackNumber() {
            int d = Math.max(0, discNumber);
            int t = Math.max(0, trackNumber);
            return d > 0 ? d * 1000 + t : t;
        }

        public static Song from(Map<String, Object> m) {
            String id = Json.str(m, "Id");
            if (id.isBlank()) throw new IllegalArgumentException("Missing Emby item ID");
            String title = Json.str(m, "Name");
            List<String> artists = new ArrayList<>(Json.strings(m.get("Artists")));
            if (artists.isEmpty()) {
                for (var item : Json.objects(m.get("ArtistItems"))) {
                    String n = Json.str(item, "Name");
                    if (!n.isBlank()) artists.add(n);
                }
            }
            String albumArtist = Json.str(m, "AlbumArtist");
            if (albumArtist.isBlank()) {
                List<String> albumArtists = new ArrayList<>();
                for (var item : Json.objects(m.get("AlbumArtists"))) {
                    String n = Json.str(item, "Name");
                    if (!n.isBlank()) albumArtists.add(n);
                }
                albumArtist = String.join(" / ", albumArtists);
            }
            String artist = artists.isEmpty() ? albumArtist : String.join(" / ", artists);
            if (albumArtist.isBlank()) albumArtist = artist;
            String album = Json.str(m, "Album");
            String albumId = Json.str(m, "AlbumId");
            long ticks = Math.max(0L, Json.number(m, "RunTimeTicks"));
            long durationMs = ticks / 10_000L;

            Map<String, Object> imageTags = Json.object(m.get("ImageTags"));
            String primaryTag = Json.str(imageTags, "Primary");
            String albumTag = Json.str(m, "AlbumPrimaryImageTag");
            String coverItemId = "";
            String coverTag = "";
            if (!primaryTag.isBlank()) {
                coverItemId = id;
                coverTag = primaryTag;
            } else if (!albumId.isBlank() && !albumTag.isBlank()) {
                coverItemId = albumId;
                coverTag = albumTag;
            } else if (!albumId.isBlank()) {
                coverItemId = albumId;
            }

            String mediaSourceId = id;
            long sizeBytes = Math.max(0L, Json.number(m, "Size"));
            int bitsPerSample = 0;
            int sampleRate = 0;
            float bitrateKbps = Math.max(0L, Json.number(m, "Bitrate")) / 1000f;
            List<Map<String, Object>> sources = Json.objects(m.get("MediaSources"));
            if (!sources.isEmpty()) {
                Map<String, Object> src = sources.getFirst();
                String sourceId = Json.str(src, "Id");
                if (!sourceId.isBlank()) mediaSourceId = sourceId;
                long srcSize = Json.number(src, "Size");
                if (srcSize > 0) sizeBytes = srcSize;
                long srcBitrate = Json.number(src, "Bitrate");
                if (srcBitrate > 0) bitrateKbps = srcBitrate / 1000f;
                for (Map<String, Object> stream : Json.objects(src.get("MediaStreams"))) {
                    if (!"Audio".equalsIgnoreCase(Json.str(stream, "Type"))) continue;
                    int sr = (int) Json.number(stream, "SampleRate");
                    int bd = (int) Json.number(stream, "BitDepth");
                    long br = Json.number(stream, "BitRate");
                    if (sr > 0) sampleRate = sr;
                    if (bd > 0) bitsPerSample = bd;
                    if (br > 0 && bitrateKbps <= 0f) bitrateKbps = br / 1000f;
                    break;
                }
            }

            Map<String, Object> userData = Json.object(m.get("UserData"));
            boolean favorite = Json.bool(userData, "IsFavorite");
            int playCount = (int) Math.max(0L, Json.number(userData, "PlayCount"));

            String genre = String.join(" / ", Json.strings(m.get("Genres")));
            int year = (int) Math.max(0L, Json.number(m, "ProductionYear"));
            int discNumber = (int) Math.max(0L, Json.number(m, "ParentIndexNumber"));
            int trackNumber = (int) Math.max(0L, Json.number(m, "IndexNumber"));
            long addedTimeMs = parseIsoTime(Json.str(m, "DateCreated"));
            String playlistItemId = Json.str(m, "PlaylistItemId");

            return new Song(
                    id,
                    title,
                    artist,
                    album,
                    albumArtist,
                    albumId,
                    durationMs,
                    coverItemId,
                    coverTag,
                    mediaSourceId,
                    favorite,
                    genre,
                    year,
                    discNumber,
                    trackNumber,
                    playCount,
                    addedTimeMs,
                    sizeBytes,
                    bitsPerSample,
                    sampleRate,
                    bitrateKbps,
                    playlistItemId);
        }

        private static long parseIsoTime(String iso) {
            if (iso == null || iso.isBlank()) return 0L;
            try {
                return Instant.parse(iso).toEpochMilli();
            } catch (Exception e) {
                return 0L;
            }
        }
    }

    public record ArtistInfo(
            String id,
            String name,
            boolean favorite,
            String coverTag,
            String overview,
            long albumCount,
            long songCount) {

        public boolean hasCover() {
            return !id.isBlank() && !coverTag.isBlank();
        }

        public static ArtistInfo from(Map<String, Object> m) {
            String id = Json.str(m, "Id");
            String name = Json.str(m, "Name");
            boolean fav = Json.bool(Json.object(m.get("UserData")), "IsFavorite");
            String tag = Json.str(Json.object(m.get("ImageTags")), "Primary");
            String overview = Json.str(m, "Overview");
            long albums = Math.max(0L, Json.number(m, "AlbumCount"));
            long songs = Math.max(0L, Json.number(m, "SongCount"));
            return new ArtistInfo(id, name, fav, tag, overview, albums, songs);
        }
    }

    public record PlaylistInfo(
            String id, String name, String overview, long count, String coverTag) {

        public static PlaylistInfo from(Map<String, Object> m) {
            String id = Json.str(m, "Id");
            String name = Json.str(m, "Name");
            String overview = Json.str(m, "Overview");
            long count = Json.number(m, "ChildCount");
            if (count <= 0) count = Json.number(m, "RecursiveItemCount");
            String tag = Json.str(Json.object(m.get("ImageTags")), "Primary");
            return new PlaylistInfo(id, name, overview, Math.max(0L, count), tag);
        }
    }

    public record Collection(
            String id,
            String name,
            String subtitle,
            long count,
            String coverItemId,
            String coverTag,
            String kind) {

        public static Collection fromAlbum(Map<String, Object> m) {
            String id = Json.str(m, "Id");
            String name = Json.str(m, "Name");
            String artist = Json.str(m, "AlbumArtist");
            if (artist.isBlank()) {
                List<String> artists = Json.strings(m.get("Artists"));
                artist = String.join(" / ", artists);
            }
            long year = Json.number(m, "ProductionYear");
            String subtitle = artist;
            if (year > 0)
                subtitle = subtitle.isBlank() ? Long.toString(year) : subtitle + " · " + year;
            long count = Json.number(m, "ChildCount");
            if (count <= 0) count = Json.number(m, "SongCount");
            String tag = Json.str(Json.object(m.get("ImageTags")), "Primary");
            return new Collection(
                    id, name, subtitle, Math.max(0, count), tag.isBlank() ? "" : id, tag, "album");
        }

        public static Collection fromPlaylist(Map<String, Object> m) {
            String id = Json.str(m, "Id");
            String name = Json.str(m, "Name");
            long count = Json.number(m, "ChildCount");
            if (count <= 0) count = Json.number(m, "RecursiveItemCount");
            String tag = Json.str(Json.object(m.get("ImageTags")), "Primary");
            return new Collection(
                    id,
                    name,
                    I18n.current().embyPlaylistLabel,
                    Math.max(0, count),
                    tag.isBlank() ? "" : id,
                    tag,
                    "playlist");
        }

        public static Collection fromArtist(Map<String, Object> m) {
            String id = Json.str(m, "Id");
            String name = Json.str(m, "Name");
            long songCount = Json.number(m, "SongCount");
            long albumCount = Json.number(m, "AlbumCount");
            if (songCount <= 0) songCount = Json.number(m, "ChildCount");
            String subtitle =
                    albumCount > 0
                            ? I18n.current().artistAlbumCount(albumCount)
                            : I18n.current().artistLabel;
            String tag = Json.str(Json.object(m.get("ImageTags")), "Primary");
            return new Collection(
                    id,
                    name,
                    subtitle,
                    Math.max(0, songCount),
                    tag.isBlank() ? "" : id,
                    tag,
                    "artist");
        }
    }

    public record LyricsStream(
            int index,
            String mediaSourceId,
            String codec,
            String deliveryUrl,
            boolean external,
            String title,
            String language) {

        public int priority() {
            String c = codec.toLowerCase(Locale.ROOT);
            boolean isLrc = c.equals("lrc") || c.equals("elrc");
            boolean isTimedSub =
                    c.equals("srt") || c.equals("subrip") || c.equals("vtt") || c.equals("webvtt");
            if (external && isLrc) return 0;
            if (isLrc) return 1;
            if (external && isTimedSub) return 2;
            if (isTimedSub) return 3;
            if (external) return 4;
            return 5;
        }
    }

    public record AuthSession(
            String accessToken,
            String userId,
            String username,
            String serverName,
            String serverVersion,
            String serverId,
            boolean administrator) {

        public AuthSession(
                String accessToken,
                String userId,
                String username,
                String serverName,
                String serverVersion,
                String serverId) {
            this(accessToken, userId, username, serverName, serverVersion, serverId, false);
        }

        public String summary() {
            StringBuilder s = new StringBuilder();
            if (!serverName.isBlank()) s.append(serverName);
            else s.append("Emby");
            if (!serverVersion.isBlank()) s.append(" ").append(serverVersion);
            return s.toString();
        }
    }
}
