package io.github.ryanrrt.spw.emby.host;

import io.github.ryanrrt.spw.emby.net.EmbyClient;
import java.io.File;
import java.lang.ref.WeakReference;
import java.lang.reflect.*;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Function;

/**
 * 为第三方 SPW 插件（SPW-island 灵动岛、spw-folia 及所有调用 {@code WorkshopApi.library.getCoverById} 的插件）
 * 提供原生 Emby 封面支持：
 * - 不包装 {@code WorkshopApi.instance}，不修改调用栈归属，100% 保留 SPW 原生 {@code library-read} 权限校验；
 * - 仅在 SPW 校验完真实调用方权限并进入 {@code getCoverById} 协程后，对 Emby 曲目预置合法 Windows 虚拟路径
 *   对应的 {@code TagParser.jAudioSnapshots} 缓存槽，由 {@code TagParser.readImageToByteArray} 原生返回封面字节；
 * - 本地曲目与 {@code getTrackById / getAllTracks / getTracks} 完全直通零干扰。
 */
public final class TagParserCoverBridge implements AutoCloseable {
    private static final int STRONG_CACHE_MAX = 32;

    private static final class Bindings {
        final Class<?> tagParserType, vriType, trackType, replayGainType, function2Type;
        final Object tagParserInstance, snapshotLock, snapshotsDeque;
        final Method readImageToByteArray, vriToPath, normalizeFilePath;
        final Method dequeAddFirst, snapshotGetKey;
        final Constructor<?> fileKeyCtor, snapshotCtor, parsedTagCtor, trackCtor, replayGainCtor;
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

            Field lockField = tagParserType.getDeclaredField("jAudioSnapshotLock");
            lockField.setAccessible(true);
            snapshotLock = lockField.get(null);

            Field dequeField = tagParserType.getDeclaredField("jAudioSnapshots");
            dequeField.setAccessible(true);
            snapshotsDeque = dequeField.get(null);

            dequeAddFirst = snapshotsDeque.getClass().getMethod("addFirst", Object.class);
            dequeAddFirst.setAccessible(true);

            Class<?> fileKeyType =
                    Class.forName("com.xuncorp.voxzen.tag.TagParser$JAudioTagFileKey", false, loader);
            fileKeyCtor = fileKeyType.getConstructor(String.class, long.class, long.class);
            fileKeyCtor.setAccessible(true);

            Class<?> snapshotType =
                    Class.forName(
                            "com.xuncorp.voxzen.tag.TagParser$JAudioTagSnapshot", false, loader);
            snapshotCtor = snapshotType.getConstructor(fileKeyType, WeakReference.class);
            snapshotCtor.setAccessible(true);
            snapshotGetKey = snapshotType.getMethod("getKey");
            snapshotGetKey.setAccessible(true);

            Class<?> parsedTagType =
                    Class.forName("com.xuncorp.voxzen.tag.TagParser$ParsedJAudioTag", false, loader);
            parsedTagCtor = parsedTagType.getConstructor(Object.class, String.class);
            parsedTagCtor.setAccessible(true);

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

            // 从 TagParser 自身字节码动态解析 Vri -> String 与 File -> String 归一方法（零硬编码混淆名）
            ClassFile tpCf = r.classFile(tagParserType);
            Method readEmbedded =
                    HostReflection.uniqueMethod(
                            tagParserType,
                            m ->
                                    m.getName().startsWith("readEmbeddedArtwork")
                                            && m.getParameterCount() == 3
                                            && m.getParameterTypes()[0] == vriType,
                            "TagParser.readEmbeddedArtwork");
            ClassFile.MemberRef vriToPathRef =
                    tpCf.method(readEmbedded).instructions().stream()
                            .filter(i -> i.opcode() == 184 && i.member() != null)
                            .map(ClassFile.Instruction::member)
                            .filter(
                                    ref ->
                                            ref.descriptor()
                                                    .equals(
                                                            "(Lcom/xuncorp/spc/v/Vri;)Ljava/lang/String;"))
                            .findFirst()
                            .orElseThrow(
                                    () ->
                                            new ReflectiveOperationException(
                                                    "Cannot locate Vri -> String path converter"));
            vriToPath = r.referencedMethod(vriToPathRef);

            Method readSnapshot =
                    HostReflection.uniqueMethod(
                            tagParserType,
                            m ->
                                    m.getName().equals("readJAudioTagSnapshot")
                                            && m.getParameterCount() == 1
                                            && m.getParameterTypes()[0] == File.class,
                            "TagParser.readJAudioTagSnapshot");
            ClassFile.MemberRef normRef =
                    tpCf.method(readSnapshot).instructions().stream()
                            .filter(i -> i.opcode() == 184 && i.member() != null)
                            .map(ClassFile.Instruction::member)
                            .filter(
                                    ref ->
                                            ref.descriptor()
                                                    .equals("(Ljava/io/File;)Ljava/lang/String;"))
                            .findFirst()
                            .orElseThrow(
                                    () ->
                                            new ReflectiveOperationException(
                                                    "Cannot locate File -> String key normalizer"));
            normalizeFilePath = r.referencedMethod(normRef);
        }

        Object buildFileKey(File file) throws Exception {
            String normalized = (String) normalizeFilePath.invoke(null, file);
            return fileKeyCtor.newInstance(normalized, file.length(), file.lastModified());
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
    private final Map<Object, Object> strongCache =
            Collections.synchronizedMap(
                    new LinkedHashMap<>(32, 0.75f, true) {
                        @Override
                        protected boolean removeEldestEntry(Map.Entry<Object, Object> eldest) {
                            return size() > STRONG_CACHE_MAX;
                        }
                    });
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

    /**
     * 离线实机 ABI 校验：
     * 1. 用合法 Windows 虚拟路径（.embycover）预置到真实 SPW 1.20.0 的 TagParser.jAudioSnapshots，
     *    真实调用 TagParser.INSTANCE.readImageToByteArray(Vri) 并断言原样返回封面字节；
     * 2. 验证合成 Track 构造与 WorkshopApi$Library 内部 trackLoader/getCoverById 协程结构。
     */
    public static void verify(ClassLoader loader) throws Exception {
        Bindings b = new Bindings(loader);
        Path fakePath =
                Path.of(System.getProperty("java.io.tmpdir"), "spw-emby-verify.embycover")
                        .toAbsolutePath()
                        .normalize();
        Object syntheticTrack = b.buildSyntheticTrack("spw-emby-verify", fakePath.toString());
        if (syntheticTrack == null) {
            throw new IllegalStateException("Synthetic Track construction failed");
        }
        // 通过 Vri 伴生工厂构造该 Windows 路径对应的 Vri
        Class<?> companionFieldType = b.vriType.getDeclaredFields()[0].getType();
        Object sampleVri = null;
        for (Method m : companionFieldType.getDeclaredMethods()) {
            if (Modifier.isStatic(m.getModifiers())
                    && m.getParameterCount() == 1
                    && m.getParameterTypes()[0] == String.class
                    && m.getReturnType() == b.vriType) {
                m.setAccessible(true);
                Object candidate = m.invoke(null, fakePath.toString());
                if (candidate != null) {
                    String resolved = (String) b.vriToPath.invoke(null, candidate);
                    if (resolved != null && resolved.contains("spw-emby-verify.embycover")) {
                        sampleVri = candidate;
                        break;
                    }
                }
            }
        }
        if (sampleVri == null) throw new ReflectiveOperationException("Vri factory missing");

        byte[] expected = new byte[] {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
        Object key = b.buildFileKey(fakePath.toFile());
        Object parsed = b.parsedTagCtor.newInstance(expected, null);
        Object snapshot = b.snapshotCtor.newInstance(key, new WeakReference<>(parsed));
        try {
            synchronized (b.snapshotLock) {
                b.dequeAddFirst.invoke(b.snapshotsDeque, snapshot);
            }
            byte[] actual = (byte[]) b.readImageToByteArray.invoke(b.tagParserInstance, sampleVri);
            if (!Arrays.equals(expected, actual)) {
                throw new IllegalStateException(
                        "TagParser.readImageToByteArray did not return seeded Emby cover bytes");
            }
        } finally {
            removeKeyLocked(b, key);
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
                "[SPW Emby] Native WorkshopApi.library cover snapshot bridge installed");
    }

    private Object tryBuildCoverTrack(Bindings b, String trackId) {
        try {
            Function<String, byte[]> current = coverByTrackId;
            if (current == null || trackId == null || trackId.isBlank()) return null;
            byte[] coverBytes = current.apply(trackId);
            if (coverBytes == null || coverBytes.length == 0) return null;
            File virtualFile = bridgeDir.resolve(EmbyClient.hash(trackId) + ".embycover").toFile();
            Object key = b.buildFileKey(virtualFile);
            Object parsed = b.parsedTagCtor.newInstance(coverBytes, null);
            strongCache.put(key, parsed);
            Object snapshot = b.snapshotCtor.newInstance(key, new WeakReference<>(parsed));
            synchronized (b.snapshotLock) {
                removeKeyUnlocked(b, key);
                b.dequeAddFirst.invoke(b.snapshotsDeque, snapshot);
            }
            return b.buildSyntheticTrack(trackId, virtualFile.getPath());
        } catch (Throwable e) {
            System.err.println(
                    "[SPW Emby] Library cover snapshot bridge failed: "
                            + e.getClass().getSimpleName());
            return null;
        }
    }

    private static void removeKeyLocked(Bindings b, Object key) {
        try {
            synchronized (b.snapshotLock) {
                removeKeyUnlocked(b, key);
            }
        } catch (Throwable ignored) {
        }
    }

    private static void removeKeyUnlocked(Bindings b, Object key) throws Exception {
        if (b.snapshotsDeque instanceof Iterable<?> iterable) {
            Iterator<?> it = iterable.iterator();
            while (it.hasNext()) {
                Object entry = it.next();
                if (entry != null && Objects.equals(b.snapshotGetKey.invoke(entry), key)) {
                    it.remove();
                }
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
        Bindings b = bindings;
        if (b != null) {
            for (Object key : new ArrayList<>(strongCache.keySet())) {
                removeKeyLocked(b, key);
            }
            bindings = null;
        }
        strongCache.clear();
    }
}
