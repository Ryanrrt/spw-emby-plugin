package io.github.ryanrrt.spw.emby.credentials;

import java.nio.file.*;
import java.util.*;

/** 使用真实 Windows DPAPI（由宿主 JNA 提供）验证 Emby 会话令牌加密与原子读写。 */
public final class CredentialStoreTest {
    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("spw-emby-cred-test");
        try {
            CredentialStore store = new CredentialStore(dir);
            check(store.load().isEmpty(), "Empty store initially");
            store.save(
                    "https://emby.example.com/emby/",
                    "ryan",
                    "user-1",
                    "dev-1",
                    "secret-access-token".toCharArray(),
                    false);
            String raw = Files.readString(dir.resolve("emby-credentials.json"));
            check(!raw.contains("secret-access-token"), "Ciphertext must not expose token");
            try (var loaded = store.load().orElseThrow()) {
                check(loaded.address().equals("https://emby.example.com/emby/"), "Address match");
                check(loaded.username().equals("ryan"), "Username match");
                check(loaded.userId().equals("user-1"), "UserId match");
                check(loaded.deviceId().equals("dev-1"), "DeviceId match");
                check(loaded.accessTokenString().equals("secret-access-token"), "Token round-trip");
                check(!loaded.allowHttp(), "allowHttp match");
            }
            store.clear();
            check(store.load().isEmpty(), "Store cleared");
            System.out.println("PASS CredentialStoreTest (real Windows DPAPI)");
        } finally {
            try (var files = Files.walk(dir)) {
                files.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            }
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError("FAILED: " + message);
    }
}
