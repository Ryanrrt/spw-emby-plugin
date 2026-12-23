package io.github.ryanrrt.spw.emby;

import com.xuncorp.spw.workshop.api.PlaybackExtensionPoint;
import org.pf4j.Extension;

/**
 * 通过官方 PlaybackExtensionPoint 接入 SPW 播放与歌词生命周期：
 * - onBeforeLoadLyrics / onStateChanged：切歌瞬间立刻唤醒 Emby 封面与 SMTC 刷新，消除 500ms 轮询延迟；
 * - onAfterLoadLyrics：按需提供 Emby 内嵌/外置歌词，关闭开关或无歌词时返回 null 交由第三方歌词插件接管。
 */
@Extension
public final class EmbyPlaybackExtension implements PlaybackExtensionPoint {
    @Override
    public String onBeforeLoadLyrics(MediaItem mediaItem) {
        if (mediaItem != null) {
            EmbyPlugin.notifyTrackChanged(mediaItem.getPath());
        }
        return null;
    }

    @Override
    public String onAfterLoadLyrics(MediaItem mediaItem) {
        if (mediaItem == null) return null;
        return EmbyPlugin.loadLyricsForLocation(mediaItem.getPath());
    }

    @Override
    public void onStateChanged(State state) {
        if (state == State.Ready) {
            EmbyPlugin.notifyTrackChanged(null);
        }
    }
}
