package io.github.ryanrrt.spw.emby.model;

import io.github.ryanrrt.spw.emby.net.EmbyClient;

/**
 * 写入 SPW 原生曲库的稳定虚拟 URI（使用 RFC 6762 保留域名 .local 与 https 协议，
 * 避免被 Vri.parse 误加 file:/// 前缀，也不绑定易变的本地随机回环端口）。
 */
public final class EmbyUri {
    public static final String SCHEME_HOST = "https://spw-emby.local/";
    public static final String TRACK_ID_PREFIX = "spw-emby-";
    public static final String PLAYLIST_ID_PREFIX = "spw-emby-pl-";

    public record Parsed(String serverKey, String kind, String itemId) {}

    private EmbyUri() {}

    public static String serverKey(String serverIdentity) {
        if (serverIdentity == null || serverIdentity.isBlank()) return "default";
        if (serverIdentity.matches("[0-9a-fA-F]{16,}")) {
            return serverIdentity.substring(0, 16);
        }
        return EmbyClient.hash(serverIdentity).substring(0, 16);
    }

    public static String songUri(String serverIdentity, String songId) {
        return SCHEME_HOST + serverKey(serverIdentity) + "/song/" + songId;
    }

    public static String artistUri(String serverIdentity, String artistId) {
        return SCHEME_HOST + serverKey(serverIdentity) + "/artist/" + artistId;
    }

    public static String serverPrefix(String serverIdentity) {
        return SCHEME_HOST + serverKey(serverIdentity) + "/";
    }

    public static String trackId(String serverIdentity, String songId) {
        return TRACK_ID_PREFIX + EmbyClient.hash(serverIdentity + "\n" + songId);
    }

    public static String playlistId(String serverIdentity, String embyPlaylistId) {
        return PLAYLIST_ID_PREFIX + EmbyClient.hash(serverIdentity + "\n" + embyPlaylistId);
    }

    public static boolean isEmbyUri(String value) {
        return value != null && value.startsWith(SCHEME_HOST);
    }

    public static boolean isEmbyTrackId(String id) {
        return id != null && id.startsWith(TRACK_ID_PREFIX);
    }

    public static boolean isEmbyPlaylistId(String id) {
        return id != null && id.startsWith(PLAYLIST_ID_PREFIX);
    }

    public static Parsed parse(String value) {
        if (!isEmbyUri(value)) return null;
        String rest = value.substring(SCHEME_HOST.length());
        int first = rest.indexOf('/');
        if (first <= 0) return null;
        int second = rest.indexOf('/', first + 1);
        if (second <= first + 1 || second >= rest.length() - 1) return null;
        String key = rest.substring(0, first);
        String kind = rest.substring(first + 1, second);
        String itemId = rest.substring(second + 1);
        if (!kind.equals("song") && !kind.equals("artist")) return null;
        return new Parsed(key, kind, itemId);
    }
}
