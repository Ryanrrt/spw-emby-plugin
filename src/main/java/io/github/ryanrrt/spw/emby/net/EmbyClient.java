package io.github.ryanrrt.spw.emby.net;

import io.github.ryanrrt.spw.emby.i18n.I18n;
import io.github.ryanrrt.spw.emby.model.EmbyLyrics;
import io.github.ryanrrt.spw.emby.model.EmbyModels;
import io.github.ryanrrt.spw.emby.model.EmbyModels.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Emby Server REST API 客户端（支持 Emby 4.8 / 4.9 / 4.10+）；仅依赖 JDK 标准库。 */
public final class EmbyClient implements AutoCloseable {
    public static final int PAGE_SIZE = 50;
    public static final int SYNC_PAGE_SIZE = 200;
    public static final String CLIENT_NAME = "SPW Emby";
    public static final String CLIENT_VERSION = "0.4.1";

    private final URI base;
    private final String deviceId;
    private volatile String accessToken;
    private volatile String userId;
    private volatile String username;
    private volatile String serverName = "Emby";
    private volatile String serverVersion = "";
    private volatile String serverId = "";
    private volatile boolean administrator;
    private volatile boolean lyricsApiUnsupported;
    private final Set<HttpURLConnection> connections = ConcurrentHashMap.newKeySet();
    private volatile boolean closed;

    public static final class ApiException extends IOException {
        private final int status;

        public ApiException(String message) {
            this(message, 0);
        }

        public ApiException(String message, int status) {
            super(message);
            this.status = status;
        }

        public int status() {
            return status;
        }
    }

    public EmbyClient(String address, String deviceId, boolean allowHttp) {
        this.base = normalize(address, allowHttp);
        this.deviceId =
                (deviceId == null || deviceId.isBlank())
                        ? UUID.randomUUID().toString()
                        : deviceId.trim();
    }

    public EmbyClient(
            String address,
            String deviceId,
            String userId,
            String username,
            String accessToken,
            boolean allowHttp) {
        this(address, deviceId, allowHttp);
        if (userId == null || userId.isBlank() || accessToken == null || accessToken.isBlank())
            throw new IllegalArgumentException(I18n.current().errCredentialsIncomplete);
        this.userId = userId;
        this.username = username == null ? "" : username;
        this.accessToken = accessToken;
    }

    public static URI normalize(String address, boolean allowHttp) {
        try {
            URI u = URI.create(address.trim());
            if (u.getHost() == null
                    || u.getUserInfo() != null
                    || u.getQuery() != null
                    || u.getFragment() != null
                    || !("https".equalsIgnoreCase(u.getScheme())
                            || (allowHttp && "http".equalsIgnoreCase(u.getScheme()))))
                throw new IllegalArgumentException();
            String path = u.getRawPath();
            if (path == null || path.isEmpty()) path = "/";
            if (!path.endsWith("/")) path += "/";
            int port = u.getPort();
            String host = u.getHost().toLowerCase(Locale.ROOT);
            return URI.create(
                            u.getScheme().toLowerCase(Locale.ROOT)
                                    + "://"
                                    + host
                                    + ((port == -1
                                                    || (port == 443
                                                            && u.getScheme()
                                                                    .equalsIgnoreCase("https"))
                                                    || (port == 80
                                                            && u.getScheme()
                                                                    .equalsIgnoreCase("http")))
                                            ? ""
                                            : ":" + port)
                                    + path)
                    .normalize();
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(I18n.current().errInvalidServerAddress);
        }
    }

    public String identity() {
        return hash(base.toASCIIString() + "\n" + (userId == null ? "" : userId));
    }

    public String deviceId() {
        return deviceId;
    }

    public String userId() {
        return userId == null ? "" : userId;
    }

    public String username() {
        return username == null ? "" : username;
    }

    public String accessToken() {
        return accessToken == null ? "" : accessToken;
    }

    public String serverName() {
        return serverName;
    }

    public String serverVersion() {
        return serverVersion;
    }

    public boolean isAdministrator() {
        return administrator;
    }

    public static String hash(String text) {
        try {
            return HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private String authHeader() {
        StringBuilder h =
                new StringBuilder("MediaBrowser Client=\"")
                        .append(CLIENT_NAME)
                        .append("\", Device=\"Windows\", DeviceId=\"")
                        .append(sanitizeHeader(deviceId))
                        .append("\", Version=\"")
                        .append(CLIENT_VERSION)
                        .append("\"");
        String token = accessToken;
        if (token != null && !token.isBlank()) {
            h.append(", Token=\"").append(sanitizeHeader(token)).append("\"");
        }
        return h.toString();
    }

    private static String sanitizeHeader(String s) {
        return s.replace("\"", "").replace("\r", "").replace("\n", "");
    }

    private URL endpoint(String path, Map<String, String> params) throws IOException {
        if (closed) throw new ApiException(I18n.current().errConnectionClosedReconnect);
        String cleanPath = path.startsWith("/") ? path.substring(1) : path;
        StringBuilder url = new StringBuilder(base.toASCIIString()).append(cleanPath);
        if (params != null && !params.isEmpty()) {
            StringJoiner query = new StringJoiner("&");
            params.forEach(
                    (k, v) -> {
                        if (v != null)
                            query.add(
                                    URLEncoder.encode(k, StandardCharsets.UTF_8)
                                            + "="
                                            + URLEncoder.encode(v, StandardCharsets.UTF_8));
                    });
            if (query.length() > 0) {
                url.append(cleanPath.contains("?") ? "&" : "?").append(query);
            }
        }
        return URI.create(url.toString()).toURL();
    }

    public HttpURLConnection open(
            String method, String path, Map<String, String> params, String range)
            throws IOException {
        HttpURLConnection c = (HttpURLConnection) endpoint(path, params).openConnection();
        c.setRequestMethod(method);
        c.setConnectTimeout(8000);
        c.setReadTimeout(15000);
        c.setInstanceFollowRedirects(false);
        c.setRequestProperty("Accept-Encoding", "identity");
        c.setRequestProperty("User-Agent", "SPW-Emby/" + CLIENT_VERSION);
        c.setRequestProperty("X-Emby-Authorization", authHeader());
        c.setRequestProperty("Authorization", authHeader());
        String token = accessToken;
        if (token != null && !token.isBlank()) {
            c.setRequestProperty("X-Emby-Token", token);
        }
        if (range != null) c.setRequestProperty("Range", range);
        synchronized (this) {
            if (closed) {
                c.disconnect();
                throw new ApiException(I18n.current().errConnectionClosed);
            }
            connections.add(c);
        }
        return c;
    }

    public HttpURLConnection openAudioStream(String songId, String mediaSourceId, String range)
            throws IOException {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("static", "true");
        if (mediaSourceId != null && !mediaSourceId.isBlank()) {
            params.put("MediaSourceId", mediaSourceId);
        }
        return open("GET", "Audio/" + encodeSegment(songId) + "/stream", params, range);
    }

    public void release(HttpURLConnection c) {
        connections.remove(c);
        c.disconnect();
    }

    private Object requestJson(
            String method, String path, Map<String, String> params, String jsonBody)
            throws IOException {
        HttpURLConnection c = open(method, path, params, null);
        try {
            c.setRequestProperty("Accept", "application/json");
            if (jsonBody != null) {
                byte[] payload = jsonBody.getBytes(StandardCharsets.UTF_8);
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                c.setFixedLengthStreamingMode(payload.length);
                try (OutputStream out = c.getOutputStream()) {
                    out.write(payload);
                }
            }
            int status = c.getResponseCode();
            if (status == 204) return Map.of();
            if (status < 200 || status >= 300) throw httpError(status);
            byte[] bytes;
            try (InputStream in = c.getInputStream()) {
                bytes = readBounded(in, 8 * 1024 * 1024);
            }
            if (bytes.length == 0) return Map.of();
            try {
                return Json.parse(new String(bytes, StandardCharsets.UTF_8));
            } catch (RuntimeException e) {
                throw new ApiException(I18n.current().errInvalidJsonResponse);
            }
        } catch (ApiException e) {
            throw e;
        } catch (IOException e) {
            throw connectionError(e);
        } finally {
            release(c);
        }
    }

    private void postNoContent(String path, Map<String, Object> body) throws IOException {
        requestJson("POST", path, Map.of(), Json.stringifyObject(body));
    }

    private void loadPublicInfo() {
        try {
            Map<String, Object> info = Json.object(requestJson("GET", "System/Info/Public", Map.of(), null));
            String name = Json.str(info, "ServerName");
            String version = Json.str(info, "Version");
            String id = Json.str(info, "Id");
            if (!name.isBlank()) serverName = name;
            if (!version.isBlank()) serverVersion = version;
            if (!id.isBlank()) serverId = id;
        } catch (IOException ignored) {
            // 部分反向代理可能限制 Public 端点；认证或校验成功即可继续。
        }
    }

    /** 用户名与密码登录，换取 AccessToken 与 UserId。 */
    public AuthSession authenticate(String user, char[] password) throws IOException {
        if (user == null || user.isBlank())
            throw new IllegalArgumentException(I18n.current().errEnterUsername);
        if (password == null) password = new char[0];
        String body;
        try {
            Map<String, Object> req = new LinkedHashMap<>();
            req.put("Username", user.trim());
            req.put("Pw", new String(password));
            body = Json.stringifyObject(req);
        } finally {
            Arrays.fill(password, '\0');
        }
        Map<String, Object> res =
                Json.object(requestJson("POST", "Users/AuthenticateByName", Map.of(), body));
        String token = Json.str(res, "AccessToken");
        Map<String, Object> userObj = Json.object(res.get("User"));
        String uid = Json.str(userObj, "Id");
        String uname = Json.str(userObj, "Name");
        boolean isAdmin = Json.bool(Json.object(userObj.get("Policy")), "IsAdministrator");
        String sid = Json.str(res, "ServerId");
        if (token.isBlank() || uid.isBlank())
            throw new ApiException(I18n.current().errAuthMissingToken);
        this.accessToken = token;
        this.userId = uid;
        this.username = uname.isBlank() ? user.trim() : uname;
        this.administrator = isAdmin;
        if (!sid.isBlank()) this.serverId = sid;
        loadPublicInfo();
        return new AuthSession(
                token, uid, this.username, serverName, serverVersion, serverId, isAdmin);
    }

    /** 使用已保存的 AccessToken + UserId 校验会话是否有效。 */
    public AuthSession validateSession() throws IOException {
        requireAuth();
        Map<String, Object> userObj =
                Json.object(requestJson("GET", "Users/" + encodeSegment(userId), Map.of(), null));
        String uid = Json.str(userObj, "Id");
        String uname = Json.str(userObj, "Name");
        boolean isAdmin = Json.bool(Json.object(userObj.get("Policy")), "IsAdministrator");
        if (uid.isBlank()) throw new ApiException(I18n.current().errSavedSessionExpired, 401);
        this.userId = uid;
        if (!uname.isBlank()) this.username = uname;
        this.administrator = isAdmin;
        loadPublicInfo();
        return new AuthSession(
                accessToken, uid, this.username, serverName, serverVersion, serverId, isAdmin);
    }

    /** 触发 Emby 服务端扫描刷新媒体库（需要 Emby 管理员账号权限）。 */
    public void refreshLibrary() throws IOException {
        requireAuth();
        requestJson("POST", "Library/Refresh", Map.of(), null);
    }

    private void requireAuth() throws ApiException {
        if (userId == null || userId.isBlank() || accessToken == null || accessToken.isBlank())
            throw new ApiException(I18n.current().errNotLoggedIn, 401);
    }

    /** 获取用户可见的音乐媒体库列表。 */
    public List<Library> musicLibraries() throws IOException {
        requireAuth();
        Map<String, Object> root =
                Json.object(
                        requestJson("GET", "Users/" + encodeSegment(userId) + "/Views", Map.of(), null));
        List<Library> all =
                Json.objects(root.get("Items")).stream().map(Library::from).toList();
        List<Library> music =
                all.stream()
                        .filter(l -> "music".equalsIgnoreCase(l.collectionType()))
                        .toList();
        return music.isEmpty() ? List.of() : music;
    }

    /** 分页浏览专辑，支持指定音乐库与排序方式。 */
    public List<EmbyModels.Collection> albums(String libraryId, AlbumSort sort, int offset)
            throws IOException {
        requireAuth();
        AlbumSort actualSort = sort == null ? AlbumSort.NAME : sort;
        Map<String, String> params = new LinkedHashMap<>();
        params.put("IncludeItemTypes", "MusicAlbum");
        params.put("Recursive", "true");
        params.put("SortBy", actualSort.sortBy);
        params.put("SortOrder", actualSort.sortOrder);
        params.put("StartIndex", Integer.toString(Math.max(0, offset)));
        params.put("Limit", Integer.toString(PAGE_SIZE));
        params.put("Fields", "ChildCount,AlbumArtists,PrimaryImageAspectRatio");
        if (libraryId != null && !libraryId.isBlank()) params.put("ParentId", libraryId);
        Map<String, Object> root =
                Json.object(
                        requestJson(
                                "GET", "Users/" + encodeSegment(userId) + "/Items", params, null));
        return Json.objects(root.get("Items")).stream()
                .map(EmbyModels.Collection::fromAlbum)
                .toList();
    }

    public List<Song> albumSongs(String albumId) throws IOException {
        requireAuth();
        Map<String, String> params = new LinkedHashMap<>();
        params.put("ParentId", albumId);
        params.put("IncludeItemTypes", "Audio");
        params.put("Recursive", "true");
        params.put("SortBy", "ParentIndexNumber,IndexNumber,SortName");
        params.put("SortOrder", "Ascending");
        params.put("Fields", "MediaSources,UserData");
        params.put("Limit", "500");
        Map<String, Object> root =
                Json.object(
                        requestJson(
                                "GET", "Users/" + encodeSegment(userId) + "/Items", params, null));
        return Json.objects(root.get("Items")).stream().map(Song::from).toList();
    }

    public List<EmbyModels.Collection> playlists(int offset) throws IOException {
        requireAuth();
        Map<String, String> params = new LinkedHashMap<>();
        params.put("IncludeItemTypes", "Playlist");
        params.put("Recursive", "true");
        params.put("SortBy", "SortName");
        params.put("SortOrder", "Ascending");
        params.put("StartIndex", Integer.toString(Math.max(0, offset)));
        params.put("Limit", Integer.toString(PAGE_SIZE));
        params.put("Fields", "ChildCount,RecursiveItemCount");
        Map<String, Object> root =
                Json.object(
                        requestJson(
                                "GET", "Users/" + encodeSegment(userId) + "/Items", params, null));
        List<EmbyModels.Collection> result = new ArrayList<>();
        for (var item : Json.objects(root.get("Items"))) {
            String mediaType = Json.str(item, "MediaType");
            if ("Video".equalsIgnoreCase(mediaType)) continue;
            result.add(EmbyModels.Collection.fromPlaylist(item));
        }
        return List.copyOf(result);
    }

    public List<Song> playlistSongs(String playlistId) throws IOException {
        requireAuth();
        Map<String, String> params = new LinkedHashMap<>();
        params.put("UserId", userId);
        params.put("Fields", "MediaSources,UserData");
        params.put("Limit", "500");
        Map<String, Object> root =
                Json.object(
                        requestJson(
                                "GET",
                                "Playlists/" + encodeSegment(playlistId) + "/Items",
                                params,
                                null));
        List<Song> result = new ArrayList<>();
        for (var item : Json.objects(root.get("Items"))) {
            String type = Json.str(item, "Type");
            if (!type.isBlank() && !"Audio".equalsIgnoreCase(type)) continue;
            result.add(Song.from(item));
        }
        return List.copyOf(result);
    }

    public List<EmbyModels.Collection> artists(String libraryId, int offset) throws IOException {
        requireAuth();
        Map<String, String> params = new LinkedHashMap<>();
        params.put("UserId", userId);
        params.put("Recursive", "true");
        params.put("SortBy", "SortName");
        params.put("SortOrder", "Ascending");
        params.put("StartIndex", Integer.toString(Math.max(0, offset)));
        params.put("Limit", Integer.toString(PAGE_SIZE));
        params.put("Fields", "ChildCount");
        if (libraryId != null && !libraryId.isBlank()) params.put("ParentId", libraryId);
        Map<String, Object> root =
                Json.object(requestJson("GET", "Artists/AlbumArtists", params, null));
        return Json.objects(root.get("Items")).stream()
                .map(EmbyModels.Collection::fromArtist)
                .toList();
    }

    public List<Song> artistSongs(String artistId, String libraryId) throws IOException {
        requireAuth();
        List<Song> songs = queryArtistSongs("AlbumArtistIds", artistId, libraryId);
        if (!songs.isEmpty()) return songs;
        return queryArtistSongs("ArtistIds", artistId, libraryId);
    }

    private List<Song> queryArtistSongs(String paramName, String artistId, String libraryId)
            throws IOException {
        Map<String, String> params = new LinkedHashMap<>();
        params.put(paramName, artistId);
        params.put("IncludeItemTypes", "Audio");
        params.put("Recursive", "true");
        params.put("SortBy", "Album,ParentIndexNumber,IndexNumber,SortName");
        params.put("SortOrder", "Ascending");
        params.put("Fields", "MediaSources,UserData");
        params.put("Limit", "500");
        if (libraryId != null && !libraryId.isBlank()) params.put("ParentId", libraryId);
        Map<String, Object> root =
                Json.object(
                        requestJson(
                                "GET", "Users/" + encodeSegment(userId) + "/Items", params, null));
        return Json.objects(root.get("Items")).stream().map(Song::from).toList();
    }

    public List<Song> favoriteSongs(String libraryId, int offset) throws IOException {
        requireAuth();
        Map<String, String> params = new LinkedHashMap<>();
        params.put("IncludeItemTypes", "Audio");
        params.put("Recursive", "true");
        params.put("Filters", "IsFavorite");
        params.put("SortBy", "SortName");
        params.put("SortOrder", "Ascending");
        params.put("StartIndex", Integer.toString(Math.max(0, offset)));
        params.put("Limit", Integer.toString(PAGE_SIZE));
        params.put("Fields", "MediaSources,UserData");
        if (libraryId != null && !libraryId.isBlank()) params.put("ParentId", libraryId);
        Map<String, Object> root =
                Json.object(
                        requestJson(
                                "GET", "Users/" + encodeSegment(userId) + "/Items", params, null));
        return Json.objects(root.get("Items")).stream().map(Song::from).toList();
    }

    public List<Song> searchSongs(String libraryId, String query, int offset) throws IOException {
        requireAuth();
        Map<String, String> params = new LinkedHashMap<>();
        params.put("IncludeItemTypes", "Audio");
        params.put("Recursive", "true");
        params.put("SearchTerm", query);
        params.put("StartIndex", Integer.toString(Math.max(0, offset)));
        params.put("Limit", Integer.toString(PAGE_SIZE));
        params.put("Fields", "MediaSources,UserData");
        if (libraryId != null && !libraryId.isBlank()) params.put("ParentId", libraryId);
        Map<String, Object> root =
                Json.object(
                        requestJson(
                                "GET", "Users/" + encodeSegment(userId) + "/Items", params, null));
        return Json.objects(root.get("Items")).stream().map(Song::from).toList();
    }

    public byte[] cover(String itemId, String tag, int maxWidth) throws IOException {
        return coverByType(itemId, "Primary", tag, maxWidth);
    }

    public byte[] coverByType(String itemId, String imageType, String tag, int maxWidth)
            throws IOException {
        if (itemId == null || itemId.isBlank()) return null;
        String typeName = (imageType == null || imageType.isBlank()) ? "Primary" : imageType;
        Map<String, String> params = new LinkedHashMap<>();
        params.put("maxWidth", Integer.toString(maxWidth > 0 ? maxWidth : 1024));
        params.put("quality", "90");
        if (tag != null && !tag.isBlank()) params.put("tag", tag);
        HttpURLConnection c =
                open(
                        "GET",
                        "Items/" + encodeSegment(itemId) + "/Images/" + encodeSegment(typeName),
                        params,
                        null);
        try {
            int status = c.getResponseCode();
            if (status == 404) return null;
            if (status != 200) throw httpError(status);
            String type = c.getContentType();
            if (type == null || !type.toLowerCase(Locale.ROOT).startsWith("image/"))
                throw new ApiException(I18n.current().errCoverUnavailable);
            try (InputStream in = c.getInputStream()) {
                return readBounded(in, 4 * 1024 * 1024);
            }
        } finally {
            release(c);
        }
    }

    /**
     * 多策略获取 Emby 歌词，同时兼容外挂 .lrc/.txt 文件与音频内嵌歌词：
     * 1. 读取单曲完整详情中的 MediaStreams（Subtitle/LRC/TXT 轨），按优先级下载原始 .lrc 或 Stream.js TrackEvents；
     * 2. 读取单曲详情中的直接 Lyrics 字段（若存在）；
     * 3. 尝试 /Audio/{Id}/Lyrics 端点（兼容新版本/插件扩展）。
     */
    public String lyrics(Song song) throws IOException {
        requireAuth();
        if (song == null || song.id().isBlank()) return "";
        Map<String, Object> item =
                Json.object(
                        requestJson(
                                "GET",
                                "Users/" + encodeSegment(userId) + "/Items/" + encodeSegment(song.id()),
                                Map.of(),
                                null));

        // 1. 提取所有歌词/文本字幕流（Emby 4.8~4.10 将外挂 .lrc 与内嵌歌词均暴露为 Subtitle MediaStream）。
        List<LyricsStream> streams = extractLyricsStreams(song, item);
        for (LyricsStream stream : streams) {
            String fetched = fetchLyricsStream(song.id(), stream);
            if (!fetched.isBlank()) return fetched;
        }

        // 2. 检查 item 直接携带的 Lyrics 字段。
        Object direct = item.get("Lyrics");
        if (direct instanceof String s && !s.isBlank()) {
            String normalized = EmbyLyrics.normalizePayload(s);
            if (!normalized.isBlank()) return normalized;
        } else if (direct instanceof List<?>) {
            String wrapped = EmbyLyrics.fromLyricsObjects(Json.objects(direct));
            if (!wrapped.isBlank()) return wrapped;
        }

        // 3. 尝试 /Audio/{Id}/Lyrics（404/405 自动熔断缓存，不反复探测）。
        if (!lyricsApiUnsupported) {
            String apiLyrics = tryFetchText("Audio/" + encodeSegment(song.id()) + "/Lyrics", true);
            if (!apiLyrics.isBlank()) {
                String normalized = EmbyLyrics.normalizePayload(apiLyrics);
                if (!normalized.isBlank()) return normalized;
            }
        }
        return "";
    }

    private List<LyricsStream> extractLyricsStreams(Song song, Map<String, Object> item) {
        List<LyricsStream> result = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        String defaultSourceId = song.mediaSourceId().isBlank() ? song.id() : song.mediaSourceId();

        for (Map<String, Object> source : Json.objects(item.get("MediaSources"))) {
            String sourceId = Json.str(source, "Id");
            if (sourceId.isBlank()) sourceId = defaultSourceId;
            collectLyricsStreams(sourceId, Json.objects(source.get("MediaStreams")), seen, result);
        }
        collectLyricsStreams(defaultSourceId, Json.objects(item.get("MediaStreams")), seen, result);
        result.sort(Comparator.comparingInt(LyricsStream::priority).thenComparingInt(LyricsStream::index));
        return result;
    }

    private static void collectLyricsStreams(
            String mediaSourceId,
            List<Map<String, Object>> streams,
            Set<String> seen,
            List<LyricsStream> out) {
        for (Map<String, Object> s : streams) {
            String type = Json.str(s, "Type");
            String codec = Json.str(s, "Codec").toLowerCase(Locale.ROOT);
            boolean textSub = Json.bool(s, "IsTextSubtitleStream");
            boolean isLyricCodec =
                    codec.equals("lrc")
                            || codec.equals("elrc")
                            || codec.equals("txt")
                            || codec.equals("srt")
                            || codec.equals("subrip")
                            || codec.equals("vtt")
                            || codec.equals("webvtt");
            if (!"Subtitle".equalsIgnoreCase(type) && !"Lyric".equalsIgnoreCase(type) && !isLyricCodec)
                continue;
            if ("Subtitle".equalsIgnoreCase(type) && !textSub && !isLyricCodec && !codec.isEmpty())
                continue;
            int index = (int) Json.number(s, "Index");
            String key = mediaSourceId + ":" + index;
            if (!seen.add(key)) continue;
            out.add(
                    new LyricsStream(
                            index,
                            mediaSourceId,
                            codec,
                            Json.str(s, "DeliveryUrl"),
                            Json.bool(s, "IsExternal"),
                            Json.str(s, "DisplayTitle"),
                            Json.str(s, "Language")));
        }
    }

    private String fetchLyricsStream(String itemId, LyricsStream stream) throws IOException {
        String sourceId = stream.mediaSourceId().isBlank() ? itemId : stream.mediaSourceId();
        String basePrefix =
                "Videos/"
                        + encodeSegment(itemId)
                        + "/"
                        + encodeSegment(sourceId)
                        + "/Subtitles/"
                        + stream.index();
        List<String> candidates = new ArrayList<>();
        // 对于 LRC 优先尝试原样下载 .lrc，保留双语翻译与逐字标签。
        if ("lrc".equalsIgnoreCase(stream.codec()) || "elrc".equalsIgnoreCase(stream.codec())) {
            candidates.add(basePrefix + "/Stream.lrc");
        }
        if (!stream.deliveryUrl().isBlank()) {
            candidates.add(normalizeRelativePath(stream.deliveryUrl()));
        }
        // Emby 4.8~4.10 通用的结构化文本轨端点，外挂 .lrc 与内嵌歌词均能转为 TrackEvents JSON。
        candidates.add(basePrefix + "/Stream.js");
        candidates.add(basePrefix + "/0/Stream.js");
        candidates.add(basePrefix + "/Stream.txt");

        Set<String> tried = new HashSet<>();
        for (String path : candidates) {
            if (path.isBlank() || !tried.add(path)) continue;
            String raw = tryFetchText(path, false);
            if (!raw.isBlank()) {
                String normalized = EmbyLyrics.normalizePayload(raw);
                if (!normalized.isBlank()) return normalized;
            }
        }
        return "";
    }

    private String normalizeRelativePath(String path) {
        String p = path.trim();
        if (p.startsWith("http://") || p.startsWith("https://")) return "";
        if (p.startsWith("/")) p = p.substring(1);
        // 若 base 已经包含 /emby/ 前缀且 DeliveryUrl 也以 emby/ 开头，避免重复拼接。
        String basePath = base.getRawPath();
        if (basePath != null
                && basePath.toLowerCase(Locale.ROOT).endsWith("/emby/")
                && p.toLowerCase(Locale.ROOT).startsWith("emby/")) {
            p = p.substring(5);
        }
        return p;
    }

    private String tryFetchText(String path, boolean markUnsupportedOn404) throws IOException {
        HttpURLConnection c = open("GET", path, Map.of(), null);
        try {
            int status = c.getResponseCode();
            if (status == 404 || status == 405 || status == 501) {
                if (markUnsupportedOn404) lyricsApiUnsupported = true;
                return "";
            }
            if (status == 204) return "";
            if (status != 200) return "";
            byte[] bytes;
            try (InputStream in = c.getInputStream()) {
                bytes = readBounded(in, EmbyLyrics.MAX_CHARS * 2);
            }
            return new String(bytes, StandardCharsets.UTF_8);
        } catch (ApiException e) {
            return "";
        } finally {
            release(c);
        }
    }

    /** Emby Sessions 上报：开始播放。 */
    public void reportPlayingStart(Song song, String playSessionId, long positionMs)
            throws IOException {
        requireAuth();
        postNoContent("Sessions/Playing", playbackBody(song, playSessionId, positionMs, false));
    }

    /** Emby Sessions 上报：播放进度与暂停态。 */
    public void reportPlayingProgress(
            Song song, String playSessionId, long positionMs, boolean paused) throws IOException {
        requireAuth();
        postNoContent(
                "Sessions/Playing/Progress", playbackBody(song, playSessionId, positionMs, paused));
    }

    /** Emby Sessions 上报：停止或切歌。 */
    public void reportPlayingStopped(Song song, String playSessionId, long positionMs)
            throws IOException {
        requireAuth();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("ItemId", song.id());
        if (!song.mediaSourceId().isBlank()) body.put("MediaSourceId", song.mediaSourceId());
        body.put("PlaySessionId", playSessionId);
        body.put("PositionTicks", Math.max(0L, positionMs) * 10_000L);
        postNoContent("Sessions/Playing/Stopped", body);
    }

    private static Map<String, Object> playbackBody(
            Song song, String playSessionId, long positionMs, boolean paused) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("ItemId", song.id());
        if (!song.mediaSourceId().isBlank()) body.put("MediaSourceId", song.mediaSourceId());
        body.put("PlaySessionId", playSessionId);
        body.put("PlayMethod", "DirectPlay");
        body.put("CanSeek", true);
        body.put("IsPaused", paused);
        body.put("PositionTicks", Math.max(0L, positionMs) * 10_000L);
        return body;
    }

    public void setFavorite(String itemId, boolean favorite) throws IOException {
        requireAuth();
        requestJson(
                favorite ? "POST" : "DELETE",
                "Users/" + encodeSegment(userId) + "/FavoriteItems/" + encodeSegment(itemId),
                Map.of(),
                null);
    }

    /** 分页拉取全部音频曲目（含音质、红心、流派、年份与创建日期，供原生曲库同步）。 */
    public List<Song> allSongs(String libraryId, int offset, int limit) throws IOException {
        requireAuth();
        Map<String, String> params = new LinkedHashMap<>();
        params.put("IncludeItemTypes", "Audio");
        params.put("Recursive", "true");
        params.put("SortBy", "SortName");
        params.put("SortOrder", "Ascending");
        params.put("StartIndex", Integer.toString(Math.max(0, offset)));
        params.put("Limit", Integer.toString(limit > 0 ? limit : SYNC_PAGE_SIZE));
        params.put("Fields", "MediaSources,MediaStreams,UserData,Genres,DateCreated,ProductionYear");
        if (libraryId != null && !libraryId.isBlank()) params.put("ParentId", libraryId);
        Map<String, Object> root =
                Json.object(
                        requestJson(
                                "GET", "Users/" + encodeSegment(userId) + "/Items", params, null));
        return Json.objects(root.get("Items")).stream().map(Song::from).toList();
    }

    /** 按入库时间倒序拉取最近新增的音频曲目（供「Emby 最近新增」智能歌单）。 */
    public List<Song> recentSongs(String libraryId, int limit) throws IOException {
        requireAuth();
        Map<String, String> params = new LinkedHashMap<>();
        params.put("IncludeItemTypes", "Audio");
        params.put("Recursive", "true");
        params.put("SortBy", "DateCreated");
        params.put("SortOrder", "Descending");
        params.put("StartIndex", "0");
        params.put("Limit", Integer.toString(limit > 0 ? limit : 50));
        params.put("Fields", "MediaSources,UserData,DateCreated");
        if (libraryId != null && !libraryId.isBlank()) params.put("ParentId", libraryId);
        Map<String, Object> root =
                Json.object(
                        requestJson(
                                "GET", "Users/" + encodeSegment(userId) + "/Items", params, null));
        return Json.objects(root.get("Items")).stream().map(Song::from).toList();
    }

    /** 按单曲 ID 获取详情，供重启后按需播放或刷新封面/歌词。 */
    public Song songById(String songId) throws IOException {
        requireAuth();
        Map<String, Object> item =
                Json.object(
                        requestJson(
                                "GET",
                                "Users/" + encodeSegment(userId) + "/Items/" + encodeSegment(songId),
                                Map.of(),
                                null));
        return Song.from(item);
    }

    /** 分页拉取艺术家列表（含头图 ImageTags 与红心 UserData.IsFavorite）。 */
    public List<ArtistInfo> allArtists(String libraryId, int offset, int limit) throws IOException {
        return fetchArtistInfos("Artists", libraryId, offset, limit);
    }

    /** 分页拉取专辑艺术家列表，与 Artists 合并避免遗漏仅在 AlbumArtists 中有头图的条目。 */
    public List<ArtistInfo> allAlbumArtists(String libraryId, int offset, int limit)
            throws IOException {
        return fetchArtistInfos("Artists/AlbumArtists", libraryId, offset, limit);
    }

    private List<ArtistInfo> fetchArtistInfos(
            String endpoint, String libraryId, int offset, int limit) throws IOException {
        requireAuth();
        Map<String, String> params = new LinkedHashMap<>();
        params.put("UserId", userId);
        params.put("Recursive", "true");
        params.put("SortBy", "SortName");
        params.put("SortOrder", "Ascending");
        params.put("StartIndex", Integer.toString(Math.max(0, offset)));
        params.put("Limit", Integer.toString(limit > 0 ? limit : SYNC_PAGE_SIZE));
        params.put("Fields", "UserData,Overview,PrimaryImageAspectRatio");
        if (libraryId != null && !libraryId.isBlank()) params.put("ParentId", libraryId);
        Map<String, Object> root = Json.object(requestJson("GET", endpoint, params, null));
        return Json.objects(root.get("Items")).stream().map(ArtistInfo::from).toList();
    }

    /** 拉取全部音频歌单详情（过滤纯视频歌单）。 */
    public List<PlaylistInfo> allPlaylists(int offset, int limit) throws IOException {
        requireAuth();
        Map<String, String> params = new LinkedHashMap<>();
        params.put("IncludeItemTypes", "Playlist");
        params.put("Recursive", "true");
        params.put("SortBy", "SortName");
        params.put("SortOrder", "Ascending");
        params.put("StartIndex", Integer.toString(Math.max(0, offset)));
        params.put("Limit", Integer.toString(limit > 0 ? limit : SYNC_PAGE_SIZE));
        params.put("Fields", "ChildCount,RecursiveItemCount,Overview");
        Map<String, Object> root =
                Json.object(
                        requestJson(
                                "GET", "Users/" + encodeSegment(userId) + "/Items", params, null));
        List<PlaylistInfo> result = new ArrayList<>();
        for (var item : Json.objects(root.get("Items"))) {
            String mediaType = Json.str(item, "MediaType");
            if ("Video".equalsIgnoreCase(mediaType)) continue;
            result.add(PlaylistInfo.from(item));
        }
        return List.copyOf(result);
    }

    /** 在 Emby 服务端新建音频歌单并返回新建歌单的 Emby ID。 */
    public String createPlaylist(String name, List<String> songIds) throws IOException {
        requireAuth();
        if (name == null || name.isBlank())
            throw new IllegalArgumentException(I18n.current().errPlaylistNameEmpty);
        Map<String, String> params = new LinkedHashMap<>();
        params.put("Name", name.trim());
        params.put("UserId", userId);
        params.put("MediaType", "Audio");
        if (songIds != null && !songIds.isEmpty()) {
            params.put("Ids", String.join(",", songIds));
        }
        Map<String, Object> res = Json.object(requestJson("POST", "Playlists", params, "{}"));
        String id = Json.str(res, "Id");
        if (id.isBlank()) throw new ApiException(I18n.current().errCreatePlaylistNoId);
        return id;
    }

    /** 向 Emby 歌单追加歌曲。 */
    public void addPlaylistItems(String playlistId, List<String> songIds) throws IOException {
        requireAuth();
        if (songIds == null || songIds.isEmpty()) return;
        Map<String, String> params = new LinkedHashMap<>();
        params.put("Ids", String.join(",", songIds));
        params.put("UserId", userId);
        requestJson("POST", "Playlists/" + encodeSegment(playlistId) + "/Items", params, "");
    }

    /** 从 Emby 歌单按 PlaylistItemId（EntryIds）移除歌曲。 */
    public void removePlaylistItems(String playlistId, List<String> entryIds) throws IOException {
        requireAuth();
        if (entryIds == null || entryIds.isEmpty()) return;
        Map<String, String> params = new LinkedHashMap<>();
        params.put("EntryIds", String.join(",", entryIds));
        requestJson("DELETE", "Playlists/" + encodeSegment(playlistId) + "/Items", params, null);
    }

    private static String encodeSegment(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    public static byte[] readBounded(InputStream in, int limit) throws IOException {
        byte[] b = in.readNBytes(limit + 1);
        if (b.length > limit) throw new ApiException(I18n.current().errResponseTooLarge);
        return b;
    }

    public static ApiException httpError(int status) {
        return new ApiException(
                status == 401 || status == 403
                        ? I18n.current().errHttpAuth(status)
                        : I18n.current().errHttpGeneric(status),
                status);
    }

    public static ApiException connectionError(IOException e) {
        if (e instanceof ApiException a) return a;
        if (e instanceof javax.net.ssl.SSLException)
            return new ApiException(I18n.current().errTlsFailed);
        if (e instanceof SocketTimeoutException) return new ApiException(I18n.current().errTimeout);
        return new ApiException(I18n.current().errConnectionInterrupted);
    }

    @Override
    public synchronized void close() {
        closed = true;
        accessToken = null;
        connections.forEach(HttpURLConnection::disconnect);
        connections.clear();
    }
}
