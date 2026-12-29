package io.github.ryanrrt.spw.emby.sync;

import java.util.List;

/**
 * SPW 原生曲库读写抽象接口，使同步引擎与双向监听可完全脱离宿主进行单元测试，
 * 生产环境由 {@code NativeLibraryBridge} 通过动态 Metadata 反射实现。
 */
public interface NativeLibraryPort {
    record TrackRecord(
            String id,
            String title,
            String artist,
            String album,
            String albumArtist,
            String genre,
            int year,
            int number,
            boolean favorite,
            int playCount,
            int order,
            String path,
            boolean readable,
            long sizeBytes,
            long addedTimeMs,
            long modifiedTimeMs,
            int coverRevision,
            long durationMs,
            int bitsPerSample,
            int sampleRate,
            float bitrateKbps) {}

    record ArtistRecord(
            String name,
            boolean albumArtist,
            String cover,
            long coverModifiedTime,
            int coverRevision,
            String about,
            String website,
            boolean favorite,
            boolean userEdited) {}

    record PlaylistRecord(String id, String title, String description, List<String> trackIds) {}

    List<TrackRecord> readAllTracks() throws Exception;

    void insertTracks(List<TrackRecord> tracks) throws Exception;

    void updateTracks(List<TrackRecord> tracks) throws Exception;

    void updateTrackFavorite(String trackId, boolean favorite) throws Exception;

    void deleteTrackIds(List<String> trackIds) throws Exception;

    List<ArtistRecord> readAllArtists() throws Exception;

    void updateArtists(List<ArtistRecord> artists) throws Exception;

    void updateArtistFavorite(String artistName, boolean favorite) throws Exception;

    List<PlaylistRecord> readAllPlaylists() throws Exception;

    String createPlaylist(String title, String description, List<String> trackIds) throws Exception;

    /** 原地更新歌单标题与简介（保留歌单 ID、排序与曲目关联）。 */
    default void updatePlaylistMetadata(String playlistId, String title, String description)
            throws Exception {}

    void addTracksToPlaylist(String playlistId, List<String> trackIds) throws Exception;

    void removeTracksFromPlaylist(String playlistId, List<String> trackIds) throws Exception;

    void deletePlaylists(List<String> playlistIds) throws Exception;

    /** 触发 SPW 重建派生曲库表（Genre / Album / Artist / TrackArtist / FlatFolder）。 */
    default void rebuildDerivedLibraries() throws Exception {}
}
