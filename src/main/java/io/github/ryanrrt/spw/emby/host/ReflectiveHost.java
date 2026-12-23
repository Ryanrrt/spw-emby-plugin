package io.github.ryanrrt.spw.emby.host;

import io.github.ryanrrt.spw.emby.model.EmbyModels.Song;
import io.github.ryanrrt.spw.emby.model.EmbyUri;
import io.github.ryanrrt.spw.emby.net.EmbyClient;
import io.github.ryanrrt.spw.emby.stream.LoopbackServer;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

/** 动态适配宿主原生播放能力；仅在串行宿主线程调用，不修改全局音源注册表。 */
public final class ReflectiveHost implements HostAdapter {
    private final String version;
    private final ClassLoader loader;
    private Object controller, player, proxy, service;
    private NativePresentation presentation;
    private final java.util.concurrent.atomic.AtomicLong metadataEpoch =
            new java.util.concurrent.atomic.AtomicLong();
    private final Object metadataCommitLock = new Object();
    private java.util.concurrent.FutureTask<Boolean> metadataTask;
    private Object pendingRevision;
    private String pendingLocation;

    private static final class Revision {
        final Object item, loaded, refreshed;

        Revision(Object item, Object loaded, Object refreshed) {
            this.item = item;
            this.loaded = loaded;
            this.refreshed = refreshed;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Revision r
                    && item == r.item
                    && loaded == r.loaded
                    && refreshed == r.refreshed;
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(item)
                    ^ System.identityHashCode(loaded)
                    ^ System.identityHashCode(refreshed);
        }
    }

    private Class<?> itemType, interceptorType;
    private Constructor<?> itemConstructor;
    private Method mediaId, location, currentItem, create, box;
    private Method isPlaying, monitorIsPlaying, stateFlowValue, positionMs, playerState, sourceItem;
    private Object monitorInstance;
    private Field playbackSourceHolder, playbackSource, lyricsLoaderField, lyricsLoaderJobField;
    private Object rangeFactory, owner;
    private volatile LoopbackServer streams;
    private volatile Function<String, String> streamResolver;
    private volatile boolean closed;
    private final List<Slot> slots = new ArrayList<>();
    private final List<Object> ownedItems = new ArrayList<>();

    private record Slot(Object holder, Field field) {}

    public ReflectiveHost(String version, ClassLoader loader) {
        this.version = version;
        this.loader = loader;
    }

    private Class<?> type(String name) throws ClassNotFoundException {
        return Class.forName(name, false, loader);
    }

    @Override
    public void check() throws Exception {
        HostBindings bindings = new HostBindings(loader);
        itemType = bindings.item;
        itemConstructor = bindings.itemConstructor;
        mediaId = bindings.mediaId;
        location = bindings.location;
        interceptorType = bindings.interceptor;
        Class<?> ctrl = bindings.controller;
        Class<?> range = bindings.createStream.getDeclaringClass();
        Class<?> ownerType =
                bindings.reflection.type("com.xuncorp.voxzen.cast.HttpRangeStreamOwner");
        create = bindings.createStream;
        rangeFactory = range.getField("INSTANCE").get(null);
        owner = ownerType.getField("MusicVideo").get(null);
        box = type("kotlin.Result").getMethod("box-impl", Object.class);
        controller = ctrl.getField("INSTANCE").get(null);
        Field serviceField = ctrl.getDeclaredField("service");
        serviceField.setAccessible(true);
        service = serviceField.get(null);
        player = service.getClass().getMethod("getPlayer").invoke(service);
        if (!bindings.player.isInstance(player))
            throw new IllegalStateException("Unsupported player implementation");
        currentItem = bindings.currentItem;
        isPlaying = bindings.isPlaying;
        monitorInstance = bindings.monitorInstance;
        monitorIsPlaying = bindings.monitorIsPlaying;
        stateFlowValue = bindings.stateFlowValue;
        positionMs = bindings.position;
        playerState = bindings.playerState;
        playbackSourceHolder = bindings.playbackSourceHolder;
        playbackSource = bindings.playbackSource;
        sourceItem = bindings.sourceItem;
        try {
            lyricsLoaderField = service.getClass().getDeclaredField("lyricsLoader");
            lyricsLoaderField.setAccessible(true);
            lyricsLoaderJobField = lyricsLoaderField.getType().getDeclaredField("job");
            lyricsLoaderJobField.setAccessible(true);
        } catch (NoSuchFieldException ignored) {
            lyricsLoaderField = null;
            lyricsLoaderJobField = null;
        }
        slots.clear();
        for (var holder : bindings.holders) {
            Object instance = holder.holder().get(player);
            if (instance == null
                    || !(holder.list().get(instance) instanceof List<?> list)
                    || list.stream().anyMatch(x -> !interceptorType.isInstance(x)))
                throw new IllegalStateException("Unsupported stream interceptor list");
            slots.add(new Slot(instance, holder.list()));
        }
        System.out.println("[SPW Emby] Dynamic host capabilities verified: " + version);
    }

    private static Object field(Object o, String name) throws Exception {
        Field f = o.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(o);
    }

    @Override
    public void attachStreamResolver(Function<String, String> resolver) throws Exception {
        if (closed) return;
        if (controller == null) check();
        this.streamResolver = resolver;
        ensureProxyInstalled();
    }

    private void ensureProxyInstalled() throws Exception {
        if (proxy == null) {
            proxy =
                    Proxy.newProxyInstance(
                            interceptorType.getClassLoader(),
                            new Class<?>[] {interceptorType},
                            (p, m, args) -> {
                                if (m.getDeclaringClass() == Object.class)
                                    return switch (m.getName()) {
                                        case "equals" -> p == args[0];
                                        case "hashCode" -> System.identityHashCode(p);
                                        default -> "spw-emby-interceptor";
                                    };
                                if ("canReopenIndependently".equals(m.getName())) {
                                    if (!closed && args != null && args.length == 1 && args[0] != null) {
                                        String raw = (String) location.invoke(args[0]);
                                        if (isOwnedLocation(raw)) return Boolean.TRUE;
                                    }
                                    return m.isDefault()
                                            ? InvocationHandler.invokeDefault(p, m, args)
                                            : Boolean.FALSE;
                                }
                                if (m.isDefault()) {
                                    return InvocationHandler.invokeDefault(p, m, args);
                                }
                                if (closed || args == null || args.length != 6) return null;
                                String rawLocation = (String) location.invoke(args[1]);
                                String targetUrl = resolveStreamTarget(rawLocation);
                                if (targetUrl == null) return null;
                                if (((Long) args[2]) != 0L || ((Long) args[3]) != 0L) return null;
                                Object result =
                                        create.invoke(rangeFactory, targetUrl, args[4], owner);
                                return box.invoke(null, result);
                            });
        }
        try {
            for (Slot s : slots) {
                List<?> existing = (List<?>) s.field.get(s.holder);
                if (!existing.isEmpty() && existing.getFirst() == proxy) continue;
                List<Object> copy = new CopyOnWriteArrayList<>();
                // 插入到索引 0，排在 SPW 内置 HttpRangeStreamInterceptor 之前，避免虚拟 https://spw-emby.local 被公网 DNS 抢先截获
                copy.add(proxy);
                for (Object item : existing) {
                    if (item != proxy) copy.add(item);
                }
                s.field.set(s.holder, copy);
            }
        } catch (Exception e) {
            removeProxy();
            throw e;
        }
    }

    private String resolveStreamTarget(String rawLocation) {
        if (rawLocation == null) return null;
        LoopbackServer active = streams;
        if (active != null && active.owns(rawLocation)) return rawLocation;
        if (EmbyUri.isEmbyUri(rawLocation)) {
            Function<String, String> resolver = streamResolver;
            if (resolver != null) return resolver.apply(rawLocation);
        }
        return null;
    }

    private boolean isOwnedLocation(String url) {
        if (url == null) return false;
        LoopbackServer active = streams;
        if (active != null && active.owns(url)) return true;
        return EmbyUri.isEmbyUri(url);
    }

    @Override
    public void play(List<Song> songs, int index, String identity, LoopbackServer server)
            throws Exception {
        if (closed) throw new IllegalStateException("插件已停用");
        if (songs.isEmpty() || index < 0 || index >= songs.size())
            throw new IllegalArgumentException("请选择歌曲");
        if (controller == null) check();
        streams = server;
        ensureProxyInstalled();
        List<Object> items = new ArrayList<>(songs.size());
        for (Song song : songs) {
            String albumArtist = song.albumArtist().isBlank() ? song.artist() : song.albumArtist();
            items.add(
                    itemConstructor.newInstance(
                            EmbyUri.trackId(identity, song.id()),
                            song.title(),
                            song.artist(),
                            song.album(),
                            albumArtist,
                            EmbyUri.songUri(identity, song.id())));
        }
        controller
                .getClass()
                .getMethod("setPlaybackQueue", List.class, int.class)
                .invoke(controller, items, index);
        ownedItems.clear();
        ownedItems.addAll(items);
        controller.getClass().getMethod("prepare").invoke(controller);
        controller.getClass().getMethod("play").invoke(controller);
        System.out.println(
                "[SPW Emby] Native queue submitted: count=" + items.size() + ", index=" + index);
    }

    private void removeProxy() throws Exception {
        Exception failure = null;
        for (Slot s : slots)
            try {
                List<Object> remaining =
                        new CopyOnWriteArrayList<>((List<?>) s.field.get(s.holder));
                remaining.removeIf(o -> o == proxy);
                s.field.set(s.holder, remaining);
            } catch (Exception e) {
                failure = e;
            }
        proxy = null;
        if (failure != null) throw failure;
    }

    @Override
    public String currentLocation() throws Exception {
        if (closed || (streams == null && streamResolver == null)) return null;
        Object item = currentItem.invoke(player);
        if (item == null) return null;
        String url = (String) location.invoke(item);
        if (!isOwnedLocation(url)) return null;
        Class<?> jobType = type("kotlinx.coroutines.Job");
        for (String name : new String[] {"onLoadedJob", "onCurrentMediaItemDataRefreshedJob"}) {
            Object job = field(service, name);
            if (job != null && !(Boolean) jobType.getMethod("isCompleted").invoke(job)) return null;
        }
        if (lyricsLoaderField != null && lyricsLoaderJobField != null) {
            Object loaderObj = lyricsLoaderField.get(service);
            if (loaderObj != null) {
                Object job = lyricsLoaderJobField.get(loaderObj);
                if (job != null && !(Boolean) jobType.getMethod("isCompleted").invoke(job))
                    return null;
            }
        }
        return url;
    }

    private boolean readIsPlaying() throws Exception {
        if (isPlaying != null) return (boolean) isPlaying.invoke(player);
        Object flow = monitorIsPlaying.invoke(monitorInstance);
        return Boolean.TRUE.equals(stateFlowValue.invoke(flow));
    }

    private Object readPlaybackSource() throws Exception {
        if (playbackSourceHolder != null) {
            Object holder = playbackSourceHolder.get(player);
            return holder == null ? null : playbackSource.get(holder);
        }
        return playbackSource.get(player);
    }

    @Override
    public PlaybackSnapshot playbackSnapshot() throws Exception {
        if (closed || player == null || playbackSource == null) return null;
        Object item = currentItem.invoke(player);
        Object source = readPlaybackSource();
        if (item == null || source == null || sourceItem.invoke(source) != item) return null;
        String url = (String) location.invoke(item);
        boolean playing = readIsPlaying();
        long position = (long) positionMs.invoke(player);
        String state = ((Enum<?>) playerState.invoke(player)).name();
        if (item != currentItem.invoke(player) || source != readPlaybackSource()) return null;
        boolean ended = state.equals("Ended") || state.equals("Idle");
        return new PlaybackSnapshot(url, source, !ended && playing && state.equals("Ready"), position, ended);
    }

    @Override
    public Object metadataRevision() throws Exception {
        return service == null
                ? null
                : new Revision(
                        currentItem.invoke(player),
                        field(service, "onLoadedJob"),
                        field(service, "onCurrentMediaItemDataRefreshedJob"));
    }

    @Override
    public void invalidateMetadata() {
        synchronized (metadataCommitLock) {
            metadataEpoch.incrementAndGet();
        }
    }

    @Override
    public boolean publishMetadata(String url, Object revision, byte[] cover, String lyrics)
            throws Exception {
        if (!url.equals(currentLocation())) return false;
        if (metadataTask != null) {
            if (!metadataTask.isDone()) return false;
            boolean applied = metadataTask.get();
            metadataTask = null;
            if (applied && url.equals(pendingLocation) && Objects.equals(revision, pendingRevision))
                return true;
        }
        if (presentation == null) presentation = new NativePresentation(loader, service);
        long generation = metadataEpoch.get();
        NativePresentation target = presentation;
        NativePresentation.Prepared prepared = target.prepare(cover, lyrics);
        pendingLocation = url;
        pendingRevision = revision;
        Object itemNow = currentItem.invoke(player);
        String itemId = itemNow == null ? null : (String) mediaId.invoke(itemNow);
        metadataTask =
                new java.util.concurrent.FutureTask<>(
                        () -> {
                            NativePresentation.Current valid =
                                    () ->
                                            !closed
                                                    && metadataEpoch.get() == generation
                                                    && url.equals(currentLocation())
                                                    && Objects.equals(revision, metadataRevision());
                            try {
                                synchronized (metadataCommitLock) {
                                    if (!valid.check()) return false;
                                    return target.publish(prepared, itemNow, itemId, valid);
                                }
                            } finally {
                                prepared.close();
                            }
                        });
        try {
            dispatchMain(metadataTask);
        } catch (Exception e) {
            prepared.close();
            metadataTask = null;
            throw e;
        }
        return false;
    }

    private void dispatchMain(Runnable task) throws Exception {
        Object dispatcher =
                type("kotlinx.coroutines.Dispatchers").getMethod("getMain").invoke(null);
        Object context =
                type("kotlin.coroutines.EmptyCoroutineContext").getField("INSTANCE").get(null);
        type("kotlinx.coroutines.CoroutineDispatcher")
                .getMethod("dispatch", type("kotlin.coroutines.CoroutineContext"), Runnable.class)
                .invoke(dispatcher, context, task);
    }

    @Override
    public void detach() throws Exception {
        invalidateMetadata();
        metadataTask = null;
        try {
            NativePresentation oldPresentation = presentation;
            presentation = null;
            if (oldPresentation != null)
                dispatchMain(
                        () -> {
                            synchronized (metadataCommitLock) {
                                try {
                                    oldPresentation.clearOwned();
                                } catch (Exception e) {
                                    System.err.println("[SPW Emby] Native metadata cleanup failed");
                                }
                            }
                        });
            if (controller != null && (streams != null || streamResolver != null)) {
                Object current = currentItem.invoke(player);
                if (current != null && isOwnedLocation((String) location.invoke(current)))
                    controller.getClass().getMethod("stop").invoke(controller);
                if (!ownedItems.isEmpty()) {
                    Object array = Array.newInstance(itemType, ownedItems.size());
                    for (int i = 0; i < ownedItems.size(); i++)
                        Array.set(array, i, ownedItems.get(i));
                    controller
                            .getClass()
                            .getMethod("removeMediaItems", array.getClass())
                            .invoke(controller, array);
                }
            }
        } finally {
            streams = null;
            streamResolver = null;
            ownedItems.clear();
            if (proxy != null) removeProxy();
        }
    }

    @Override
    public void close() throws Exception {
        closed = true;
        detach();
    }
}
