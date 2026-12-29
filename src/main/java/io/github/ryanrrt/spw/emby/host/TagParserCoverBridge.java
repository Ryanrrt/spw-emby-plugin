package io.github.ryanrrt.spw.emby.host;

import io.github.ryanrrt.spw.emby.net.EmbyClient;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.reflect.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.function.Function;

/**
 * 为第三方 SPW 插件（SPW-island 灵动岛、spw-folia 及所有调用 {@code WorkshopApi.library.getCoverById} 的插件）
 * 提供原生 Emby 封面支持：
 * - 不包装 {@code WorkshopApi.instance}，不修改调用栈归属，100% 保留 SPW 原生 {@code library-read} 权限校验；
 * - 仅在 SPW 校验完真实调用方权限并进入 {@code getCoverById} 协程后，将 Emby 封面字节封装为极简标准
 *   ID3v2.3 APIC MP3 容器文件，由 SPW 原生 {@code TagParser.readImageToByteArray}（支持 Nebula / JAudioTagger）
 *   直接解出原样封面字节，完全不依赖任何 TagParser 私有字段；
 * - 本地曲目与 {@code getTrackById / getAllTracks / getTracks} 完全直通零干扰。
 */
public final class TagParserCoverBridge implements AutoCloseable {
    private static final int BRIDGE_FILE_MAX = 32;

    private static final class Bindings {
        final Class<?> tagParserType, vriType, trackType, replayGainType, function2Type;
        final Object tagParserInstance;
        final Method readImageToByteArray;
        final Constructor<?> trackCtor, replayGainCtor;
        final List<String> trackParamNames;

        Bindings(ClassLoader loader) throws Exception {
            tagParserType = Class.forName("com.xuncorp.voxzen.tag.TagParser", false, loader);
            vriType = Class.forName("com.xuncorp.spc.v.Vri", false, loader);
            trackType = Class.forName("com.xuncorp.voxzen.data.entity.Track", false, loader);
            replayGainType =
                    Class.forName("com.xuncorp.voxzen.data.entity.ReplayGain", false, loader);
            function2Type = Class.forName("kotlin.jvm.functions.Function2", false, loader);
            HostReflection r = new HostReflection(loader, tagParserType);

            readImageToByteArray = tagParserType.getMethod("readImageToByteArray", vriType);
            readImageToByteArray.setAccessible(true);

            Field instanceField = tagParserType.getField("INSTANCE");
            instanceField.setAccessible(true);
            tagParserInstance = instanceField.get(null);

            replayGainCtor = replayGainType.getConstructor();
            replayGainCtor.setAccessible(true);

            trackCtor =
                    Arrays.stream(trackType.getDeclaredConstructors())
                            .filter(
                                    c ->
                                            !c.isSynthetic()
                                                    && c.getParameterCount() >= 20
                                                    && c.getParameterTypes()[0] == String.class)
                            .max(Comparator.comparingInt(Constructor::getParameterCount))
                            .orElseThrow(
                                    () ->
                                            new ReflectiveOperationException(
                                                    "Track primary constructor not found"));
            trackCtor.setAccessible(true);
            trackParamNames =
                    r.constructorParameterNames(trackType, trackCtor.getParameterCount());
        }

        Object buildSyntheticTrack(String id, String validLocalPath) throws Exception {
            Class<?>[] types = trackCtor.getParameterTypes();
            Object[] args = new Object[types.length];
            for (int i = 0; i < types.length; i++) {
                String name = i < trackParamNames.size() ? trackParamNames.get(i) : "";
                Class<?> t = types[i];
                if ("id".equals(name)) {
                    args[i] = id;
                } else if ("path".equals(name)) {
                    args[i] = validLocalPath;
                } else if (t == String.class) {
                    args[i] = "";
                } else if (t == boolean.class) {
                    args[i] = Boolean.FALSE;
                } else if (t == int.class) {
                    args[i] = 0;
                } else if (t == long.class) {
                    args[i] = 0L;
                } else if (t == float.class) {
                    args[i] = 0f;
                } else if (t == replayGainType) {
                    args[i] = replayGainCtor.newInstance();
                } else {
                    args[i] = null;
                }
            }
            return trackCtor.newInstance(args);
        }

        Object vriFromPath(String localPath) throws Exception {
            for (Field f : vriType.getDeclaredFields()) {
                if (!Modifier.isStatic(f.getModifiers())) continue;
                Class<?> companionType = f.getType();
                for (Method m : companionType.getDeclaredMethods()) {
                    if (Modifier.isStatic(m.getModifiers())
                            && m.getParameterCount() == 1
                            && m.getParameterTypes()[0] == String.class
                            && m.getReturnType() == vriType) {
                        m.setAccessible(true);
                        Object candidate = m.invoke(null, localPath);
                        if (candidate != null) return candidate;
                    }
                }
            }
            throw new ReflectiveOperationException("Vri factory missing");
        }
    }

    private static final class LibraryHookBinding {
        final Field trackLoaderField;
        final Class<?> coverContinuationType;

        LibraryHookBinding(ClassLoader loader, Class<?> libraryImplClass, Class<?> function2Type)
                throws Exception {
            trackLoaderField =
                    HostReflection.uniqueField(
                            libraryImplClass,
                            f ->
                                    !Modifier.isStatic(f.getModifiers())
                                            && f.getType() == function2Type
                                            && f.getGenericType()
                                                    .getTypeName()
                                                    .contains("com.xuncorp.voxzen.data.entity.Track"),
                            "WorkshopApi.Library trackLoader Function2");
            Method getCoverById = libraryImplClass.getMethod("getCoverById", String.class);
            HostReflection r = new HostReflection(loader, libraryImplClass);
            ClassFile cf = r.classFile(libraryImplClass);
            Class<?> cont = null;
            for (ClassFile.Instruction ins : cf.method(getCoverById).instructions()) {
                if (ins.opcode() == 183
                        && ins.member() != null
                        && "<init>".equals(ins.member().name())) {
                    cont = Class.forName(ins.member().owner().replace('/', '.'), false, loader);
                    break;
                }
            }
            if (cont == null) {
                throw new ReflectiveOperationException(
                        "Cannot locate getCoverById continuation class");
            }
            coverContinuationType = cont;
        }
    }

    private final ClassLoader loader;
    private final Path bridgeDir;
    private volatile Function<String, byte[]> coverByTrackId;
    private final Object fileLock = new Object();
    private final LinkedHashMap<String, Path> activeFiles = new LinkedHashMap<>(32, 0.75f, true);
    private Bindings bindings;
    private Object libraryInstance;
    private Field trackLoaderField;
    private Object originalTrackLoader;
    private Object installedTrackLoader;

    public TagParserCoverBridge(
            ClassLoader loader, Path stateDir, Function<String, byte[]> coverByTrackId) {
        this.loader = loader;
        this.bridgeDir = stateDir.toAbsolutePath().normalize().resolve("cover-bridge");
        this.coverByTrackId = coverByTrackId;
    }

    /** 构造极简标准 ID3v2.3 APIC MP3 容器（ID3v2 头 + APIC 封面帧 + 1 帧静音 MPEG1 Layer3），供原生 TagParser 无损提取封面字节。 */
    static byte[] buildId3ApicContainer(byte[] imageBytes) {
        String mime = detectMimeType(imageBytes);
        byte[] mimeBytes = mime.getBytes(StandardCharsets.US_ASCII);
        // APIC 帧负载：[encoding=0][mime\0][picType=3 (Front Cover)][desc\0][imageBytes]
        int apicPayloadSize = 1 + mimeBytes.length + 1 + 1 + 1 + imageBytes.length;
        int tagSize = 10 + apicPayloadSize;
        if (tagSize > 0x0FFFFFFF) {
            throw new IllegalArgumentException("Cover image exceeds ID3v2 syncsafe size limit");
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream(10 + tagSize + 417);
        // ID3v2.3.0 header
        out.write('I');
        out.write('D');
        out.write('3');
        out.write(3);
        out.write(0);
        out.write(0);
        out.write((tagSize >>> 21) & 0x7F);
        out.write((tagSize >>> 14) & 0x7F);
        out.write((tagSize >>> 7) & 0x7F);
        out.write(tagSize & 0x7F);
        // APIC frame header (ID3v2.3 uses big-endian 32-bit size)
        out.write('A');
        out.write('P');
        out.write('I');
        out.write('C');
        out.write((apicPayloadSize >>> 24) & 0xFF);
        out.write((apicPayloadSize >>> 16) & 0xFF);
        out.write((apicPayloadSize >>> 8) & 0xFF);
        out.write(apicPayloadSize & 0xFF);
        out.write(0);
        out.write(0);
        // APIC payload
        out.write(0); // ISO-8859-1
        out.write(mimeBytes, 0, mimeBytes.length);
        out.write(0);
        out.write(3); // Front cover
        out.write(0); // Empty description
        out.write(imageBytes, 0, imageBytes.length);
        // Minimal valid MPEG1 Layer3 128kbps 44.1kHz silent frame (417 bytes)
        byte[] silentFrame = new byte[417];
        silentFrame[0] = (byte) 0xFF;
        silentFrame[1] = (byte) 0xFB;
        silentFrame[2] = (byte) 0x90;
        silentFrame[3] = 0x00;
        out.write(silentFrame, 0, silentFrame.length);
        return out.toByteArray();
    }

    private static String detectMimeType(byte[] data) {
        if (data.length >= 4
                && (data[0] & 0xFF) == 0x89
                && data[1] == 0x50
                && data[2] == 0x4E
                && data[3] == 0x47) {
            return "image/png";
        }
        if (data.length >= 12
                && data[0] == 'R'
                && data[1] == 'I'
                && data[2] == 'F'
                && data[3] == 'F'
                && data[8] == 'W'
                && data[9] == 'E'
                && data[10] == 'B'
                && data[11] == 'P') {
            return "image/webp";
        }
        if (data.length >= 4
                && data[0] == 'G'
                && data[1] == 'I'
                && data[2] == 'F'
                && data[3] == '8') {
            return "image/gif";
        }
        return "image/jpeg";
    }

    /**
     * 离线实机 ABI 校验：
     * 1. 用标准 ID3v2.3 APIC 极简 MP3 容器真实调用 SPW 原生 TagParser.INSTANCE.readImageToByteArray(Vri)，
     *    断言原样返回封面字节（同时兼容 SPW 1.21 Nebula 与 SPW 1.20 JAudioTagger）；
     * 2. 验证合成 Track 构造签名。
     */
    public static void verify(ClassLoader loader) throws Exception {
        Bindings b = new Bindings(loader);
        byte[] expected =
                new byte[] {
                    (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00, 0x00, 0x0D
                };
        Path tempFile = Files.createTempFile("spw-emby-cover-verify-", ".mp3").toAbsolutePath().normalize();
        try {
            Files.write(tempFile, buildId3ApicContainer(expected));
            Object syntheticTrack = b.buildSyntheticTrack("spw-emby-verify", tempFile.toString());
            if (syntheticTrack == null) {
                throw new IllegalStateException("Synthetic Track construction failed");
            }
            Object sampleVri = b.vriFromPath(tempFile.toString());
            byte[] actual = (byte[]) b.readImageToByteArray.invoke(b.tagParserInstance, sampleVri);
            if (!Arrays.equals(expected, actual)) {
                throw new IllegalStateException(
                        "TagParser.readImageToByteArray did not return embedded Emby cover bytes");
            }
        } finally {
            try {
                Files.deleteIfExists(tempFile);
            } catch (IOException ignored) {
            }
        }
    }

    public synchronized void install() throws Exception {
        if (installedTrackLoader != null) return;
        Bindings b = new Bindings(loader);
        Class<?> workshopApi =
                Class.forName("com.xuncorp.spw.workshop.api.WorkshopApi", false, loader);
        Object lib = workshopApi.getMethod("library").invoke(null);
        if (lib == null) throw new IllegalStateException("WorkshopApi.library() returned null");

        LibraryHookBinding hook = new LibraryHookBinding(loader, lib.getClass(), b.function2Type);
        Object origLoader = hook.trackLoaderField.get(lib);
        Method fn2Invoke = b.function2Type.getMethod("invoke", Object.class, Object.class);
        fn2Invoke.setAccessible(true);

        cleanupBridgeDirectory();

        Object wrappedLoader =
                Proxy.newProxyInstance(
                        b.function2Type.getClassLoader(),
                        new Class<?>[] {b.function2Type},
                        (proxy, method, args) -> {
                            if (method.getDeclaringClass() == Object.class) {
                                return switch (method.getName()) {
                                    case "equals" -> proxy == args[0];
                                    case "hashCode" -> System.identityHashCode(proxy);
                                    default -> "spw-emby-library-cover-loader";
                                };
                            }
                            if ("invoke".equals(method.getName())
                                    && args != null
                                    && args.length == 2
                                    && args[0] instanceof String trackId
                                    && hook.coverContinuationType.isInstance(args[1])) {
                                Object synthetic = tryBuildCoverTrack(b, trackId);
                                if (synthetic != null) return synthetic;
                            }
                            return method.invoke(origLoader, args);
                        });

        hook.trackLoaderField.set(lib, wrappedLoader);
        this.bindings = b;
        this.libraryInstance = lib;
        this.trackLoaderField = hook.trackLoaderField;
        this.originalTrackLoader = origLoader;
        this.installedTrackLoader = wrappedLoader;
        System.out.println(
                "[SPW Emby] Native WorkshopApi.library cover bridge installed (ID3v2 APIC)");
    }

    private Object tryBuildCoverTrack(Bindings b, String trackId) {
        try {
            Function<String, byte[]> current = coverByTrackId;
            if (current == null || trackId == null || trackId.isBlank()) return null;
            byte[] coverBytes = current.apply(trackId);
            if (coverBytes == null || coverBytes.length == 0) return null;
            Path containerFile = ensureCoverContainerFile(trackId, coverBytes);
            return b.buildSyntheticTrack(trackId, containerFile.toString());
        } catch (Throwable e) {
            System.err.println(
                    "[SPW Emby] Library cover bridge failed: " + e.getClass().getSimpleName());
            return null;
        }
    }

    private Path ensureCoverContainerFile(String trackId, byte[] coverBytes) throws IOException {
        String key =
                EmbyClient.hash(trackId)
                        + "-"
                        + Integer.toHexString(Arrays.hashCode(coverBytes))
                        + "-"
                        + coverBytes.length;
        synchronized (fileLock) {
            Path existing = activeFiles.get(key);
            if (existing != null && Files.isRegularFile(existing)) {
                return existing;
            }
            Files.createDirectories(bridgeDir);
            Path target = bridgeDir.resolve(key + ".mp3");
            if (!Files.isRegularFile(target)) {
                Path tmp = bridgeDir.resolve(key + ".tmp");
                Files.write(tmp, buildId3ApicContainer(coverBytes));
                try {
                    Files.move(
                            tmp,
                            target,
                            StandardCopyOption.REPLACE_EXISTING,
                            StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException ignored) {
                    Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
                }
            }
            activeFiles.put(key, target);
            while (activeFiles.size() > BRIDGE_FILE_MAX) {
                Iterator<Map.Entry<String, Path>> it = activeFiles.entrySet().iterator();
                if (!it.hasNext()) break;
                Path evicted = it.next().getValue();
                it.remove();
                try {
                    Files.deleteIfExists(evicted);
                } catch (IOException ignored) {
                }
            }
            return target;
        }
    }

    private void cleanupBridgeDirectory() {
        synchronized (fileLock) {
            activeFiles.clear();
            if (!Files.isDirectory(bridgeDir)) return;
            try (var stream = Files.list(bridgeDir)) {
                stream.forEach(
                        p -> {
                            try {
                                Files.deleteIfExists(p);
                            } catch (IOException ignored) {
                            }
                        });
            } catch (IOException ignored) {
            }
        }
    }

    @Override
    public synchronized void close() {
        coverByTrackId = null;
        if (installedTrackLoader != null
                && trackLoaderField != null
                && libraryInstance != null) {
            try {
                if (trackLoaderField.get(libraryInstance) == installedTrackLoader) {
                    trackLoaderField.set(libraryInstance, originalTrackLoader);
                }
            } catch (Throwable ignored) {
            } finally {
                installedTrackLoader = null;
                originalTrackLoader = null;
                trackLoaderField = null;
                libraryInstance = null;
            }
        }
        bindings = null;
        cleanupBridgeDirectory();
    }
}
