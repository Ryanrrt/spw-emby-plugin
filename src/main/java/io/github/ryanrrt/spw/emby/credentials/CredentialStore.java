package io.github.ryanrrt.spw.emby.credentials;

import io.github.ryanrrt.spw.emby.net.Json;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Emby 会话令牌整体使用 Windows DPAPI 加密；同目录原子替换，不保存明文密码。 */
public final class CredentialStore {
    private static final int VERSION = 1;
    private static final int MAX_SIZE = 1_000_000;
    private final Path directory;
    private final Path file;
    private final WindowsProtector protector;

    public CredentialStore(Path directory) {
        this(directory, new WindowsProtector());
    }

    public CredentialStore(Path directory, WindowsProtector protector) {
        this.directory = Objects.requireNonNull(directory).toAbsolutePath().normalize();
        this.file = this.directory.resolve("emby-credentials.json");
        this.protector = Objects.requireNonNull(protector);
    }

    public synchronized void save(
            String address,
            String username,
            String userId,
            String deviceId,
            char[] accessToken,
            boolean allowHttp)
            throws IOException {
        Objects.requireNonNull(address);
        Objects.requireNonNull(username);
        Objects.requireNonNull(userId);
        Objects.requireNonNull(deviceId);
        Objects.requireNonNull(accessToken);
        if (accessToken.length == 0
                || accessToken.length > 100_000
                || address.length() > 100_000
                || username.length() > 100_000
                || userId.length() > 100_000
                || deviceId.length() > 100_000)
            throw new IOException("Credential payload invalid or too large");

        byte[] plain;
        try (var buffer = new ByteArrayOutputStream();
                var out = new DataOutputStream(buffer)) {
            out.writeInt(VERSION);
            out.writeUTF(address);
            out.writeUTF(username);
            out.writeUTF(userId);
            out.writeUTF(deviceId);
            out.writeBoolean(allowHttp);
            out.writeInt(accessToken.length);
            for (char c : accessToken) out.writeChar(c);
            plain = buffer.toByteArray();
        }
        byte[] encrypted;
        try {
            encrypted = protector.protect(plain);
        } finally {
            Arrays.fill(plain, (byte) 0);
        }
        Map<String, Object> doc = new LinkedHashMap<>();
        doc.put("version", VERSION);
        doc.put("address", address);
        doc.put("username", username);
        doc.put("userId", userId);
        doc.put("deviceId", deviceId);
        doc.put("allowHttp", allowHttp);
        doc.put("ciphertext", Base64.getEncoder().encodeToString(encrypted));
        byte[] bytes = Json.stringifyObject(doc).getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_SIZE) throw new IOException("Credential file too large");
        Files.createDirectories(directory);
        Path temporary = Files.createTempFile(directory, "emby-credentials-", ".tmp");
        try {
            Files.write(temporary, bytes);
            Files.move(
                    temporary,
                    file,
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    public synchronized Optional<SavedLogin> load() throws IOException {
        if (!Files.exists(file)) return Optional.empty();
        byte[] plain = null;
        try (InputStream stream = Files.newInputStream(file)) {
            byte[] bytes = stream.readNBytes(MAX_SIZE + 1);
            if (bytes.length > MAX_SIZE) throw new IOException("Credential file too large");
            Object value = Json.parse(new String(bytes, StandardCharsets.UTF_8));
            if (!(value instanceof Map<?, ?> map)
                    || !new java.math.BigDecimal(VERSION).equals(map.get("version")))
                throw new IOException("Unsupported credential format");
            plain = protector.unprotect(Base64.getDecoder().decode((String) map.get("ciphertext")));
            if (plain.length > MAX_SIZE) throw new IOException("Credential payload too large");
            try (var in = new DataInputStream(new ByteArrayInputStream(plain))) {
                if (in.readInt() != VERSION) throw new IOException("Unsupported credential payload");
                String address = in.readUTF();
                String username = in.readUTF();
                String userId = in.readUTF();
                String deviceId = in.readUTF();
                boolean allowHttp = in.readBoolean();
                int length = in.readInt();
                if (length <= 0 || length > 100_000 || length * 2 != in.available())
                    throw new IOException("Invalid credential payload");
                if (!address.equals(map.get("address"))
                        || !username.equals(map.get("username"))
                        || !userId.equals(map.get("userId"))
                        || !deviceId.equals(map.get("deviceId"))
                        || !Boolean.valueOf(allowHttp).equals(map.get("allowHttp")))
                    throw new IOException("Credential metadata mismatch");
                char[] token = new char[length];
                for (int i = 0; i < length; i++) token[i] = in.readChar();
                return Optional.of(
                        new SavedLogin(address, username, userId, deviceId, token, allowHttp));
            }
        } catch (RuntimeException e) {
            throw new IOException("Invalid credential file");
        } finally {
            if (plain != null) Arrays.fill(plain, (byte) 0);
        }
    }

    public synchronized void clear() throws IOException {
        Files.deleteIfExists(file);
    }

    public static final class SavedLogin implements AutoCloseable {
        private final String address, username, userId, deviceId;
        private final char[] accessToken;
        private final boolean allowHttp;

        private SavedLogin(
                String address,
                String username,
                String userId,
                String deviceId,
                char[] accessToken,
                boolean allowHttp) {
            this.address = address;
            this.username = username;
            this.userId = userId;
            this.deviceId = deviceId;
            this.accessToken = accessToken;
            this.allowHttp = allowHttp;
        }

        public String address() {
            return address;
        }

        public String username() {
            return username;
        }

        public String userId() {
            return userId;
        }

        public String deviceId() {
            return deviceId;
        }

        public synchronized String accessTokenString() {
            return new String(accessToken);
        }

        public synchronized char[] accessToken() {
            return accessToken.clone();
        }

        public boolean allowHttp() {
            return allowHttp;
        }

        @Override
        public synchronized void close() {
            Arrays.fill(accessToken, '\0');
        }
    }
}
