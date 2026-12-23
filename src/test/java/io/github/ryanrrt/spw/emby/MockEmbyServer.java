package io.github.ryanrrt.spw.emby;

import com.sun.net.httpserver.*;
import io.github.ryanrrt.spw.emby.net.Json;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.*;

/** 仅用于测试的 Emby 4.10 模拟服务端，覆盖认证、多音乐库、流播、封面、歌词、Sessions 上报与 v0.2 曲库/双向同步 API。 */
public final class MockEmbyServer implements AutoCloseable {
    public record SessionReport(String endpoint, String body) {}

    public record FavoriteCall(String itemId, boolean favorite) {}

    public static final class MockSong {
        public final String id;
        public String title;
        public String artist;
        public String album;
        public boolean favorite;
        public String coverTag;
        public String dateCreated;

        public MockSong(String id, String title, String artist, String album, boolean favorite) {
            this(id, title, artist, album, favorite, "2026-01-01T00:00:00Z");
        }

        public MockSong(
                String id,
                String title,
                String artist,
                String album,
                boolean favorite,
                String dateCreated) {
            this.id = id;
            this.title = title;
            this.artist = artist;
            this.album = album;
            this.favorite = favorite;
            this.coverTag = "t-alb1";
            this.dateCreated = dateCreated;
        }
    }

    public static final class MockArtist {
        public final String id;
        public final String name;
        public String coverTag;
        public boolean favorite;
        public String overview;

        public MockArtist(String id, String name, String coverTag, boolean favorite, String overview) {
            this.id = id;
            this.name = name;
            this.coverTag = coverTag;
            this.favorite = favorite;
            this.overview = overview;
        }
    }

    public static final class MockPlaylistEntry {
        public final String songId;
        public final String entryId;

        public MockPlaylistEntry(String songId, String entryId) {
            this.songId = songId;
            this.entryId = entryId;
        }
    }

    public static final class MockPlaylist {
        public final String id;
        public String name;
        public String overview;
        public final List<MockPlaylistEntry> entries = new CopyOnWriteArrayList<>();

        public MockPlaylist(String id, String name, String overview) {
            this.id = id;
            this.name = name;
            this.overview = overview;
        }
    }

    private static final String VALID_USER = "ryan";
    private static final String VALID_PASS = "secret123";
    private static final String VALID_USER_ID = "user-001";
    private static final String VALID_TOKEN = "emby-token-abc123";

    private final HttpServer server;
    private final ExecutorService executor;
    private final String prefix;
    private final AtomicInteger entrySeq = new AtomicInteger(100);
    private final AtomicInteger playlistSeq = new AtomicInteger(10);

    public final List<SessionReport> reports = new CopyOnWriteArrayList<>();
    public final List<FavoriteCall> favoriteCalls = new CopyOnWriteArrayList<>();
    public final AtomicInteger libraryRefreshCalls = new AtomicInteger();
    public final Map<String, MockSong> songs = new ConcurrentHashMap<>();
    public final List<String> songOrder = new CopyOnWriteArrayList<>();
    public final Map<String, MockArtist> artists =
            Collections.synchronizedMap(new LinkedHashMap<>());
    public final Map<String, MockPlaylist> playlists =
            Collections.synchronizedMap(new LinkedHashMap<>());
    public final byte[] audioBytes;
    public final byte[] coverBytes;
    public volatile boolean failAudioWithJson;

    public MockEmbyServer() throws IOException {
        this("");
    }

    public MockEmbyServer(String prefix) throws IOException {
        this.prefix = prefix == null ? "" : prefix;
        seedDefaultData();
        audioBytes = new byte[4096];
        for (int i = 0; i < audioBytes.length; i++) audioBytes[i] = (byte) ((i * 31 + 7) & 0xff);
        // 最小合法 PNG 头，避免被判定为文本/JSON。
        coverBytes =
                new byte[] {
                    (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 1
                };
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 16);
        server.createContext("/", this::handle);
        executor =
                Executors.newCachedThreadPool(
                        r -> {
                            Thread t = new Thread(r, "mock-emby-http");
                            t.setDaemon(true);
                            return t;
                        });
        server.setExecutor(executor);
        server.start();
    }

    private void seedDefaultData() {
        addSong(new MockSong("s1", "First Love", "Hikaru Utada", "First Love", true, "2026-01-01T00:00:00Z"));
        addSong(new MockSong("s2", "Automatic", "Hikaru Utada", "First Love", false, "2026-01-02T00:00:00Z"));
        addSong(new MockSong("s3", "Distance", "Hikaru Utada", "First Love", false, "2026-01-03T00:00:00Z"));
        addSong(new MockSong("s4", "Instrumental", "Keiichi Okabe", "NieR OST", false, "2026-01-04T00:00:00Z"));

        artists.put(
                "art-1",
                new MockArtist(
                        "art-1", "Hikaru Utada", "atag-1", true, "Japanese-American singer-songwriter"));
        artists.put(
                "art-2",
                new MockArtist("art-2", "Keiichi Okabe", "atag-2", false, "Game music composer"));

        MockPlaylist pl1 = new MockPlaylist("pl-1", "深夜循环", "Late night rotation");
        pl1.entries.add(new MockPlaylistEntry("s1", "ent-1"));
        pl1.entries.add(new MockPlaylistEntry("s2", "ent-2"));
        playlists.put(pl1.id, pl1);
    }

    public void addSong(MockSong song) {
        songs.put(song.id, song);
        if (!songOrder.contains(song.id)) songOrder.add(song.id);
    }

    public void removeSong(String songId) {
        songs.remove(songId);
        songOrder.remove(songId);
    }

    public String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + prefix;
    }

    public String validToken() {
        return VALID_TOKEN;
    }

    public String validUserId() {
        return VALID_USER_ID;
    }

    private void handle(HttpExchange ex) throws IOException {
        try {
            String rawPath = ex.getRequestURI().getPath();
            if (!prefix.isEmpty()) {
                if (!rawPath.startsWith(prefix)) {
                    send(ex, 404, "text/plain", "Not Found");
                    return;
                }
                rawPath = rawPath.substring(prefix.length());
            }
            if (rawPath.isEmpty()) rawPath = "/";
            Map<String, String> query = parseQuery(ex.getRequestURI().getRawQuery());
            String method = ex.getRequestMethod();

            if (rawPath.equals("/System/Info/Public")) {
                sendJson(
                        ex,
                        200,
                        "{\"ServerName\":\"Ryan NAS\",\"Version\":\"4.10.0.40\",\"Id\":\"srv-01\"}");
                return;
            }
            if (rawPath.equals("/Users/AuthenticateByName") && method.equals("POST")) {
                String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                Map<String, Object> req = Json.object(Json.parse(body));
                if (VALID_USER.equals(Json.str(req, "Username"))
                        && VALID_PASS.equals(Json.str(req, "Pw"))) {
                    sendJson(
                            ex,
                            200,
                            "{\"AccessToken\":\""
                                    + VALID_TOKEN
                                    + "\",\"ServerId\":\"srv-01\",\"User\":{\"Id\":\""
                                    + VALID_USER_ID
                                    + "\",\"Name\":\""
                                    + VALID_USER
                                    + "\",\"Policy\":{\"IsAdministrator\":true}}}");
                } else {
                    send(ex, 401, "text/plain", "Unauthorized");
                }
                return;
            }

            String token = ex.getRequestHeaders().getFirst("X-Emby-Token");
            if (!VALID_TOKEN.equals(token)) {
                send(ex, 401, "text/plain", "Missing or invalid token");
                return;
            }

            if (rawPath.equals("/Users/" + VALID_USER_ID)) {
                sendJson(
                        ex,
                        200,
                        "{\"Id\":\""
                                + VALID_USER_ID
                                + "\",\"Name\":\""
                                + VALID_USER
                                + "\",\"Policy\":{\"IsAdministrator\":true}}");
                return;
            }
            if (rawPath.equals("/Library/Refresh") && "POST".equalsIgnoreCase(method)) {
                libraryRefreshCalls.incrementAndGet();
                ex.sendResponseHeaders(204, -1);
                ex.close();
                return;
            }
            if (rawPath.equals("/Users/" + VALID_USER_ID + "/Views")) {
                sendJson(
                        ex,
                        200,
                        "{\"Items\":["
                                + "{\"Id\":\"lib-lossless\",\"Name\":\"无损音乐\",\"CollectionType\":\"music\"},"
                                + "{\"Id\":\"lib-ost\",\"Name\":\"游戏原声\",\"CollectionType\":\"music\"},"
                                + "{\"Id\":\"lib-movies\",\"Name\":\"电影\",\"CollectionType\":\"movies\"}"
                                + "]}");
                return;
            }
            if (rawPath.equals("/Users/" + VALID_USER_ID + "/Items")) {
                handleItems(ex, query);
                return;
            }
            if (rawPath.startsWith("/Users/" + VALID_USER_ID + "/FavoriteItems/")) {
                String itemId =
                        rawPath.substring(("/Users/" + VALID_USER_ID + "/FavoriteItems/").length());
                boolean fav = "POST".equalsIgnoreCase(method);
                favoriteCalls.add(new FavoriteCall(itemId, fav));
                if (songs.containsKey(itemId)) songs.get(itemId).favorite = fav;
                if (artists.containsKey(itemId)) artists.get(itemId).favorite = fav;
                sendJson(ex, 200, "{\"IsFavorite\":" + fav + "}");
                return;
            }
            if (rawPath.equals("/Artists") || rawPath.equals("/Artists/AlbumArtists")) {
                StringBuilder sb = new StringBuilder("{\"Items\":[");
                boolean first = true;
                for (MockArtist a : artists.values()) {
                    if (!first) sb.append(',');
                    first = false;
                    sb.append("{\"Id\":")
                            .append(Json.quote(a.id))
                            .append(",\"Name\":")
                            .append(Json.quote(a.name))
                            .append(",\"AlbumCount\":2,\"SongCount\":12,\"Overview\":")
                            .append(Json.quote(a.overview))
                            .append(",\"ImageTags\":{\"Primary\":")
                            .append(Json.quote(a.coverTag))
                            .append("},\"UserData\":{\"IsFavorite\":")
                            .append(a.favorite)
                            .append("}}");
                }
                sb.append("]}");
                sendJson(ex, 200, sb.toString());
                return;
            }
            if (rawPath.equals("/Playlists") && "POST".equalsIgnoreCase(method)) {
                ex.getRequestBody().readAllBytes();
                String name = query.getOrDefault("Name", "New Playlist");
                String id = "pl-created-" + playlistSeq.incrementAndGet();
                MockPlaylist created = new MockPlaylist(id, name, "");
                String ids = query.getOrDefault("Ids", "");
                if (!ids.isBlank()) {
                    for (String sid : ids.split(",")) {
                        if (!sid.isBlank()) {
                            created.entries.add(
                                    new MockPlaylistEntry(sid.trim(), "ent-" + entrySeq.incrementAndGet()));
                        }
                    }
                }
                playlists.put(id, created);
                sendJson(ex, 200, "{\"Id\":" + Json.quote(id) + "}");
                return;
            }
            if (rawPath.startsWith("/Playlists/") && rawPath.endsWith("/Items")) {
                String plId =
                        rawPath.substring("/Playlists/".length(), rawPath.length() - "/Items".length());
                MockPlaylist pl = playlists.get(plId);
                if (pl == null) {
                    send(ex, 404, "text/plain", "Playlist not found");
                    return;
                }
                if ("GET".equalsIgnoreCase(method)) {
                    StringBuilder sb = new StringBuilder("{\"Items\":[");
                    boolean first = true;
                    for (MockPlaylistEntry entry : pl.entries) {
                        MockSong s = songs.get(entry.songId);
                        if (s == null) continue;
                        if (!first) sb.append(',');
                        first = false;
                        sb.append(songJson(s, entry.entryId));
                    }
                    sb.append("]}");
                    sendJson(ex, 200, sb.toString());
                    return;
                }
                if ("POST".equalsIgnoreCase(method)) {
                    ex.getRequestBody().readAllBytes();
                    String ids = query.getOrDefault("Ids", "");
                    for (String sid : ids.split(",")) {
                        if (!sid.isBlank()) {
                            pl.entries.add(
                                    new MockPlaylistEntry(sid.trim(), "ent-" + entrySeq.incrementAndGet()));
                        }
                    }
                    ex.sendResponseHeaders(204, -1);
                    ex.close();
                    return;
                }
                if ("DELETE".equalsIgnoreCase(method)) {
                    String entryIds = query.getOrDefault("EntryIds", "");
                    Set<String> remove = new HashSet<>(Arrays.asList(entryIds.split(",")));
                    pl.entries.removeIf(e -> remove.contains(e.entryId));
                    ex.sendResponseHeaders(204, -1);
                    ex.close();
                    return;
                }
            }
            if (rawPath.equals("/Users/" + VALID_USER_ID + "/Items/s1")) {
                sendJson(
                        ex,
                        200,
                        "{\"Id\":\"s1\",\"Name\":\"First Love\",\"MediaSources\":[{\"Id\":\"ms-1\",\"MediaStreams\":["
                                + "{\"Type\":\"Audio\",\"Index\":0,\"Codec\":\"flac\"},"
                                + "{\"Type\":\"Subtitle\",\"Index\":1,\"Codec\":\"lrc\",\"IsExternal\":true,\"IsTextSubtitleStream\":true}"
                                + "]}]}");
                return;
            }
            if (rawPath.equals("/Users/" + VALID_USER_ID + "/Items/s2")) {
                sendJson(
                        ex,
                        200,
                        "{\"Id\":\"s2\",\"Name\":\"Automatic\",\"MediaSources\":[{\"Id\":\"ms-2\",\"MediaStreams\":["
                                + "{\"Type\":\"Subtitle\",\"Index\":2,\"Codec\":\"txt\",\"IsExternal\":false,\"IsTextSubtitleStream\":true,\"DeliveryUrl\":\"/Videos/s2/ms-2/Subtitles/2/Stream.js\"}"
                                + "]}]}");
                return;
            }
            if (rawPath.equals("/Users/" + VALID_USER_ID + "/Items/s3")) {
                sendJson(ex, 200, "{\"Id\":\"s3\",\"Name\":\"Distance\",\"MediaSources\":[]}");
                return;
            }
            if (rawPath.equals("/Users/" + VALID_USER_ID + "/Items/s4")) {
                sendJson(ex, 200, "{\"Id\":\"s4\",\"Name\":\"Instrumental\",\"MediaSources\":[]}");
                return;
            }
            if (rawPath.equals("/Videos/s1/ms-1/Subtitles/1/Stream.lrc")) {
                send(ex, 200, "text/plain; charset=utf-8", "[00:01.20]Saigo no kiss wa\n[00:05.00]Tabako no flavor\n");
                return;
            }
            if (rawPath.equals("/Videos/s2/ms-2/Subtitles/2/Stream.js")) {
                sendJson(
                        ex,
                        200,
                        "{\"TrackEvents\":[{\"StartPositionTicks\":15000000,\"Text\":\"It's automatic\"},{\"StartPositionTicks\":42500000,\"Text\":\"Second line\"}]}");
                return;
            }
            if (rawPath.equals("/Audio/s3/Lyrics")) {
                sendJson(
                        ex,
                        200,
                        "{\"Lyrics\":[{\"Start\":20000000,\"Text\":\"Distance line 1\"}]}");
                return;
            }
            if (rawPath.equals("/Audio/s4/Lyrics")) {
                send(ex, 404, "text/plain", "No lyrics");
                return;
            }
            if (rawPath.startsWith("/Audio/") && rawPath.endsWith("/stream")) {
                handleAudioStream(ex);
                return;
            }
            if (rawPath.startsWith("/Items/") && rawPath.endsWith("/Images/Primary")) {
                ex.getResponseHeaders().set("Content-Type", "image/png");
                ex.sendResponseHeaders(200, coverBytes.length);
                try (OutputStream out = ex.getResponseBody()) {
                    out.write(coverBytes);
                }
                return;
            }
            if (rawPath.startsWith("/Sessions/Playing") && method.equals("POST")) {
                String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                reports.add(new SessionReport(rawPath, body));
                ex.sendResponseHeaders(204, -1);
                ex.close();
                return;
            }
            send(ex, 404, "text/plain", "Unhandled: " + rawPath);
        } catch (Exception e) {
            send(ex, 500, "text/plain", e.getMessage());
        }
    }

    private void handleItems(HttpExchange ex, Map<String, String> query) throws IOException {
        String types = query.getOrDefault("IncludeItemTypes", "");
        String filters = query.getOrDefault("Filters", "");
        String search = query.getOrDefault("SearchTerm", "");
        String parentId = query.getOrDefault("ParentId", "");
        if ("MusicAlbum".equals(types)) {
            if ("lib-ost".equals(parentId)) {
                sendJson(
                        ex,
                        200,
                        "{\"Items\":[{\"Id\":\"alb-ost\",\"Name\":\"NieR OST\",\"AlbumArtist\":\"Keiichi Okabe\",\"ProductionYear\":2017,\"ChildCount\":15,\"ImageTags\":{\"Primary\":\"t-ost\"}}]}");
            } else {
                sendJson(
                        ex,
                        200,
                        "{\"Items\":[{\"Id\":\"alb-1\",\"Name\":\"First Love\",\"AlbumArtist\":\"Hikaru Utada\",\"ProductionYear\":1999,\"ChildCount\":12,\"ImageTags\":{\"Primary\":\"t-alb1\"}}]}");
            }
            return;
        }
        if ("Playlist".equals(types)) {
            StringBuilder sb = new StringBuilder("{\"Items\":[");
            boolean first = true;
            for (MockPlaylist pl : playlists.values()) {
                if (!first) sb.append(',');
                first = false;
                sb.append("{\"Id\":")
                        .append(Json.quote(pl.id))
                        .append(",\"Name\":")
                        .append(Json.quote(pl.name))
                        .append(",\"Overview\":")
                        .append(Json.quote(pl.overview))
                        .append(",\"MediaType\":\"Audio\",\"ChildCount\":")
                        .append(pl.entries.size())
                        .append('}');
            }
            if (!first) sb.append(',');
            sb.append("{\"Id\":\"pl-vid\",\"Name\":\"电影清单\",\"MediaType\":\"Video\",\"ChildCount\":5}]}");
            sendJson(ex, 200, sb.toString());
            return;
        }
        if ("IsFavorite".equals(filters)) {
            List<MockSong> favs =
                    songOrder.stream()
                            .map(songs::get)
                            .filter(s -> s != null && s.favorite)
                            .toList();
            sendJson(ex, 200, songsArrayJson(favs));
            return;
        }
        if (!search.isBlank()) {
            String lower = search.toLowerCase(Locale.ROOT);
            List<MockSong> matched =
                    songOrder.stream()
                            .map(songs::get)
                            .filter(s -> s != null && s.title.toLowerCase(Locale.ROOT).contains(lower))
                            .toList();
            sendJson(ex, 200, songsArrayJson(matched));
            return;
        }
        List<MockSong> all = new ArrayList<>(songOrder.stream().map(songs::get).filter(Objects::nonNull).toList());
        String sortBy = query.getOrDefault("SortBy", "");
        String sortOrder = query.getOrDefault("SortOrder", "");
        if ("DateCreated".equalsIgnoreCase(sortBy) && "Descending".equalsIgnoreCase(sortOrder)) {
            all.sort(Comparator.comparing((MockSong ms) -> ms.dateCreated).reversed());
        }
        int limit = Integer.parseInt(query.getOrDefault("Limit", "500"));
        if (all.size() > limit) all = all.subList(0, limit);
        sendJson(ex, 200, songsArrayJson(all));
    }

    private static String songsArrayJson(List<MockSong> list) {
        StringBuilder sb = new StringBuilder("{\"Items\":[");
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(songJson(list.get(i), ""));
        }
        sb.append("]}");
        return sb.toString();
    }

    private static String songJson(MockSong s, String playlistItemId) {
        String numPart = s.id.replaceAll("\\D+", "");
        if (numPart.isEmpty()) numPart = "1";
        StringBuilder sb = new StringBuilder();
        sb.append("{\"Id\":")
                .append(Json.quote(s.id))
                .append(",\"Type\":\"Audio\",\"Name\":")
                .append(Json.quote(s.title))
                .append(",\"Artists\":[")
                .append(Json.quote(s.artist))
                .append("],\"AlbumArtist\":")
                .append(Json.quote(s.artist))
                .append(",\"Album\":")
                .append(Json.quote(s.album))
                .append(",\"AlbumId\":\"alb-1\",\"AlbumPrimaryImageTag\":")
                .append(Json.quote(s.coverTag))
                .append(",\"Genres\":[\"J-Pop\"],\"ProductionYear\":1999,\"DateCreated\":")
                .append(Json.quote(s.dateCreated))
                .append(",\"ParentIndexNumber\":1,\"IndexNumber\":")
                .append(numPart)
                .append(",\"RunTimeTicks\":2580000000,\"MediaSources\":[{\"Id\":\"ms-")
                .append(numPart)
                .append("\",\"Size\":28000000,\"Bitrate\":920000,\"MediaStreams\":[{\"Type\":\"Audio\",\"BitDepth\":16,\"SampleRate\":44100,\"BitRate\":920000}]}]")
                .append(",\"UserData\":{\"IsFavorite\":")
                .append(s.favorite)
                .append(",\"PlayCount\":3}");
        if (playlistItemId != null && !playlistItemId.isBlank()) {
            sb.append(",\"PlaylistItemId\":").append(Json.quote(playlistItemId));
        }
        sb.append('}');
        return sb.toString();
    }

    private void handleAudioStream(HttpExchange ex) throws IOException {
        if (failAudioWithJson) {
            sendJson(ex, 200, "{\"error\":\"broken\"}");
            return;
        }
        String range = ex.getRequestHeaders().getFirst("Range");
        ex.getResponseHeaders().set("Accept-Ranges", "bytes");
        ex.getResponseHeaders().set("Content-Type", "audio/flac");
        if (range == null) {
            ex.sendResponseHeaders(200, audioBytes.length);
            try (OutputStream out = ex.getResponseBody()) {
                out.write(audioBytes);
            }
            return;
        }
        Matcher m = Pattern.compile("bytes=(\\d+)-(\\d*)").matcher(range);
        if (!m.matches()) {
            ex.getResponseHeaders().set("Content-Range", "bytes */" + audioBytes.length);
            ex.sendResponseHeaders(416, -1);
            ex.close();
            return;
        }
        int start = Integer.parseInt(m.group(1));
        int end = m.group(2).isEmpty() ? audioBytes.length - 1 : Integer.parseInt(m.group(2));
        if (start >= audioBytes.length || end < start) {
            ex.getResponseHeaders().set("Content-Range", "bytes */" + audioBytes.length);
            ex.sendResponseHeaders(416, -1);
            ex.close();
            return;
        }
        end = Math.min(end, audioBytes.length - 1);
        int len = end - start + 1;
        ex.getResponseHeaders()
                .set("Content-Range", "bytes " + start + "-" + end + "/" + audioBytes.length);
        ex.sendResponseHeaders(206, len);
        try (OutputStream out = ex.getResponseBody()) {
            out.write(audioBytes, start, len);
        }
    }

    private static Map<String, String> parseQuery(String q) {
        Map<String, String> map = new HashMap<>();
        if (q == null || q.isEmpty()) return map;
        for (String pair : q.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0) {
                map.put(
                        URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8),
                        URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8));
            }
        }
        return map;
    }

    private static void sendJson(HttpExchange ex, int status, String json) throws IOException {
        send(ex, status, "application/json; charset=utf-8", json);
    }

    private static void send(HttpExchange ex, int status, String type, String body)
            throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", type);
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = ex.getResponseBody()) {
            out.write(bytes);
        }
    }

    @Override
    public void close() {
        server.stop(0);
        executor.shutdownNow();
    }
}
