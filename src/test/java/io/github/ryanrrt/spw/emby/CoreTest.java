package io.github.ryanrrt.spw.emby;

import io.github.ryanrrt.spw.emby.host.HostAdapter;
import io.github.ryanrrt.spw.emby.i18n.I18n;
import io.github.ryanrrt.spw.emby.model.EmbyLyrics;
import io.github.ryanrrt.spw.emby.model.EmbyModels;
import io.github.ryanrrt.spw.emby.model.EmbyUri;
import io.github.ryanrrt.spw.emby.net.EmbyClient;
import io.github.ryanrrt.spw.emby.playback.EmbyPlaybackTracker;
import io.github.ryanrrt.spw.emby.stream.*;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

/** Emby 协议、多格式歌词、回环流代理缓存、会话上报与扩展点协作核心回归测试。 */
public final class CoreTest {
    public static void main(String[] args) throws Exception {
        testUrlNormalization();
        testLyricsParsing();
        testPlaybackTracker();
        testEmbyClientAndSubpath();
        testLoopbackAndCache();
        testExtensionLyricsCollaboration();
        System.out.println("PASS CoreTest (Emby client, lyrics, loopback stream, cache, reporting)");
    }

    private static void testUrlNormalization() {
        check(
                EmbyClient.normalize("https://emby.example.com", false)
                        .toASCIIString()
                        .equals("https://emby.example.com/"),
                "HTTPS root normalized");
        check(
                EmbyClient.normalize("https://emby.example.com:443/emby", false)
                        .toASCIIString()
                        .equals("https://emby.example.com/emby/"),
                "HTTPS default port stripped and subpath kept");
        check(
                EmbyClient.normalize("http://192.168.1.5:8096/emby/", true)
                        .toASCIIString()
                        .equals("http://192.168.1.5:8096/emby/"),
                "HTTP allowed when explicit");
        expectThrows(() -> EmbyClient.normalize("http://192.168.1.5:8096", false));
        expectThrows(() -> EmbyClient.normalize("https://user:pass@emby.example.com", false));
        expectThrows(() -> EmbyClient.normalize("https://emby.example.com?api_key=1", false));
    }

    private static void testLyricsParsing() {
        String trackEvents =
                EmbyLyrics.normalizePayload(
                        "{\"TrackEvents\":[{\"StartPositionTicks\":15000000,\"Text\":\"Line 1<br/>Line 2\"}]}");
        check(
                trackEvents.contains("[00:01.500]Line 1") && trackEvents.contains("[00:01.500]Line 2"),
                "TrackEvents ticks and <br> parsed: " + trackEvents);

        String apiLyrics =
                EmbyLyrics.normalizePayload(
                        "{\"Lyrics\":[{\"Start\":654320000,\"Text\":\"Chorus\"}]}");
        check(apiLyrics.contains("[01:05.432]Chorus"), "Audio Lyrics ticks parsed: " + apiLyrics);

        String srt =
                EmbyLyrics.normalizePayload(
                        "1\n00:00:12,340 --> 00:00:15,000\nHello World\n\n2\n00:01:02,500 --> 00:01:05,000\nNext\n");
        check(
                srt.contains("[00:12.340]Hello World") && srt.contains("[01:02.500]Next"),
                "SRT converted to LRC: " + srt);

        String rawLrc = "\uFEFF[00:10.00]Orig\r\n[00:10.00]翻译\r\n";
        String norm = EmbyLyrics.normalizePayload(rawLrc);
        check(norm.equals("[00:10.00]Orig\n[00:10.00]翻译\n"), "Raw dual-language LRC preserved");
    }

    private static void testPlaybackTracker() {
        EmbyPlaybackTracker tracker = new EmbyPlaybackTracker();
        EmbyModels.Song s1 =
                new EmbyModels.Song("s1", "A", "Art", "Alb", "Art", "alb1", 180_000, "alb1", "t", "ms1", false);
        EmbyModels.Song s2 =
                new EmbyModels.Song("s2", "B", "Art", "Alb", "Art", "alb1", 180_000, "alb1", "t", "ms2", false);
        Object inc1 = new Object();
        Object inc2 = new Object();

        var e0 = tracker.sample(s1, inc1, false, 0, 1000);
        check(e0.isEmpty(), "Paused before start emits nothing");

        var e1 = tracker.sample(s1, inc1, true, 500, 1500);
        check(e1.size() == 1 && e1.getFirst().kind() == EmbyPlaybackTracker.Kind.START, "Start emitted");
        String sid1 = e1.getFirst().playSessionId();

        var e2 = tracker.sample(s1, inc1, true, 5500, 6500);
        check(e2.isEmpty(), "Before 10s interval no progress");

        var e3 = tracker.sample(s1, inc1, true, 11000, 12000);
        check(
                e3.size() == 1
                        && e3.getFirst().kind() == EmbyPlaybackTracker.Kind.PROGRESS
                        && !e3.getFirst().paused()
                        && e3.getFirst().playSessionId().equals(sid1),
                "Periodic progress emitted");

        var e4 = tracker.sample(s1, inc1, false, 11500, 12500);
        check(
                e4.size() == 1
                        && e4.getFirst().kind() == EmbyPlaybackTracker.Kind.PROGRESS
                        && e4.getFirst().paused(),
                "Pause state change reported immediately");

        var e5 = tracker.sample(s2, inc2, true, 0, 13000);
        check(
                e5.size() == 2
                        && e5.get(0).kind() == EmbyPlaybackTracker.Kind.STOPPED
                        && e5.get(0).song().id().equals("s1")
                        && e5.get(1).kind() == EmbyPlaybackTracker.Kind.START
                        && e5.get(1).song().id().equals("s2"),
                "Track switch emits STOPPED for old and START for new");

        var e6 = tracker.flushStop();
        check(e6.size() == 1 && e6.getFirst().kind() == EmbyPlaybackTracker.Kind.STOPPED, "Flush emits STOPPED");
        check(tracker.flushStop().isEmpty(), "Second flush is no-op");
    }

    private static void testEmbyClientAndSubpath() throws Exception {
        try (var server = new MockEmbyServer("/emby");
                var client = new EmbyClient(server.baseUrl(), "dev-01", true)) {
            var auth = client.authenticate("ryan", "secret123".toCharArray());
            check(auth.userId().equals(server.validUserId()), "Authenticated userId");
            check(auth.administrator(), "Authenticated admin policy parsed");
            check(auth.serverVersion().equals("4.10.0.40"), "Server version detected");
            client.refreshLibrary();
            check(server.libraryRefreshCalls.get() == 1, "Library refresh POST received");

            var libs = client.musicLibraries();
            check(libs.size() == 2 && libs.get(0).id().equals("lib-lossless"), "Music libraries filtered");

            var ostAlbums = client.albums("lib-ost", EmbyModels.AlbumSort.DATE_ADDED, 0);
            check(ostAlbums.size() == 1 && ostAlbums.getFirst().name().equals("NieR OST"), "Library-scoped albums");

            var playlists = client.playlists(0);
            check(playlists.size() == 1 && playlists.getFirst().id().equals("pl-1"), "Video playlist excluded");

            var plSongs = client.playlistSongs("pl-1");
            check(plSongs.size() == 2 && plSongs.get(0).favorite(), "Playlist songs parsed");

            var artists = client.artists("", 0);
            check(artists.size() == 2 && artists.getFirst().name().equals("Hikaru Utada"), "Artists loaded");

            var favs = client.favoriteSongs("", 0);
            check(favs.size() == 1 && favs.getFirst().id().equals("s1"), "Favorites loaded");

            var search = client.searchSongs("", "First", 0);
            check(search.size() == 1 && search.getFirst().id().equals("s1"), "Search loaded");

            byte[] cover = client.cover("alb-1", "t-alb1", 1024);
            check(Arrays.equals(cover, server.coverBytes), "Cover art loaded");

            var albumSongs = client.albumSongs("alb-1");
            check(albumSongs.size() == 4, "4 songs in album");

            String lrc1 = client.lyrics(albumSongs.get(0));
            check(lrc1.contains("[00:01.20]Saigo no kiss wa"), "External .lrc stream loaded: " + lrc1);

            String lrc2 = client.lyrics(albumSongs.get(1));
            check(lrc2.contains("[00:01.500]It's automatic"), "Embedded Stream.js TrackEvents loaded: " + lrc2);

            String lrc3 = client.lyrics(albumSongs.get(2));
            check(lrc3.contains("[00:02.000]Distance line 1"), "/Audio/{Id}/Lyrics fallback loaded: " + lrc3);

            String lrc4 = client.lyrics(albumSongs.get(3));
            check(lrc4.isEmpty(), "Song without lyrics returns empty string");

            client.reportPlayingStart(albumSongs.get(0), "ps-1", 0);
            client.reportPlayingProgress(albumSongs.get(0), "ps-1", 10_000, false);
            client.reportPlayingStopped(albumSongs.get(0), "ps-1", 15_000);
            check(server.reports.size() == 3, "All 3 Emby session reports received");
            check(server.reports.get(0).endpoint().equals("/Sessions/Playing"), "Start endpoint");
            check(server.reports.get(1).body().contains("\"PositionTicks\":100000000"), "Ticks precision");
            check(server.reports.get(2).endpoint().equals("/Sessions/Playing/Stopped"), "Stopped endpoint");
        }
    }

    private static void testLoopbackAndCache() throws Exception {
        Path tempDir = Files.createTempDirectory("spw-emby-cache-test");
        try (var server = new MockEmbyServer();
                var client =
                        new EmbyClient(
                                server.baseUrl(),
                                "dev-01",
                                server.validUserId(),
                                "ryan",
                                server.validToken(),
                                true);
                var cache = new AudioCache(tempDir, 1024 * 1024);
                var loopback = new LoopbackServer(client, cache, msg -> {})) {
            String url = loopback.url("s1", "ms-1");
            check(loopback.owns(url), "Loopback owns generated URL");

            HttpURLConnection c1 = (HttpURLConnection) URI.create(url).toURL().openConnection();
            c1.setRequestProperty("Range", "bytes=0-127");
            check(c1.getResponseCode() == 206, "206 partial response");
            byte[] part = c1.getInputStream().readAllBytes();
            check(part.length == 128 && part[0] == server.audioBytes[0], "Range payload matches");
            c1.disconnect();
            check(cache.size() == 128, "Cached segment recorded");

            // Reject CORS browser scripts with Origin header (use raw Socket because HttpURLConnection strips Origin)
            URI loopbackUri = URI.create(url);
            try (Socket rawSocket = new Socket("127.0.0.1", loopbackUri.getPort())) {
                String req =
                        "GET "
                                + loopbackUri.getRawPath()
                                + " HTTP/1.1\r\nHost: 127.0.0.1\r\nOrigin: https://evil.example\r\n\r\n";
                rawSocket.getOutputStream().write(req.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
                rawSocket.getOutputStream().flush();
                String statusLine =
                        new BufferedReader(
                                        new InputStreamReader(
                                                rawSocket.getInputStream(),
                                                java.nio.charset.StandardCharsets.ISO_8859_1))
                                .readLine();
                check(statusLine != null && statusLine.contains("403"), "Origin rejected: " + statusLine);
            }

            // Reject upstream JSON error masquerading as audio
            server.failAudioWithJson = true;
            String url2 = loopback.url("s2", "ms-2");
            HttpURLConnection bad = (HttpURLConnection) URI.create(url2).toURL().openConnection();
            check(bad.getResponseCode() == 502, "JSON masquerading as audio rejected with 502");
            bad.disconnect();
        } finally {
            try (var files = Files.walk(tempDir)) {
                files.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            }
        }
    }

    private static void testExtensionLyricsCollaboration() throws Exception {
        Path tempDir = Files.createTempDirectory("spw-emby-ext-test");
        HostAdapter stubHost =
                new HostAdapter() {
                    @Override
                    public void check() {}

                    @Override
                    public void play(
                            List<EmbyModels.Song> songs,
                            int index,
                            String identity,
                            LoopbackServer server) {}

                    @Override
                    public void detach() {}

                    @Override
                    public void close() {}
                };
        try (var server = new MockEmbyServer();
                var session = new AppSession(stubHost, tempDir)) {
            CountDownLatch loggedIn = new CountDownLatch(1);
            session.login(
                    server.baseUrl(),
                    "ryan",
                    "secret123".toCharArray(),
                    "dev-ext",
                    true,
                    auth -> loggedIn.countDown(),
                    err -> {
                        throw new AssertionError("Login failed: " + err);
                    });
            check(loggedIn.await(5, TimeUnit.SECONDS), "Session login completed");

            CountDownLatch fetched = new CountDownLatch(1);
            List<EmbyModels.Song> songs = new ArrayList<>();
            session.request(
                    c -> c.albumSongs("alb-1"),
                    list -> {
                        songs.addAll(list);
                        fetched.countDown();
                    },
                    err -> {
                        throw new AssertionError(err);
                    });
            check(fetched.await(5, TimeUnit.SECONDS), "Songs loaded");

            CountDownLatch played = new CountDownLatch(1);
            String expectedSubmit = I18n.current().statusQueueSubmitted(songs.size());
            session.play(
                    songs,
                    0,
                    status -> {
                        if (status.equals(expectedSubmit)) played.countDown();
                    });
            check(played.await(5, TimeUnit.SECONDS), "Queue submitted");

            // Non-Emby local file must return null immediately
            check(
                    session.loadLyricsForExtension("C:\\Music\\local.flac") == null,
                    "Local tracks untouched by Emby extension");

            // Inspect queue URLs via reflection on session for deterministic lookup
            var field = AppSession.class.getDeclaredField("queueSongs");
            field.setAccessible(true);
            @SuppressWarnings("unchecked")
            Map<String, EmbyModels.Song> queue = (Map<String, EmbyModels.Song>) field.get(session);
            String s1Url = null, s4Url = null;
            for (var e : queue.entrySet()) {
                if (e.getValue().id().equals("s1")) s1Url = e.getKey();
                if (e.getValue().id().equals("s4")) s4Url = e.getKey();
            }
            check(s1Url != null && s4Url != null, "Queue URLs registered");
            String extLyrics1 = session.loadLyricsForExtension(s1Url);
            check(
                    extLyrics1 != null && extLyrics1.contains("Saigo no kiss wa"),
                    "Extension returns Emby LRC");
            String extLyrics4 = session.loadLyricsForExtension(s4Url);
            check(
                    extLyrics4 == null,
                    "Extension returns null when Emby has no lyrics so other SPW lyrics plugins take over");

            // Disabling Emby lyrics toggle delegates 100% to SPW / third-party lyrics plugins
            session.syncStore().snapshot().enableEmbyLyrics = false;
            session.clearLyricsCache();
            check(
                    session.loadLyricsForExtension(s1Url) == null,
                    "Extension returns null when enableEmbyLyrics is false");
            session.syncStore().snapshot().enableEmbyLyrics = true;

            // Cover resolution by SPW trackId (used by WorkshopLibraryCoverBridge for SPW-island / spw-folia)
            String s1TrackId = EmbyUri.trackId(
                    EmbyClient.hash(
                            EmbyClient.normalize(server.baseUrl(), true).toASCIIString()
                                    + "\n"
                                    + server.validUserId()),
                    "s1");
            byte[] coverById = session.resolveArtworkBytesForTrackId(s1TrackId);
            check(
                    coverById != null && Arrays.equals(coverById, server.coverBytes),
                    "resolveArtworkBytesForTrackId returns cover for queued Emby song");

            // Admin library refresh must be rejected when enableAdminActions is false (default)
            CountDownLatch denied = new CountDownLatch(1);
            session.refreshEmbyLibrary(
                    msg -> {
                        throw new AssertionError("Should reject admin refresh when toggle is OFF");
                    },
                    err -> denied.countDown());
            check(denied.await(5, TimeUnit.SECONDS), "Admin refresh blocked when toggle is OFF");
            check(server.libraryRefreshCalls.get() == 0, "No server refresh call when toggle is OFF");

            // Admin library refresh succeeds when explicitly enabled by admin user
            session.syncStore().snapshot().enableAdminActions = true;
            CountDownLatch refreshed = new CountDownLatch(1);
            session.refreshEmbyLibrary(
                    msg -> refreshed.countDown(),
                    err -> {
                        throw new AssertionError("Admin refresh failed: " + err);
                    });
            check(refreshed.await(5, TimeUnit.SECONDS), "Admin refresh succeeded when enabled");
            check(server.libraryRefreshCalls.get() == 1, "Server refresh call recorded");
        } finally {
            try (var files = Files.walk(tempDir)) {
                files.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            }
        }
    }

    private static void expectThrows(Runnable r) {
        try {
            r.run();
            throw new AssertionError("Expected exception");
        } catch (IllegalArgumentException expected) {
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError("FAILED: " + message);
    }
}
