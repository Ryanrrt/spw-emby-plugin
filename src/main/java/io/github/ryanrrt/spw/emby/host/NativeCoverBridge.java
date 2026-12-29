package io.github.ryanrrt.spw.emby.host;

import io.github.ryanrrt.spw.emby.model.EmbyUri;
import java.lang.reflect.*;
import java.util.*;
import java.util.function.Function;

/**
 * 通过向 SPW 共享桌面封面加载器（{@code CoverImageLoader_desktopKt.getCoverImageLoader()}）的
 * Coil3 {@code ComponentRegistry} 前置自定义 {@code Fetcher.Factory}，统一承载
 * 歌曲列表缩略图、专辑封面、艺术家头图与歌单封面（彻底绕开 SPW 1.20.0 MethodHook.setResult 宿主缺陷）。
 */
public final class NativeCoverBridge implements AutoCloseable {
    private static final class Bindings {
        final Class<?> audioCoverType, voxzenCoverType, spcCoverType;
        final Class<?> fetcherType, fetcherFactoryType, lazyType;
        final Method getCoverImageLoader, getComponents, getFetcherFactories;
        final Field fetcherFactoriesLazyField;
        final Method lazyGetValue, getOrCreateKClass;
        final Method audioCoverGetVri, voxzenCoverGetVv, spcCoverGetVri;
        final Constructor<?> pairCtor, bufferCtor, sourceFetchResultCtor;
        final Method bufferWrite, imageSourceFactory;
        final Object fileSystem, diskDataSource;

        Bindings(ClassLoader loader) throws Exception {
            Class<?> coverLoaderKt =
                    Class.forName("com.xuncorp.voxzen.image.CoverImageLoader_desktopKt", false, loader);
            getCoverImageLoader = coverLoaderKt.getMethod("getCoverImageLoader");
            getCoverImageLoader.setAccessible(true);

            Class<?> imageLoaderType = Class.forName("coil3.ImageLoader", false, loader);
            HostReflection r = new HostReflection(loader, coverLoaderKt);
            Class<?> componentRegistryType = r.type("coil3.ComponentRegistry");

            getComponents =
                    HostReflection.uniqueMethod(
                            imageLoaderType,
                            m ->
                                    !Modifier.isStatic(m.getModifiers())
                                            && m.getParameterCount() == 0
                                            && m.getReturnType() == componentRegistryType,
                            "ImageLoader.components");

            fetcherType = Class.forName("coil3.fetch.Fetcher", false, loader);
            fetcherFactoryType = Class.forName("coil3.fetch.Fetcher$Factory", false, loader);
            lazyType = Class.forName("kotlin.Lazy", false, loader);
            lazyGetValue = lazyType.getMethod("getValue");
            lazyGetValue.setAccessible(true);

            getFetcherFactories =
                    HostReflection.uniqueMethod(
                            componentRegistryType,
                            m ->
                                    !Modifier.isStatic(m.getModifiers())
                                            && m.getParameterCount() == 0
                                            && m.getReturnType() == List.class
                                            && m.getGenericReturnType()
                                                    .getTypeName()
                                                    .contains("Fetcher$Factory"),
                            "ComponentRegistry.fetcherFactories");

            // 通过 getFetcherFactories() 字节码精确定位其读取的 kotlin.Lazy 字段（零硬编码混淆名）
            ClassFile crCf = r.classFile(componentRegistryType);
            ClassFile.MemberRef lazyRef =
                    crCf.method(getFetcherFactories).instructions().stream()
                            .map(ClassFile.Instruction::member)
                            .filter(
                                    ref ->
                                            ref != null
                                                    && ref.descriptor().equals("Lkotlin/Lazy;")
                                                    && ref.owner()
                                                            .equals(
                                                                    componentRegistryType
                                                                            .getName()
                                                                            .replace('.', '/')))
                            .findFirst()
                            .orElseThrow(
                                    () ->
                                            new ReflectiveOperationException(
                                                    "Cannot locate ComponentRegistry.fetcherFactories$delegate"));
            fetcherFactoriesLazyField = r.referencedField(lazyRef);

            Class<?> pairType = Class.forName("kotlin.Pair", false, loader);
            pairCtor = pairType.getConstructor(Object.class, Object.class);
            pairCtor.setAccessible(true);

            Class<?> reflectionType = Class.forName("kotlin.jvm.internal.Reflection", false, loader);
            getOrCreateKClass = reflectionType.getMethod("getOrCreateKotlinClass", Class.class);
            getOrCreateKClass.setAccessible(true);

            audioCoverType = Class.forName("com.xuncorp.voxzen.image.AudioCover", false, loader);
            audioCoverGetVri = audioCoverType.getMethod("getVri");
            audioCoverGetVri.setAccessible(true);

            voxzenCoverType = Class.forName("com.xuncorp.voxzen.image.Cover", false, loader);
            voxzenCoverGetVv = voxzenCoverType.getMethod("getVv");
            voxzenCoverGetVv.setAccessible(true);

            spcCoverType = Class.forName("com.xuncorp.spc.image.Cover", false, loader);
            spcCoverGetVri =
                    HostReflection.uniqueMethod(
                            spcCoverType,
                            m ->
                                    !Modifier.isStatic(m.getModifiers())
                                            && m.getParameterCount() == 0
                                            && m.getReturnType()
                                                    .getName()
                                                    .equals("com.xuncorp.spc.v.Vri"),
                            "spc.Cover.vri");

            Class<?> bufferType = Class.forName("okio.Buffer", false, loader);
            bufferCtor = bufferType.getConstructor();
            bufferCtor.setAccessible(true);
            bufferWrite = bufferType.getMethod("write", byte[].class);
            bufferWrite.setAccessible(true);

            Class<?> fileSystemType = Class.forName("okio.FileSystem", false, loader);
            Field fsField = fileSystemType.getField("SYSTEM");
            fsField.setAccessible(true);
            fileSystem = fsField.get(null);

            Class<?> imageSourceType = Class.forName("coil3.decode.ImageSource", false, loader);
            Class<?> bufferedSourceType = Class.forName("okio.BufferedSource", false, loader);
            Class<?> desktopFetcher =
                    Class.forName("com.xuncorp.voxzen.image.DesktopAudioCoverFetcher", false, loader);
            // SPW 1.20.0 在 DesktopAudioCoverFetcher 中直接构造 ImageSource；
            // SPW 1.21.0+ 抽离到父类 CachedAudioCoverFetcher，因此沿继承链向上扫描。
            ClassFile.MemberRef imageSourceRef = null;
            for (Class<?> cur = desktopFetcher;
                    cur != null && cur != Object.class && imageSourceRef == null;
                    cur = cur.getSuperclass()) {
                ClassFile cf = r.classFile(cur);
                imageSourceRef =
                        cf.methods().stream()
                                .flatMap(m -> m.instructions().stream())
                                .map(ClassFile.Instruction::member)
                                .filter(
                                        ref ->
                                                ref != null
                                                        && ref.descriptor()
                                                                .startsWith(
                                                                        "(Lokio/BufferedSource;Lokio/FileSystem;")
                                                        && ref.descriptor()
                                                                .endsWith(
                                                                        ")Lcoil3/decode/ImageSource;"))
                                .findFirst()
                                .orElse(null);
            }
            if (imageSourceRef == null) {
                throw new ReflectiveOperationException(
                        "Cannot locate coil3 ImageSource(BufferedSource, FileSystem, Metadata)");
            }
            imageSourceFactory = r.referencedMethod(imageSourceRef);
            if (!imageSourceFactory.getParameterTypes()[0].equals(bufferedSourceType)) {
                throw new ReflectiveOperationException("Unexpected ImageSource factory signature");
            }

            Class<?> dataSourceType = r.type("coil3.decode.DataSource");
            Object[] enumConstants = dataSourceType.getEnumConstants();
            if (enumConstants == null || enumConstants.length < 3) {
                throw new ReflectiveOperationException("Unexpected coil3 DataSource enum");
            }
            // Coil3 DataSource 枚举顺序：MEMORY_CACHE(0), MEMORY(1), DISK(2), NETWORK(3)
            diskDataSource = enumConstants[2];

            Class<?> sfrType = Class.forName("coil3.fetch.SourceFetchResult", false, loader);
            sourceFetchResultCtor =
                    sfrType.getConstructor(imageSourceType, String.class, dataSourceType);
            sourceFetchResultCtor.setAccessible(true);
        }

        Object buildSourceFetchResult(byte[] bytes) throws Exception {
            Object buffer = bufferCtor.newInstance();
            bufferWrite.invoke(buffer, (Object) bytes);
            Object imageSource = imageSourceFactory.invoke(null, buffer, fileSystem, null);
            return sourceFetchResultCtor.newInstance(imageSource, null, diskDataSource);
        }
    }

    private final ClassLoader loader;
    private volatile Function<String, byte[]> resolver;
    private Bindings bindings;
    private Object components;
    private Object originalLazy;
    private Object installedLazy;

    public NativeCoverBridge(ClassLoader loader, Function<String, byte[]> resolver) {
        this.loader = loader;
        this.resolver = resolver;
    }

    public static void verify(ClassLoader loader) throws Exception {
        Bindings b = new Bindings(loader);
        if (!b.getCoverImageLoader.canAccess(null)) {
            throw new IllegalAccessException("CoverImageLoader_desktopKt.getCoverImageLoader inaccessible");
        }
        // 实测用真实 SPW Okio + Coil3 字节码构造一次内存 SourceFetchResult（不触发 UI/磁盘 IO）
        Object sfr = b.buildSourceFetchResult(new byte[] {(byte) 0x89, 0x50, 0x4E, 0x47});
        if (sfr == null) {
            throw new IllegalStateException("SourceFetchResult sample verification failed");
        }
    }

    public synchronized void install() throws Exception {
        if (installedLazy != null) return;
        Bindings b = new Bindings(loader);
        Object imageLoader = b.getCoverImageLoader.invoke(null);
        Object comp = b.getComponents.invoke(imageLoader);
        Object origLazy = b.fetcherFactoriesLazyField.get(comp);

        Object embyFactory =
                Proxy.newProxyInstance(
                        b.fetcherFactoryType.getClassLoader(),
                        new Class<?>[] {b.fetcherFactoryType},
                        (p, m, args) -> {
                            if (m.getDeclaringClass() == Object.class) {
                                return switch (m.getName()) {
                                    case "equals" -> p == args[0];
                                    case "hashCode" -> System.identityHashCode(p);
                                    default -> "spw-emby-cover-factory";
                                };
                            }
                            if (args == null || args.length == 0 || args[0] == null) return null;
                            String uri = extractEmbyUri(b, args[0]);
                            if (!EmbyUri.isEmbyUri(uri)) return null;
                            return createFetcherProxy(b, uri);
                        });

        List<Object> embyPairs =
                List.of(
                        b.pairCtor.newInstance(
                                embyFactory, b.getOrCreateKClass.invoke(null, b.audioCoverType)),
                        b.pairCtor.newInstance(
                                embyFactory, b.getOrCreateKClass.invoke(null, b.voxzenCoverType)),
                        b.pairCtor.newInstance(
                                embyFactory, b.getOrCreateKClass.invoke(null, b.spcCoverType)),
                        b.pairCtor.newInstance(
                                embyFactory, b.getOrCreateKClass.invoke(null, String.class)));

        final Object[] mergedCache = new Object[1];
        Object wrappedLazy =
                Proxy.newProxyInstance(
                        b.lazyType.getClassLoader(),
                        new Class<?>[] {b.lazyType},
                        (p, m, args) -> {
                            if (m.getDeclaringClass() == Object.class) {
                                return switch (m.getName()) {
                                    case "equals" -> p == args[0];
                                    case "hashCode" -> System.identityHashCode(p);
                                    default -> "spw-emby-fetcher-factories-lazy";
                                };
                            }
                            if ("isInitialized".equals(m.getName())) return Boolean.TRUE;
                            if ("getValue".equals(m.getName())) {
                                Object cached = mergedCache[0];
                                if (cached != null) return cached;
                                synchronized (mergedCache) {
                                    if (mergedCache[0] != null) return mergedCache[0];
                                    List<?> original = (List<?>) b.lazyGetValue.invoke(origLazy);
                                    List<Object> combined =
                                            new ArrayList<>(embyPairs.size() + original.size());
                                    combined.addAll(embyPairs);
                                    combined.addAll(original);
                                    mergedCache[0] = Collections.unmodifiableList(combined);
                                    return mergedCache[0];
                                }
                            }
                            return null;
                        });

        b.fetcherFactoriesLazyField.set(comp, wrappedLazy);
        this.bindings = b;
        this.components = comp;
        this.originalLazy = origLazy;
        this.installedLazy = wrappedLazy;
        System.out.println("[SPW Emby] Native Coil3 cover fetcher installed on CoverImageLoader");
    }

    private Object createFetcherProxy(Bindings b, String uri) {
        return Proxy.newProxyInstance(
                b.fetcherType.getClassLoader(),
                new Class<?>[] {b.fetcherType},
                (p, m, args) -> {
                    if (m.getDeclaringClass() == Object.class) {
                        return switch (m.getName()) {
                            case "equals" -> p == args[0];
                            case "hashCode" -> System.identityHashCode(p);
                            default -> "spw-emby-cover-fetcher(" + uri + ")";
                        };
                    }
                    Function<String, byte[]> current = resolver;
                    if (current == null) return null;
                    byte[] data = current.apply(uri);
                    if (data == null || data.length == 0) return null;
                    return b.buildSourceFetchResult(data);
                });
    }

    private static String extractEmbyUri(Bindings b, Object data) {
        try {
            if (b.audioCoverType.isInstance(data)) {
                Object vri = b.audioCoverGetVri.invoke(data);
                return vri == null ? null : vri.toString();
            }
            if (b.voxzenCoverType.isInstance(data)) {
                return (String) b.voxzenCoverGetVv.invoke(data);
            }
            if (b.spcCoverType.isInstance(data)) {
                Object vri = b.spcCoverGetVri.invoke(data);
                return vri == null ? null : vri.toString();
            }
            if (data instanceof String s) {
                return s;
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    @Override
    public synchronized void close() {
        resolver = null;
        if (installedLazy != null && bindings != null && components != null) {
            try {
                if (bindings.fetcherFactoriesLazyField.get(components) == installedLazy) {
                    bindings.fetcherFactoriesLazyField.set(components, originalLazy);
                }
            } catch (Exception e) {
                System.err.println(
                        "[SPW Emby] Native Coil3 cover fetcher cleanup failed: "
                                + e.getClass().getSimpleName());
            } finally {
                installedLazy = null;
                originalLazy = null;
                components = null;
                bindings = null;
            }
        }
    }
}
