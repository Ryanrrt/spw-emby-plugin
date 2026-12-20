package io.github.ryanrrt.spw.emby.stream;

import io.github.ryanrrt.spw.emby.net.EmbyClient;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

/**
 * 持久化封面与艺术家头图磁盘缓存，带并发去重与容量上限，
 * 供 SPW 原生曲库（TagParser Hook）与播放页复用。
 */
public final class ArtworkCache {
    public static final long DEFAULT_CAPACITY = 256L * 1024 * 1024;
    public static final int MAX_IMAGE_BYTES = 4 * 1024 * 1024;

    @FunctionalInterface
    public interface Loader {
        byte[] load() throws IOException;
    }

    private final Path root;
    private final long capacity;
    private final ConcurrentHashMap<String, CompletableFuture<byte[]>> inflight =
            new ConcurrentHashMap<>();
    private final Map<String, byte[]> memCache =
            Collections.synchronizedMap(
                    new LinkedHashMap<>(64, 0.75f, true) {
                        @Override
                        protected boolean removeEldestEntry(Map.Entry<String, byte[]> eldest) {
                            return size() > 64;
                        }
                    });
    private final Object diskLock = new Object();

    public ArtworkCache(Path root, long capacity) throws IOException {
        this.root = root;
        this.capacity = capacity;
        Files.createDirectories(root);
    }

    public static String cacheKey(String serverIdentity, String itemId, String tag, int maxWidth) {
        return EmbyClient.hash(
                serverIdentity
                        + "\n"
                        + itemId
                        + "\n"
                        + (tag == null ? "" : tag)
                        + "\n"
                        + maxWidth);
    }

    public byte[] getOrLoad(String key, Loader loader) {
        byte[] mem = memCache.get(key);
        if (mem != null) return mem;
        byte[] disk = readDisk(key);
        if (disk != null) {
            memCache.put(key, disk);
            return disk;
        }
        CompletableFuture<byte[]> created = new CompletableFuture<>();
        CompletableFuture<byte[]> existing = inflight.putIfAbsent(key, created);
        if (existing != null) {
            try {
                return existing.get(15, TimeUnit.SECONDS);
            } catch (Exception e) {
                return null;
            }
        }
        try {
            byte[] bytes = loader.load();
            if (bytes != null && bytes.length > 0 && bytes.length <= MAX_IMAGE_BYTES) {
                writeDisk(key, bytes);
                memCache.put(key, bytes);
            }
            created.complete(bytes);
            return bytes;
        } catch (Exception e) {
            created.complete(null);
            return null;
        } finally {
            inflight.remove(key, created);
        }
    }

    private byte[] readDisk(String key) {
        Path file = root.resolve(key + ".img");
        if (!Files.isRegularFile(file)) return null;
        try {
            byte[] bytes = Files.readAllBytes(file);
            if (bytes.length == 0 || bytes.length > MAX_IMAGE_BYTES) return null;
            return bytes;
        } catch (IOException e) {
            return null;
        }
    }

    private void writeDisk(String key, byte[] bytes) {
        synchronized (diskLock) {
            try {
                Files.createDirectories(root);
                Path tmp = root.resolve(key + ".tmp");
                Path dst = root.resolve(key + ".img");
                Files.write(tmp, bytes);
                Files.move(
                        tmp,
                        dst,
                        StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
                evictIfNeeded();
            } catch (IOException ignored) {
            }
        }
    }

    private void evictIfNeeded() throws IOException {
        List<Path> files = new ArrayList<>();
        long total = 0;
        try (var stream = Files.list(root)) {
            for (Path p : stream.toList()) {
                if (p.getFileName().toString().endsWith(".img") && Files.isRegularFile(p)) {
                    files.add(p);
                    total += Files.size(p);
                }
            }
        }
        if (total <= capacity) return;
        files.sort(
                Comparator.comparingLong(
                        p -> {
                            try {
                                return Files.getLastModifiedTime(p).toMillis();
                            } catch (IOException e) {
                                return 0L;
                            }
                        }));
        for (Path p : files) {
            if (total <= capacity) break;
            try {
                long sz = Files.size(p);
                if (Files.deleteIfExists(p)) total -= sz;
            } catch (IOException ignored) {
            }
        }
    }

    public long capacityBytes() {
        return capacity;
    }

    public long sizeBytes() {
        synchronized (diskLock) {
            if (!Files.isDirectory(root)) return 0L;
            long total = 0L;
            try (var stream = Files.list(root)) {
                for (Path p : stream.toList()) {
                    if (p.getFileName().toString().endsWith(".img") && Files.isRegularFile(p)) {
                        try {
                            total += Files.size(p);
                        } catch (IOException ignored) {
                        }
                    }
                }
            } catch (IOException ignored) {
                return 0L;
            }
            return total;
        }
    }

    public void clear() throws IOException {
        memCache.clear();
        synchronized (diskLock) {
            if (!Files.isDirectory(root)) return;
            try (var stream = Files.list(root)) {
                for (Path p : stream.toList()) {
                    String name = p.getFileName().toString();
                    if (name.endsWith(".img") || name.endsWith(".tmp")) Files.deleteIfExists(p);
                }
            }
        }
    }
}
