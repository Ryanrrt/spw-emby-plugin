package io.github.ryanrrt.spw.emby.host;

import java.lang.reflect.*;
import java.util.*;

/** 按 Metadata 身份、参数结构与调用关系解析宿主能力，所有入口在安装前校验。 */
public final class HostBindings {
    final HostReflection reflection;
    final Class<?> item, player, basePlayer, interceptor, source, controller, service;
    final Constructor<?> itemConstructor;
    final Method mediaId, location, currentItem, isPlaying, position, playerState, sourceItem, createStream;
    final Method monitorIsPlaying, stateFlowValue;
    final Object monitorInstance;
    final Field playbackSourceHolder, playbackSource;
    final List<Holder> holders;

    record Holder(Field holder, Field list) {}

    public static void verify(ClassLoader loader) throws Exception {
        new HostBindings(loader);
    }

    HostBindings(ClassLoader loader) throws Exception {
        service = Class.forName("com.xuncorp.voxzen.service.PlaybackService", false, loader);
        reflection = new HostReflection(loader, service);
        item = reflection.type("com.xuncorp.pisces.PiscesMediaItem");
        basePlayer = reflection.type("com.xuncorp.pisces.PiscesPlayer");
        player = reflection.type("com.xuncorp.pisces.BassPiscesPlayer");
        source = reflection.type("com.xuncorp.pisces.PiscesPlaybackSource");
        interceptor = reflection.type("com.xuncorp.pisces.bass.BassStreamInterceptor");
        controller = reflection.type("com.xuncorp.voxzen.service.PlaybackController");
        itemConstructor =
                item.getConstructor(
                        String.class,
                        String.class,
                        String.class,
                        String.class,
                        String.class,
                        String.class);
        if (!reflection
                .constructorParameterNames(item, 6)
                .equals(List.of("id", "title", "artist", "album", "albumArtist", "path")))
            throw new ReflectiveOperationException("Unsupported media constructor semantics");
        Object sample =
                itemConstructor.newInstance(
                        "probe-id",
                        "probe-title",
                        "probe-artist",
                        "probe-album",
                        "probe-album-artist",
                        "probe-path");
        List<Method> ids = new ArrayList<>();
        List<Method> paths = new ArrayList<>();
        for (Method method : item.getDeclaredMethods())
            if (!Modifier.isStatic(method.getModifiers())
                    && method.getParameterCount() == 0
                    && method.getReturnType() == String.class) {
                method.setAccessible(true);
                Object val = method.invoke(sample);
                if ("probe-id".equals(val)) ids.add(method);
                if ("probe-path".equals(val)) paths.add(method);
            }
        mediaId = only(ids, "media id getter");
        location = only(paths, "media path getter");
        currentItem =
                HostReflection.uniqueMethod(
                        basePlayer,
                        m -> m.getParameterCount() == 0 && m.getReturnType() == item,
                        "current media getter");
        Class<?> state = reflection.type("com.xuncorp.pisces.PiscesPlayer$State");
        playerState =
                HostReflection.uniqueMethod(
                        basePlayer,
                        m -> m.getParameterCount() == 0 && m.getReturnType() == state,
                        "player state getter");
        Set<String> states = new HashSet<>();
        for (Object value : state.getEnumConstants()) states.add(((Enum<?>) value).name());
        if (!states.containsAll(List.of("Ready", "Ended", "Idle")))
            throw new ReflectiveOperationException("Unsupported player states");
        Method playerIsPlaying = tryPlaybackCallback(boolean.class);
        if (playerIsPlaying != null) {
            isPlaying = playerIsPlaying;
            monitorInstance = null;
            monitorIsPlaying = null;
            stateFlowValue = null;
        } else {
            // SPW 1.20.0+ 将播放态统一暴露在公开的 PlaybackMonitor.INSTANCE.isPlaying() StateFlow 中。
            Class<?> monitorType = reflection.type("com.xuncorp.voxzen.service.PlaybackMonitor");
            isPlaying = null;
            monitorInstance = monitorType.getField("INSTANCE").get(null);
            monitorIsPlaying = monitorType.getMethod("isPlaying");
            stateFlowValue =
                    Class.forName("kotlinx.coroutines.flow.StateFlow", false, loader)
                            .getMethod("getValue");
        }
        position = playbackCallback(long.class);
        sourceItem =
                HostReflection.uniqueMethod(
                        source,
                        m -> m.getParameterCount() == 0 && m.getReturnType() == item,
                        "source media getter");
        List<Method> sourceAccessors =
                Arrays.stream(player.getDeclaredMethods())
                        .filter(
                                m ->
                                        Modifier.isStatic(m.getModifiers())
                                                && Arrays.equals(
                                                        m.getParameterTypes(),
                                                        new Class<?>[] {player})
                                                && m.getReturnType() == source)
                        .toList();
        if (sourceAccessors.size() == 1) {
            // SPW 1.19.x: BassPiscesPlayer 直接持有当前 PiscesPlaybackSource。
            List<ClassFile.MemberRef> fields =
                    reflection
                            .classFile(player)
                            .method(sourceAccessors.getFirst())
                            .instructions()
                            .stream()
                            .filter(
                                    i ->
                                            i.opcode() == 180
                                                    && i.member()
                                                            .descriptor()
                                                            .equals(source.descriptorString()))
                            .map(ClassFile.Instruction::member)
                            .distinct()
                            .toList();
            playbackSourceHolder = null;
            playbackSource = reflection.referencedField(only(fields, "current source field"));
        } else {
            // SPW 1.20.0+: 当前 PiscesPlaybackSource 挂在 BassPiscesPlayer 的唯一 FileTempoStream 上。
            Class<?> fileTempoStream =
                    reflection.type("com.xuncorp.pisces.bass.channel.FileTempoStream");
            playbackSourceHolder =
                    HostReflection.uniqueField(
                            player,
                            f ->
                                    !Modifier.isStatic(f.getModifiers())
                                            && f.getType() == fileTempoStream,
                            "player FileTempoStream field");
            playbackSource =
                    HostReflection.uniqueField(
                            fileTempoStream,
                            f -> !Modifier.isStatic(f.getModifiers()) && f.getType() == source,
                            "FileTempoStream playbackSource field");
        }
        Class<?> context = reflection.type("com.xuncorp.pisces.PlatformContext"),
                continuation = reflection.type("kotlin.coroutines.Continuation");
        HostReflection.uniqueMethod(
                interceptor,
                m ->
                        Arrays.equals(
                                        m.getParameterTypes(),
                                        new Class<?>[] {
                                            context,
                                            item,
                                            long.class,
                                            long.class,
                                            int.class,
                                            continuation
                                        })
                                && m.getReturnType() == Object.class,
                "stream interceptor");
        Class<?> range = reflection.type("com.xuncorp.voxzen.cast.HttpRangeBassStream"),
                owner = reflection.type("com.xuncorp.voxzen.cast.HttpRangeStreamOwner");
        createStream =
                HostReflection.uniqueMethod(
                        range,
                        m ->
                                Arrays.equals(
                                                m.getParameterTypes(),
                                                new Class<?>[] {String.class, int.class, owner})
                                        && m.getReturnType() == Object.class,
                        "range stream factory");
        List<Holder> found = new ArrayList<>();
        for (Class<?> current = player;
                current != null && current != Object.class;
                current = current.getSuperclass()) {
            for (Field outer : current.getDeclaredFields()) {
                if (Modifier.isStatic(outer.getModifiers())
                        || outer.getType().isPrimitive()
                        || outer.getType().getName().startsWith("java.")) continue;
                for (Field nested : outer.getType().getDeclaredFields()) {
                    if (Modifier.isStatic(nested.getModifiers())
                            || nested.getType() != List.class
                            || !(nested.getGenericType() instanceof ParameterizedType generic))
                        continue;
                    if (generic.getActualTypeArguments().length == 1
                            && generic.getActualTypeArguments()[0] == interceptor) {
                        outer.setAccessible(true);
                        nested.setAccessible(true);
                        found.add(new Holder(outer, nested));
                    }
                }
            }
        }
        if (found.size() < 2 || found.size() > 4)
            throw new ReflectiveOperationException(
                    "Expected two to four stream interceptor owners, found " + found.size());
        holders = List.copyOf(found);
        controller.getMethod("setPlaybackQueue", List.class, int.class);
        for (String name : List.of("prepare", "play", "stop")) controller.getMethod(name);
        controller.getMethod("removeMediaItems", Array.newInstance(item, 0).getClass());
        for (String name :
                List.of("imageBitmapOwner", "onLoadedJob", "onCurrentMediaItemDataRefreshedJob"))
            service.getDeclaredField(name);
        if (!hasDeclaredField(service, "imageBitmapOwnerLock")
                && !hasDeclaredField(service, "imageDecodeMutex")) {
            throw new ReflectiveOperationException(
                    "Expected PlaybackService.imageBitmapOwnerLock or imageDecodeMutex");
        }
        if (!hasDeclaredField(service, "lyricsEmitter")
                && !hasDeclaredField(service, "lyricsClock")) {
            throw new ReflectiveOperationException(
                    "Expected PlaybackService.lyricsEmitter or lyricsClock");
        }
        NativePresentation.verify(reflection, service);
    }

    private static boolean hasDeclaredField(Class<?> type, String name) {
        try {
            type.getDeclaredField(name);
            return true;
        } catch (NoSuchFieldException ignored) {
            return false;
        }
    }

    private Method tryPlaybackCallback(Class<?> returns) throws Exception {
        try {
            return playbackCallback(returns);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    private Method playbackCallback(Class<?> returns) throws Exception {
        Method lambda =
                HostReflection.uniqueMethod(
                        service,
                        m ->
                                (m.getName().startsWith("lyricsEmitter$lambda$")
                                                || m.getName().startsWith("lyricsClock$lambda$"))
                                        && Modifier.isStatic(m.getModifiers())
                                        && m.getReturnType() == returns
                                        && Arrays.equals(
                                                m.getParameterTypes(), new Class<?>[] {service}),
                        "lyrics playback callback");
        String descriptor = "()" + returns.descriptorString();
        List<ClassFile.MemberRef> calls =
                reflection.classFile(service).method(lambda).instructions().stream()
                        .filter(
                                i ->
                                        i.member() != null
                                                && i.opcode() >= 182
                                                && i.opcode() <= 185
                                                && i.member()
                                                        .owner()
                                                        .equals(
                                                                basePlayer
                                                                        .getName()
                                                                        .replace('.', '/'))
                                                && i.member().descriptor().equals(descriptor))
                        .map(ClassFile.Instruction::member)
                        .distinct()
                        .toList();
        return reflection.referencedMethod(only(calls, "playback callback target"));
    }

    static <T> T only(List<T> matches, String label) throws ReflectiveOperationException {
        if (matches.size() != 1)
            throw new ReflectiveOperationException(
                    "Expected unique " + label + ", found " + matches.size());
        return matches.getFirst();
    }
}
