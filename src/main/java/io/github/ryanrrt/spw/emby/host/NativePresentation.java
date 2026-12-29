package io.github.ryanrrt.spw.emby.host;

import java.lang.reflect.*;

/**
 * 动态解析封面所有权与歌词发射器；仅由串行宿主线程调用。
 * 歌词采用非破坏式后备注入：绝不覆盖宿主或其他歌词/歌词美化插件已加载的有效歌词。
 */
final class NativePresentation {
    @FunctionalInterface
    interface Current {
        boolean check() throws Exception;
    }

    private final ClassLoader loader;
    private final Object service, monitor, cache, lock;
    private final Field imageOwner, imageSourceId;
    private final Class<?> ownerType, monitorType;
    private final Method sourceChanged, updateImage, updateJmtc;
    private final Object emptyCoroutineContext, kotlinUnit;
    private final Class<?> continuationType, function0Type;
    private Object ours, ourDocument;
    private final LyricsBindings lyrics;
    private final Field emitterField, clockField;

    private static final class LyricsBindings {
        final Class<?> document;
        final Method empty, parse, stop, set, refresh, update;
        final Method clockLoad, clockStop;

        LyricsBindings(HostReflection reflection, Class<?> service) throws Exception {
            document = reflection.type("com.xuncorp.spc.lyrics.LyricsDocument");
            empty =
                    HostReflection.uniqueMethod(
                            document,
                            m ->
                                    Modifier.isStatic(m.getModifiers())
                                            && m.getParameterCount() == 0
                                            && m.getReturnType() == document,
                            "empty lyrics document");
            Class<?> parser = reflection.type("com.xuncorp.spc.lyrics.spl.SplDecoder");
            parse =
                    HostReflection.uniqueMethod(
                            parser,
                            m ->
                                    Modifier.isStatic(m.getModifiers())
                                            && java.util.Arrays.equals(
                                                    m.getParameterTypes(),
                                                    new Class<?>[] {String.class})
                                            && m.getReturnType() == document,
                            "lyrics parser");
            Class<?> monitor = reflection.type("com.xuncorp.voxzen.service.PlaybackMonitor");
            update = monitor.getMethod("updateLyricsDocument$Voxzen_composeApp", document);

            Field clockField = tryDeclaredField(service, "lyricsClock");
            if (clockField != null) {
                // SPW 1.21.0+: PlaybackService.lyricsClock 统一接管歌词发射器生命周期
                Class<?> clockType = clockField.getType();
                Class<?> fn0 = reflection.type("kotlin.jvm.functions.Function0");
                clockLoad = clockType.getMethod("load", document, fn0);
                clockStop = clockType.getMethod("stop");
                clockLoad.setAccessible(true);
                clockStop.setAccessible(true);
                set = null;
                stop = null;
                refresh = null;
                return;
            }

            // SPW 1.19.x / 1.20.x: PlaybackService 直接持有 lyricsEmitter
            Class<?> emitter = service.getDeclaredField("lyricsEmitter").getType();
            set =
                    HostReflection.uniqueMethod(
                            emitter,
                            m ->
                                    !Modifier.isStatic(m.getModifiers())
                                            && java.util.Arrays.equals(
                                                    m.getParameterTypes(),
                                                    new Class<?>[] {document})
                                            && m.getReturnType() == void.class,
                            "lyrics document setter");
            ClassFile bytecode = reflection.classFile(emitter);
            java.util.List<Method> stops = new java.util.ArrayList<>(),
                    refreshes = new java.util.ArrayList<>();
            var setterCalls =
                    bytecode.method(set).instructions().stream()
                            .filter(
                                    i ->
                                            i.opcode() == 183
                                                    && i.member()
                                                            .owner()
                                                            .equals(
                                                                    emitter.getName()
                                                                            .replace('.', '/')))
                            .map(ClassFile.Instruction::member)
                            .toList();
            var tick = HostBindings.only(setterCalls, "lyrics emitter update target");
            for (Method method : emitter.getDeclaredMethods()) {
                if (method.getReturnType() != void.class) continue;
                var instructions = bytecode.method(method).instructions();
                if (!Modifier.isStatic(method.getModifiers())
                        && Modifier.isPublic(method.getModifiers())
                        && method.getParameterCount() == 0
                        && instructions.stream()
                                .anyMatch(
                                        i ->
                                                i.member() != null
                                                        && i.member()
                                                                .owner()
                                                                .equals(
                                                                        "kotlinx/coroutines/Job$DefaultImpls")
                                                        && i.member()
                                                                .name()
                                                                .equals("cancel$default")))
                    stops.add(method);
                if (Modifier.isStatic(method.getModifiers())
                        && java.util.Arrays.equals(
                                method.getParameterTypes(), new Class<?>[] {emitter})
                        && instructions.stream().anyMatch(i -> tick.equals(i.member())))
                    refreshes.add(method);
            }
            stop = HostBindings.only(stops, "lyrics emitter cancellation");
            refresh = HostBindings.only(refreshes, "lyrics emitter refresh");
            stop.setAccessible(true);
            refresh.setAccessible(true);
            clockLoad = null;
            clockStop = null;
        }
    }

    private static Field tryDeclaredField(Class<?> type, String name) {
        try {
            Field f = type.getDeclaredField(name);
            f.setAccessible(true);
            return f;
        } catch (NoSuchFieldException ignored) {
            return null;
        }
    }

    static Method resolveUpdateImage(Class<?> monitorKt, Class<?> monitor, Class<?> owner)
            throws ReflectiveOperationException {
        try {
            // SPW 1.21.0+: updateImageBitmap(PlaybackMonitor, RefCountedImageBitmap, String, boolean)
            return monitorKt.getMethod(
                    "updateImageBitmap", monitor, owner, String.class, boolean.class);
        } catch (NoSuchMethodException ignored) {
        }
        try {
            // SPW 1.20.0: updateImageBitmap(PlaybackMonitor, RefCountedImageBitmap, String)
            return monitorKt.getMethod("updateImageBitmap", monitor, owner, String.class);
        } catch (NoSuchMethodException ignored) {
            // SPW 1.19.x: updateImageBitmap(PlaybackMonitor, RefCountedImageBitmap)
            return monitorKt.getMethod("updateImageBitmap", monitor, owner);
        }
    }

    static void verify(HostReflection reflection, Class<?> service) throws Exception {
        new LyricsBindings(reflection, service);
        Class<?> owner = reflection.type("com.xuncorp.voxzen.image.RefCountedImageBitmap");
        owner.getConstructor(reflection.type("org.jetbrains.skia.Bitmap"));
        reflection
                .type("com.xuncorp.voxzen.util.ImageBitmapUtil")
                .getMethod("decodeToExactSize", byte[].class, int.class, int.class, boolean.class);
        resolveUpdateImage(
                reflection.type("com.xuncorp.voxzen.service.PlaybackMonitorKt"),
                reflection.type("com.xuncorp.voxzen.service.PlaybackMonitor"),
                owner);
        if (resolveUpdateJmtc(
                        service,
                        reflection.type("com.xuncorp.pisces.PiscesMediaItem"),
                        reflection.type("kotlin.coroutines.Continuation"))
                == null) {
            throw new ReflectiveOperationException("PlaybackService.updateJMTC method not found");
        }
    }

    private static Method resolveUpdateJmtc(
            Class<?> service, Class<?> mediaItemType, Class<?> continuationType) {
        try {
            Method m = service.getDeclaredMethod("updateJMTC", mediaItemType, continuationType);
            m.setAccessible(true);
            return m;
        } catch (NoSuchMethodException ignored) {
            return null;
        }
    }

    final class Prepared implements AutoCloseable {
        Object owner;
        final Object document;

        Prepared(Object owner, Object document) {
            this.owner = owner;
            this.document = document;
        }

        public void close() throws Exception {
            if (owner != null) {
                ((AutoCloseable) owner).close();
                owner = null;
            }
        }
    }

    NativePresentation(ClassLoader loader, Object service) throws Exception {
        this.loader = loader;
        this.service = service;
        lyrics =
                new LyricsBindings(
                        new HostReflection(loader, service.getClass()), service.getClass());
        clockField = tryDeclaredField(service.getClass(), "lyricsClock");
        emitterField = clockField == null ? field("lyricsEmitter") : null;
        ownerType = type("com.xuncorp.voxzen.image.RefCountedImageBitmap");
        monitorType = type("com.xuncorp.voxzen.service.PlaybackMonitor");
        monitor = monitorType.getField("INSTANCE").get(null);
        cache =
                type("com.xuncorp.voxzen.image.ScaledImageBitmapCacheKt")
                        .getMethod("getSharedScaledImageBitmapCache")
                        .invoke(null);
        sourceChanged = cache.getClass().getMethod("onSourceChanged", ownerType);
        updateImage =
                resolveUpdateImage(
                        type("com.xuncorp.voxzen.service.PlaybackMonitorKt"),
                        monitorType,
                        ownerType);
        imageOwner = field("imageBitmapOwner");
        imageSourceId = tryDeclaredField(service.getClass(), "imageBitmapSourceId");
        Field lockField = tryDeclaredField(service.getClass(), "imageBitmapOwnerLock");
        lock = lockField != null ? lockField.get(service) : new Object();
        continuationType = type("kotlin.coroutines.Continuation");
        function0Type = type("kotlin.jvm.functions.Function0");
        emptyCoroutineContext =
                type("kotlin.coroutines.EmptyCoroutineContext").getField("INSTANCE").get(null);
        kotlinUnit = type("kotlin.Unit").getField("INSTANCE").get(null);
        updateJmtc =
                resolveUpdateJmtc(
                        service.getClass(),
                        type("com.xuncorp.pisces.PiscesMediaItem"),
                        continuationType);
    }

    private Class<?> type(String name) throws Exception {
        return Class.forName(name, false, loader);
    }

    private Field field(String name) throws Exception {
        Field f = service.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    Prepared prepare(byte[] cover, String lyrics) throws Exception {
        Object owner = null;
        if (cover != null) {
            Class<?> util = type("com.xuncorp.voxzen.util.ImageBitmapUtil");
            Object image =
                    util.getMethod(
                                    "decodeToExactSize",
                                    byte[].class,
                                    int.class,
                                    int.class,
                                    boolean.class)
                            .invoke(util.getField("INSTANCE").get(null), cover, 1024, 1024, false);
            if (image != null) {
                Object bitmap =
                        type("androidx.compose.ui.graphics.SkiaImageAsset_skikoKt")
                                .getMethod(
                                        "asSkiaBitmap",
                                        type("androidx.compose.ui.graphics.ImageBitmap"))
                                .invoke(null, image);
                owner =
                        ownerType
                                .getConstructor(type("org.jetbrains.skia.Bitmap"))
                                .newInstance(bitmap);
            }
        }
        try {
            // 仅在 Emby 确实返回非空歌词时解析；为空时保持 null，绝不覆盖其他歌词插件的结果。
            Object parsed =
                    (lyrics == null || lyrics.isBlank())
                            ? null
                            : this.lyrics.parse.invoke(null, lyrics);
            return new Prepared(owner, parsed);
        } catch (Exception | LinkageError e) {
            if (owner != null) ((AutoCloseable) owner).close();
            throw e;
        }
    }

    private void invokeUpdateImage(Object owner, String mediaItemId) throws Exception {
        int count = updateImage.getParameterCount();
        if (count == 4) {
            updateImage.invoke(null, monitor, owner, mediaItemId, Boolean.FALSE);
        } else if (count == 3) {
            updateImage.invoke(null, monitor, owner, mediaItemId);
        } else {
            updateImage.invoke(null, monitor, owner);
        }
    }

    boolean publish(Prepared prepared, Object mediaItem, String mediaItemId, Current current)
            throws Exception {
        try {
            synchronized (lock) {
                if (!current.check()) return false;
                Object previous = imageOwner.get(service);
                imageOwner.set(service, prepared.owner);
                if (imageSourceId != null) imageSourceId.set(service, mediaItemId);
                ours = prepared.owner;
                prepared.owner = null;
                sourceChanged.invoke(cache, ours);
                invokeUpdateImage(ours, mediaItemId);
                if (previous != null && previous != ours) ((AutoCloseable) previous).close();
            }
            if (!current.check()) return false;
            boolean smtcUpdated = triggerJmtcUpdate(mediaItem);
            boolean lyricsApplied = false;
            if (prepared.document != null && isCurrentLyricsEmpty()) {
                applyLyrics(prepared.document);
                ourDocument = prepared.document;
                lyricsApplied = true;
            }
            System.out.println(
                    "[SPW Emby] Native metadata applied: cover="
                            + (ours != null)
                            + ", smtc="
                            + smtcUpdated
                            + ", lyricsFallback="
                            + lyricsApplied);
            return true;
        } finally {
            prepared.close();
        }
    }

    /** 触发 SPW 内部 PlaybackService.updateJMTC(mediaItem)，将已更新的 Emby 封面同步至 Windows SMTC。 */
    private boolean triggerJmtcUpdate(Object mediaItem) {
        if (updateJmtc == null || mediaItem == null) return false;
        try {
            Object cont =
                    Proxy.newProxyInstance(
                            continuationType.getClassLoader(),
                            new Class<?>[] {continuationType},
                            (p, m, args) -> {
                                if (m.getDeclaringClass() == Object.class) {
                                    return switch (m.getName()) {
                                        case "equals" -> p == args[0];
                                        case "hashCode" -> System.identityHashCode(p);
                                        default -> "spw-emby-jmtc-continuation";
                                    };
                                }
                                if ("getContext".equals(m.getName())) return emptyCoroutineContext;
                                return null;
                            });
            updateJmtc.invoke(service, mediaItem, cont);
            return true;
        } catch (Throwable e) {
            System.err.println(
                    "[SPW Emby] SMTC artwork refresh failed: " + e.getClass().getSimpleName());
            return false;
        }
    }

    private boolean isCurrentLyricsEmpty() throws Exception {
        Object flow = monitorType.getMethod("getLyricsDocument").invoke(monitor);
        Object current =
                type("kotlinx.coroutines.flow.StateFlow").getMethod("getValue").invoke(flow);
        if (current == null) return true;
        Object emptyDoc = lyrics.empty.invoke(null);
        return current == emptyDoc || current.equals(emptyDoc);
    }

    private void applyLyrics(Object parsed) throws Exception {
        if (clockField != null && lyrics.clockLoad != null) {
            Object clock = clockField.get(service);
            Object onApply =
                    Proxy.newProxyInstance(
                            function0Type.getClassLoader(),
                            new Class<?>[] {function0Type},
                            (p, m, args) -> {
                                if (m.getDeclaringClass() == Object.class) {
                                    return switch (m.getName()) {
                                        case "equals" -> p == args[0];
                                        case "hashCode" -> System.identityHashCode(p);
                                        default -> "spw-emby-lyrics-apply";
                                    };
                                }
                                lyrics.update.invoke(monitor, parsed);
                                return kotlinUnit;
                            });
            lyrics.clockLoad.invoke(clock, parsed, onApply);
            return;
        }
        Object emitter = emitterField.get(service);
        lyrics.stop.invoke(emitter);
        lyrics.update.invoke(monitor, parsed);
        lyrics.set.invoke(emitter, parsed);
        lyrics.refresh.invoke(null, emitter);
    }

    void clearOwned() throws Exception {
        synchronized (lock) {
            if (ours != null && imageOwner.get(service) == ours) {
                imageOwner.set(service, null);
                if (imageSourceId != null) imageSourceId.set(service, null);
                sourceChanged.invoke(cache, new Object[] {null});
                invokeUpdateImage(null, null);
                ((AutoCloseable) ours).close();
            }
            ours = null;
        }
        Object flow = monitorType.getMethod("getLyricsDocument").invoke(monitor);
        Object current =
                type("kotlinx.coroutines.flow.StateFlow").getMethod("getValue").invoke(flow);
        if (ourDocument != null && current == ourDocument) applyLyrics(lyrics.empty.invoke(null));
        ourDocument = null;
    }
}
