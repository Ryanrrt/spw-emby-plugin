package io.github.ryanrrt.spw.emby.playback;

import io.github.ryanrrt.spw.emby.model.EmbyModels.Song;
import java.util.*;

/**
 * Emby Sessions 三段式上报状态机（Playing / Progress / Stopped）；
 * 纯状态计算，由宿主串行线程采样，不执行网络请求。
 */
public final class EmbyPlaybackTracker {
    public enum Kind {
        START,
        PROGRESS,
        STOPPED
    }

    public record Event(
            Kind kind, Song song, String playSessionId, long positionMs, boolean paused) {}

    private static final long PROGRESS_INTERVAL_MS = 10_000L;
    private static final long SEEK_THRESHOLD_MS = 3_000L;

    private Song activeSong;
    private Object activeIncarnation;
    private String playSessionId;
    private boolean started;
    private boolean lastPaused;
    private long lastPositionMs;
    private long lastReportMonotonicMs;
    private long lastSampleMonotonicMs;

    public List<Event> sample(
            Song song, Object incarnation, boolean playing, long positionMs, long monotonicMs) {
        if (song == null || incarnation == null) {
            return flushStop();
        }
        long clampedPos = Math.max(0L, positionMs);
        List<Event> events = new ArrayList<>(2);
        boolean switched =
                activeSong == null
                        || !Objects.equals(activeSong.id(), song.id())
                        || incarnation != activeIncarnation;
        if (switched) {
            if (started && activeSong != null) {
                events.add(
                        new Event(
                                Kind.STOPPED, activeSong, playSessionId, lastPositionMs, true));
            }
            activeSong = song;
            activeIncarnation = incarnation;
            playSessionId = UUID.randomUUID().toString().replace("-", "");
            started = false;
            lastPaused = !playing;
            lastPositionMs = clampedPos;
            lastReportMonotonicMs = monotonicMs;
            lastSampleMonotonicMs = monotonicMs;
        }

        boolean paused = !playing;
        if (!started) {
            if (playing) {
                started = true;
                lastPaused = false;
                lastPositionMs = clampedPos;
                lastReportMonotonicMs = monotonicMs;
                lastSampleMonotonicMs = monotonicMs;
                events.add(new Event(Kind.START, song, playSessionId, clampedPos, false));
            }
            return events;
        }

        long elapsed = Math.max(0L, monotonicMs - lastSampleMonotonicMs);
        long expectedPos = lastPaused ? lastPositionMs : lastPositionMs + elapsed;
        boolean jumped = Math.abs(clampedPos - expectedPos) >= SEEK_THRESHOLD_MS;
        boolean pauseChanged = paused != lastPaused;
        boolean due = monotonicMs - lastReportMonotonicMs >= PROGRESS_INTERVAL_MS;

        if (pauseChanged || jumped || (!paused && due)) {
            events.add(new Event(Kind.PROGRESS, song, playSessionId, clampedPos, paused));
            lastReportMonotonicMs = monotonicMs;
        }
        lastPaused = paused;
        lastPositionMs = clampedPos;
        lastSampleMonotonicMs = monotonicMs;
        return events;
    }

    /** 切出插件队列、播完、断开或停用时补发一次 Stopped。 */
    public List<Event> flushStop() {
        if (!started || activeSong == null) {
            reset();
            return List.of();
        }
        Event stop = new Event(Kind.STOPPED, activeSong, playSessionId, lastPositionMs, true);
        reset();
        return List.of(stop);
    }

    /** 读取快照不一致时暂停进度判定，但不丢失已激活会话。 */
    public void suspend() {
        // 保留 activeSong 与 playSessionId，等下一次一致快照恢复。
    }

    public void reset() {
        activeSong = null;
        activeIncarnation = null;
        playSessionId = null;
        started = false;
        lastPaused = false;
        lastPositionMs = 0L;
        lastReportMonotonicMs = 0L;
        lastSampleMonotonicMs = 0L;
    }
}
