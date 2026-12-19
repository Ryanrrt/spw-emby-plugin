package io.github.ryanrrt.spw.emby.host;

import io.github.ryanrrt.spw.emby.model.EmbyModels.Song;
import io.github.ryanrrt.spw.emby.stream.LoopbackServer;
import java.util.List;
import java.util.function.Function;

/** 唯一宿主边界；协议与窗口不认识混淆类。 */
public interface HostAdapter extends AutoCloseable {
    void check() throws Exception;

    /** 注册实时流解析器，使 SPW 原生曲库中的 https://spw-emby.local/... 曲目可直接起播。 */
    default void attachStreamResolver(Function<String, String> resolver) throws Exception {}

    void play(List<Song> songs, int index, String identity, LoopbackServer server) throws Exception;

    void detach() throws Exception;

    default String currentLocation() throws Exception {
        return null;
    }

    record PlaybackSnapshot(
            String location, Object incarnation, boolean playing, long positionMs, boolean ended) {
        public PlaybackSnapshot(
                String location, Object incarnation, boolean playing, long positionMs) {
            this(location, incarnation, playing, positionMs, false);
        }
    }

    default PlaybackSnapshot playbackSnapshot() throws Exception {
        return null;
    }

    default Object metadataRevision() throws Exception {
        return null;
    }

    default void invalidateMetadata() {}

    default boolean publishMetadata(String location, Object revision, byte[] cover, String lyrics)
            throws Exception {
        return false;
    }

    @Override
    void close() throws Exception;
}
