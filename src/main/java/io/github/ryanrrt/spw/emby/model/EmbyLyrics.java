package io.github.ryanrrt.spw.emby.model;

import io.github.ryanrrt.spw.emby.net.Json;
import java.util.*;
import java.util.regex.*;

/**
 * 将 Emby 的多种歌词载荷（原始 LRC、Stream.js TrackEvents JSON、/Audio/{Id}/Lyrics JSON、SRT/VTT、纯文本）
 * 规范化为 Salt Player 原生 SplDecoder 与歌词插件生态兼容的文本格式。
 */
public final class EmbyLyrics {
    public static final int MAX_CHARS = 262_144;
    private static final Pattern SRT_TIMECODE =
            Pattern.compile(
                    "^(?:(\\d{1,2}):)?(\\d{2}):(\\d{2})[,.](\\d{1,3})\\s*-->\\s*.*$");
    private static final Pattern HTML_BREAK = Pattern.compile("(?i)<br\\s*/?>");
    private static final Pattern HTML_TAG = Pattern.compile("<[^>]+>");

    private EmbyLyrics() {}

    /** 解析 Emby Stream.js 返回的 TrackEvents JSON。 */
    public static String fromTrackEventsJson(String jsonText) {
        if (jsonText == null || jsonText.isBlank()) return "";
        Object parsed = Json.parse(jsonText);
        Map<String, Object> root = Json.object(parsed);
        List<Map<String, Object>> events = Json.objects(root.get("TrackEvents"));
        if (events.isEmpty()) return "";
        StringBuilder out = new StringBuilder();
        for (Map<String, Object> event : events) {
            String text = cleanTrackText(Json.str(event, "Text"));
            if (text.isEmpty()) continue;
            long ticks = Math.max(0L, Json.number(event, "StartPositionTicks"));
            boolean hasStart = event.get("StartPositionTicks") instanceof Number;
            String[] lines = text.split("\n");
            for (String line : lines) {
                String trimmed = line.strip();
                if (trimmed.isEmpty()) continue;
                if (hasStart) out.append(formatTimestamp(ticks / 10_000L));
                out.append(trimmed).append('\n');
                checkLimit(out);
            }
        }
        return out.toString();
    }

    /** 解析 /Audio/{Id}/Lyrics 返回的 JSON（{ Lyrics: [{ Text, Start }] }）。 */
    public static String fromLyricsApiJson(String jsonText) {
        if (jsonText == null || jsonText.isBlank()) return "";
        Object parsed = Json.parse(jsonText);
        Map<String, Object> root = Json.object(parsed);
        return fromLyricsObjects(Json.objects(root.get("Lyrics")));
    }

    /** 将结构化歌词对象列表（{ Text, Start }）转换为标准 LRC 或纯文本。 */
    public static String fromLyricsObjects(List<Map<String, Object>> lines) {
        if (lines == null || lines.isEmpty()) return "";
        StringBuilder out = new StringBuilder();
        for (Map<String, Object> line : lines) {
            String text = cleanTrackText(Json.str(line, "Text"));
            if (text.isEmpty()) continue;
            Object startObj = line.get("Start");
            if (startObj instanceof Number n) {
                long raw = Math.max(0L, n.longValue());
                // Emby / Jellyfin Start 字段单位为 100ns ticks。
                long ms = raw / 10_000L;
                for (String part : text.split("\n")) {
                    String trimmed = part.strip();
                    if (!trimmed.isEmpty()) {
                        out.append(formatTimestamp(ms)).append(trimmed).append('\n');
                        checkLimit(out);
                    }
                }
            } else {
                out.append(text).append('\n');
                checkLimit(out);
            }
        }
        return out.toString();
    }

    /** 将 SRT / WebVTT 文本转换为标准 LRC。 */
    public static String fromSrtOrVtt(String raw) {
        if (raw == null || raw.isBlank()) return "";
        String clean = stripBom(raw).replace("\r\n", "\n").replace('\r', '\n');
        String[] blocks = clean.split("\n\\s*\n");
        StringBuilder out = new StringBuilder();
        for (String block : blocks) {
            String[] lines = block.split("\n");
            int timeLine = -1;
            long startMs = -1;
            for (int i = 0; i < lines.length; i++) {
                Matcher m = SRT_TIMECODE.matcher(lines[i].strip());
                if (m.matches()) {
                    long hours = m.group(1) == null ? 0 : Long.parseLong(m.group(1));
                    long minutes = Long.parseLong(m.group(2));
                    long seconds = Long.parseLong(m.group(3));
                    String frac = m.group(4);
                    while (frac.length() < 3) frac += "0";
                    long millis = Long.parseLong(frac.substring(0, 3));
                    startMs = ((hours * 60 + minutes) * 60 + seconds) * 1000 + millis;
                    timeLine = i;
                    break;
                }
            }
            if (timeLine < 0) continue;
            String ts = formatTimestamp(startMs);
            for (int i = timeLine + 1; i < lines.length; i++) {
                String text = cleanTrackText(lines[i]).strip();
                if (!text.isEmpty()) {
                    out.append(ts).append(text).append('\n');
                    checkLimit(out);
                }
            }
        }
        return out.toString();
    }

    /** 智能识别并规范化任意 Emby 歌词文本（JSON / LRC / SRT / VTT / 纯文本）。 */
    public static String normalizePayload(String raw) {
        if (raw == null) return "";
        String clean = stripBom(raw);
        if (clean.length() > MAX_CHARS) throw new IllegalArgumentException("歌词内容过大");
        String trimmed = clean.strip();
        if (trimmed.isEmpty()) return "";
        if (trimmed.startsWith("{")) {
            try {
                String trackEvents = fromTrackEventsJson(trimmed);
                if (!trackEvents.isBlank()) return trackEvents;
                String apiLyrics = fromLyricsApiJson(trimmed);
                if (!apiLyrics.isBlank()) return apiLyrics;
            } catch (RuntimeException ignored) {
                return "";
            }
            return "";
        }
        if (trimmed.startsWith("WEBVTT") || trimmed.contains(" --> ")) {
            String converted = fromSrtOrVtt(clean);
            if (!converted.isBlank()) return converted;
        }
        // 保留原始 LRC（含双语同时间戳、逐字时间戳）或纯文本歌词，仅统一换行符。
        return clean.replace("\r\n", "\n").replace('\r', '\n');
    }

    public static String formatTimestamp(long timeMs) {
        long safe = Math.max(0L, timeMs);
        long minutes = safe / 60_000L;
        long seconds = (safe / 1_000L) % 60L;
        long millis = safe % 1_000L;
        return String.format(Locale.ROOT, "[%02d:%02d.%03d]", minutes, seconds, millis);
    }

    private static String stripBom(String text) {
        return text.startsWith("\uFEFF") ? text.substring(1) : text;
    }

    private static String cleanTrackText(String text) {
        if (text == null || text.isEmpty()) return "";
        String withBreaks = HTML_BREAK.matcher(text).replaceAll("\n");
        String stripped = HTML_TAG.matcher(withBreaks).replaceAll("");
        return stripped.replace("\r\n", "\n").replace('\r', '\n');
    }

    private static void checkLimit(StringBuilder out) {
        if (out.length() > MAX_CHARS) throw new IllegalArgumentException("歌词内容过大");
    }
}
