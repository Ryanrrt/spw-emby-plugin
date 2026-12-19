package io.github.ryanrrt.spw.emby;

import com.xuncorp.spw.workshop.api.PlaybackExtensionPoint;
import org.pf4j.Extension;

/**
 * 通过官方 PlaybackExtensionPoint.onAfterLoadLyrics 为 Emby 曲目提供歌词：
 * - 让 Emby 内嵌/外置歌词进入 SPW 原生歌词管线，自动通知所有歌词美化/桌面歌词插件；
 * - Emby 无歌词时返回 null，交由宿主下游其他在线歌词插件继续处理。
 */
@Extension
public final class EmbyPlaybackExtension implements PlaybackExtensionPoint {
    @Override
    public String onAfterLoadLyrics(MediaItem mediaItem) {
        if (mediaItem == null) return null;
        return EmbyPlugin.loadLyricsForLocation(mediaItem.getPath());
    }
}
