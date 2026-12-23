package io.github.ryanrrt.spw.emby;

import io.github.ryanrrt.spw.emby.credentials.CredentialStore;
import io.github.ryanrrt.spw.emby.credentials.WindowsProtector;
import io.github.ryanrrt.spw.emby.host.HostAdapter;
import io.github.ryanrrt.spw.emby.model.EmbyModels;
import io.github.ryanrrt.spw.emby.stream.LoopbackServer;
import io.github.ryanrrt.spw.emby.ui.NativeState;
import java.nio.file.*;
import java.util.*;

/** 验证 NativeState 的登录、会话恢复、多音乐库切换、歌单/收藏/搜索浏览与登出清理。 */
public final class NativeStateTest {
    private static final class FakeProtector extends WindowsProtector {
        @Override
        public byte[] protect(byte[] input) {
            byte[] out = input.clone();
            for (int i = 0; i < out.length; i++) out[i] ^= 0x5A;
            return out;
        }

        @Override
        public byte[] unprotect(byte[] input) {
            return protect(input);
        }
    }

    private static HostAdapter stubHost() {
        return new HostAdapter() {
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
    }

    public static void main(String[] args) throws Exception {
        Path tempDir = Files.createTempDirectory("spw-emby-state-test");
        Path cacheDir = tempDir.resolve("cache");
        Path credDir = tempDir.resolve("creds");
        try (var server = new MockEmbyServer("/emby");
                var session = new AppSession(stubHost(), cacheDir)) {
            CredentialStore store = new CredentialStore(credDir, new FakeProtector());
            try (var state = new NativeState(session, store)) {
                waitUntil(() -> !state.getRestoring(), "Initial restore settled");
                state.setAddress(server.baseUrl());
                state.setUsername("ryan");
                state.setPassword("secret123");
                state.setAllowHttp(true);
                state.login();
                waitUntil(
                        () ->
                                state.getConnected()
                                        && !state.getBusy()
                                        && state.getCollections().size() == 1,
                        "Connected and loaded albums");
                waitUntil(() -> state.getLibraries().size() == 3, "Music libraries loaded (ALL + 2)");

                state.selectLibrary(state.getLibraries().get(2));
                waitUntil(
                        () ->
                                !state.getBusy()
                                        && state.getCollections().size() == 1
                                        && state.getCollections().getFirst().name().equals("NieR OST"),
                        "Switched to OST library");

                state.browse("playlists", false);
                waitUntil(
                        () ->
                                !state.getBusy()
                                        && state.getCollections().size() == 1
                                        && state.getCollections().getFirst().id().equals("pl-1"),
                        "Playlists loaded");

                state.open(state.getCollections().getFirst());
                waitUntil(() -> !state.getBusy() && state.getSongs().size() == 2, "Playlist songs loaded");

                state.browse("favorites", false);
                waitUntil(() -> !state.getBusy() && state.getSongs().size() == 1, "Favorite songs loaded");

                state.setQuery("First");
                state.search(false);
                waitUntil(() -> !state.getBusy() && state.getSongs().size() == 1, "Search songs loaded");

                waitUntil(() -> store.load().isPresent(), "Encrypted session token persisted");
            }

            // Re-open NativeState and verify auto-restore with saved token (no password needed!)
            try (var session2 = new AppSession(stubHost(), cacheDir);
                    var restored = new NativeState(session2, store)) {
                waitUntil(() -> restored.getConnected() && !restored.getBusy(), "Session auto-restored");
                check(restored.getUsername().equals("ryan"), "Restored username");
                restored.logout();
                waitUntil(() -> !restored.getConnected() && store.load().isEmpty(), "Logged out and cleared");
            }
            System.out.println("PASS NativeStateTest (login, libraries, browse, auto-restore, logout)");
        } finally {
            try (var files = Files.walk(tempDir)) {
                files.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            }
        }
    }

    @FunctionalInterface
    private interface Check {
        boolean ok() throws Exception;
    }

    private static void waitUntil(Check condition, String label) throws Exception {
        long deadline = System.nanoTime() + 6_000_000_000L;
        while (System.nanoTime() < deadline) {
            if (condition.ok()) return;
            Thread.sleep(25);
        }
        throw new AssertionError("Timeout waiting for: " + label);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError("FAILED: " + message);
    }
}
