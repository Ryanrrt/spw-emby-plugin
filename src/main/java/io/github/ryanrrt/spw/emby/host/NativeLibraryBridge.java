package io.github.ryanrrt.spw.emby.host;

import io.github.ryanrrt.spw.emby.sync.NativeLibraryPort;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.*;

/**
 * 通过动态 Metadata 与 Room SQL 字节码特征绑定 SPW 原生 Room 数据库与 Repo，
 * 不硬编码任何混淆名；用于将 Emby 曲库/艺术家/歌单导入 SPW 原生界面并读取本地变更。
 */
public final class NativeLibraryBridge implements NativeLibraryPort {
    private static final long SUSPEND_TIMEOUT_SECONDS = 30;

    private final ClassLoader loader;
    private final Bindings b;
    private volatile Object database;
    private volatile Object trackDao, artistDao, playlistDao;
    private volatile Object trackRepo, artistRepo, playlistRepo;
    private volatile Object repoService;

    static final class Bindings {
        final Class<?> voxzenDatabase, appDatabase, appDatabaseImpl;
        final Class<?> trackType, trackUpdateType, artistType, artistUpdateType, playlistType, playlistUpdateType, trackInPlaylistType, replayGainType;
        final Class<?> trackDaoType, artistDaoType, playlistDaoType;
        final Class<?> trackRepoType, artistRepoType, playlistRepoType, repoServiceType;
        final Class<?> continuationType, flowType, flowKtType, intrinsicsKtType, emptyContextType, function1Type;

        final Method getDatabase;
        final Method dbTrackDao, dbArtistDao, dbPlaylistDao;
        final Method trackRepoInstance, artistRepoInstance, playlistRepoInstance;
        final Field repoServiceInstance;
        final Method repoServiceRebuild;
        final Method flowFirst, coroutineSuspended;
        final Field emptyContextInstance;
        final Object kotlinUnit;

        final Constructor<?> trackCtor, trackUpdateCtor, artistCtor, artistUpdateCtor, playlistUpdateCtor, replayGainCtor;
        final Object emptyReplayGain;

        final Method trackDaoInsertOrIgnore, trackDaoUpdate, trackDaoGetAllFlow;
        final Method trackRepoDeleteIds;

        final Field artistCoverUpdateAdapterField;
        final Method adapterHandleMultiple, dbUtilPerformSuspending;
        final Method artistDaoGetAllFlow, artistRepoGetAllFlow, artistSummaryUnwrap;
        final Method artistRepoUpdateFavorite;

        final Method playlistDaoInsertImported, playlistDaoUpdateMetadata, playlistDaoInsertTracks, playlistDaoDeleteTracks, playlistDaoDeleteRows;
        final Method playlistDaoGetOrderedTracksFlow;
        final Method playlistRepoQueryAllFlow;

        Bindings(ClassLoader loader) throws Exception {
            appDatabase = Class.forName("com.xuncorp.voxzen.data.AppDatabase", false, loader);
            appDatabaseImpl = Class.forName("com.xuncorp.voxzen.data.AppDatabase_Impl", false, loader);
            HostReflection r = new HostReflection(loader, appDatabase);

            voxzenDatabase = r.type("com.xuncorp.voxzen.data.VoxzenDatabase");
            getDatabase =
                    HostReflection.uniqueMethod(
                            voxzenDatabase,
                            m ->
                                    Modifier.isPublic(m.getModifiers())
                                            && Modifier.isStatic(m.getModifiers())
                                            && m.getParameterCount() == 0
                                            && m.getReturnType() == appDatabase,
                            "VoxzenDatabase.getDatabase");

            trackType = r.type("com.xuncorp.voxzen.data.entity.Track");
            trackUpdateType = r.type("com.xuncorp.voxzen.data.update.TrackUpdate");
            artistType = r.type("com.xuncorp.voxzen.data.entity.Artist");
            artistUpdateType = r.type("com.xuncorp.voxzen.data.update.ArtistUpdate");
            playlistType = r.type("com.xuncorp.voxzen.data.entity.Playlist");
            playlistUpdateType = tryType(r, "com.xuncorp.voxzen.data.entity.PlaylistUpdate");
            trackInPlaylistType = r.type("com.xuncorp.voxzen.data.entity.TrackInPlaylist");
            replayGainType = r.type("com.xuncorp.voxzen.data.entity.ReplayGain");

            trackDaoType = r.type("com.xuncorp.voxzen.data.dao.TrackDao");
            artistDaoType = r.type("com.xuncorp.voxzen.data.dao.ArtistDao");
            playlistDaoType = r.type("com.xuncorp.voxzen.data.dao.PlaylistDao");

            trackRepoType = r.type("com.xuncorp.voxzen.data.repo.TrackRepo");
            artistRepoType = r.type("com.xuncorp.voxzen.data.repo.ArtistRepo");
            playlistRepoType = r.type("com.xuncorp.voxzen.data.repo.PlaylistRepo");
            repoServiceType = Class.forName("com.xuncorp.voxzen.service.RepoService", false, loader);
            repoServiceInstance = repoServiceType.getField("INSTANCE");
            repoServiceInstance.setAccessible(true);
            repoServiceRebuild = repoServiceType.getMethod("rebuildMusicLibrary");
            repoServiceRebuild.setAccessible(true);

            continuationType = Class.forName("kotlin.coroutines.Continuation", false, loader);
            flowType = Class.forName("kotlinx.coroutines.flow.Flow", false, loader);
            flowKtType = Class.forName("kotlinx.coroutines.flow.FlowKt", false, loader);
            intrinsicsKtType =
                    Class.forName("kotlin.coroutines.intrinsics.IntrinsicsKt", false, loader);
            emptyContextType =
                    Class.forName("kotlin.coroutines.EmptyCoroutineContext", false, loader);
            function1Type = Class.forName("kotlin.jvm.functions.Function1", false, loader);
            Field unitField = Class.forName("kotlin.Unit", false, loader).getField("INSTANCE");
            unitField.setAccessible(true);
            kotlinUnit = unitField.get(null);

            flowFirst = flowKtType.getMethod("first", flowType, continuationType);
            flowFirst.setAccessible(true);
            coroutineSuspended = intrinsicsKtType.getMethod("getCOROUTINE_SUSPENDED");
            coroutineSuspended.setAccessible(true);
            emptyContextInstance = emptyContextType.getField("INSTANCE");
            emptyContextInstance.setAccessible(true);

            dbTrackDao = abstractDaoGetter(appDatabase, trackDaoType);
            dbArtistDao = abstractDaoGetter(appDatabase, artistDaoType);
            dbPlaylistDao = abstractDaoGetter(appDatabase, playlistDaoType);

            trackRepoInstance = repoSingletonGetter(trackRepoType);
            artistRepoInstance = repoSingletonGetter(artistRepoType);
            playlistRepoInstance = repoSingletonGetter(playlistRepoType);

            trackCtor =
                    trackType.getConstructor(
                            String.class,
                            String.class,
                            String.class,
                            String.class,
                            String.class,
                            String.class,
                            int.class,
                            int.class,
                            boolean.class,
                            int.class,
                            int.class,
                            String.class,
                            boolean.class,
                            long.class,
                            long.class,
                            long.class,
                            int.class,
                            long.class,
                            int.class,
                            int.class,
                            float.class,
                            replayGainType,
                            String.class);
            trackUpdateCtor =
                    trackUpdateType.getConstructor(
                            String.class,
                            String.class,
                            String.class,
                            String.class,
                            String.class,
                            String.class,
                            int.class,
                            int.class,
                            String.class,
                            boolean.class,
                            long.class,
                            long.class,
                            long.class,
                            int.class,
                            long.class,
                            int.class,
                            int.class,
                            float.class,
                            replayGainType);
            artistCtor =
                    artistType.getConstructor(
                            String.class,
                            boolean.class,
                            String.class,
                            long.class,
                            int.class,
                            String.class,
                            String.class,
                            boolean.class,
                            boolean.class);
            artistUpdateCtor =
                    artistUpdateType.getConstructor(
                            String.class, boolean.class, String.class, long.class, int.class);
            playlistUpdateCtor =
                    playlistUpdateType == null
                            ? null
                            : playlistUpdateType.getConstructor(
                                    String.class, String.class, String.class);
            replayGainCtor = replayGainType.getConstructor();
            trackCtor.setAccessible(true);
            trackUpdateCtor.setAccessible(true);
            artistCtor.setAccessible(true);
            artistUpdateCtor.setAccessible(true);
            if (playlistUpdateCtor != null) playlistUpdateCtor.setAccessible(true);
            replayGainCtor.setAccessible(true);
            emptyReplayGain = replayGainCtor.newInstance();

            Class<?> trackDaoImpl = findDaoImpl(r, appDatabaseImpl, trackDaoType, loader);
            Class<?> artistDaoImpl = findDaoImpl(r, appDatabaseImpl, artistDaoType, loader);
            Class<?> playlistDaoImpl = findDaoImpl(r, appDatabaseImpl, playlistDaoType, loader);

            trackDaoInsertOrIgnore =
                    findListSuspendMethod(trackDaoType, trackType, continuationType, "TrackDao.insertOrIgnore");
            trackDaoUpdate =
                    findListSuspendMethod(trackDaoType, trackUpdateType, continuationType, "TrackDao.update");
            trackDaoGetAllFlow =
                    findFlowMethodBySql(
                            r, trackDaoType, trackDaoImpl, 0, "SELECT * FROM Track", true, "TrackDao.getAllFlow");
            trackRepoDeleteIds =
                    HostReflection.uniqueMethod(
                            trackRepoType,
                            m ->
                                    Modifier.isPublic(m.getModifiers())
                                            && !Modifier.isStatic(m.getModifiers())
                                            && Arrays.equals(
                                                    m.getParameterTypes(),
                                                    new Class<?>[] {
                                                        List.class, appDatabase, continuationType
                                                    }),
                            "TrackRepo.deleteIds");

            artistCoverUpdateAdapterField = findArtistCoverUpdateAdapterField(r, artistDaoImpl, loader);
            Class<?> adapterType =
                    Class.forName("androidx.room.EntityDeleteOrUpdateAdapter", false, loader);
            Class<?> sqliteConnType =
                    Class.forName("androidx.sqlite.SQLiteConnection", false, loader);
            adapterHandleMultiple =
                    adapterType.getMethod("handleMultiple", sqliteConnType, Iterable.class);
            adapterHandleMultiple.setAccessible(true);
            Class<?> roomDbType = Class.forName("androidx.room.RoomDatabase", false, loader);
            Class<?> dbUtilType = Class.forName("androidx.room.util.DBUtil", false, loader);
            dbUtilPerformSuspending =
                    dbUtilType.getMethod(
                            "performSuspending",
                            roomDbType,
                            boolean.class,
                            boolean.class,
                            function1Type,
                            continuationType);
            dbUtilPerformSuspending.setAccessible(true);
            Method daoArtistsFlow =
                    tryFlowMethodBySql(
                            r, artistDaoType, artistDaoImpl, 0, "SELECT * FROM Artist", true);
            if (daoArtistsFlow != null) {
                // SPW 1.20.x: ArtistDao 直接暴露 Flow<List<Artist>>
                artistDaoGetAllFlow = daoArtistsFlow;
                artistRepoGetAllFlow = null;
                artistSummaryUnwrap = null;
            } else {
                // SPW 1.21.0+: ArtistRepo 暴露 Flow<List<ArtistSummary>>，包装类含唯一返回 Artist 的零参 getter
                ArtistFlowBinding repoArtists =
                        findArtistRepoFlow(artistRepoType, flowType, artistType);
                artistDaoGetAllFlow = null;
                artistRepoGetAllFlow = repoArtists.flowMethod();
                artistSummaryUnwrap = repoArtists.unwrapArtist();
            }
            artistRepoUpdateFavorite =
                    HostReflection.uniqueMethod(
                            artistRepoType,
                            m ->
                                    Modifier.isPublic(m.getModifiers())
                                            && !Modifier.isStatic(m.getModifiers())
                                            && Arrays.equals(
                                                    m.getParameterTypes(),
                                                    new Class<?>[] {
                                                        String.class,
                                                        boolean.class,
                                                        continuationType
                                                    }),
                            "ArtistRepo.updateIsFavorite");

            playlistDaoInsertImported =
                    HostReflection.uniqueMethod(
                            playlistDaoType,
                            m ->
                                    !Modifier.isStatic(m.getModifiers())
                                            && Arrays.equals(
                                                    m.getParameterTypes(),
                                                    new Class<?>[] {
                                                        String.class,
                                                        String.class,
                                                        List.class,
                                                        continuationType
                                                    }),
                            "PlaylistDao.insertImportedPlaylist");
            playlistDaoUpdateMetadata =
                    playlistUpdateType == null
                            ? null
                            : HostReflection.uniqueMethod(
                                    playlistDaoType,
                                    m ->
                                            !Modifier.isStatic(m.getModifiers())
                                                    && Arrays.equals(
                                                            m.getParameterTypes(),
                                                            new Class<?>[] {
                                                                playlistUpdateType,
                                                                continuationType
                                                            }),
                                    "PlaylistDao.update(PlaylistUpdate)");
            playlistDaoInsertTracks =
                    HostReflection.uniqueMethod(
                            playlistDaoType,
                            m ->
                                    !Modifier.isStatic(m.getModifiers())
                                            && Arrays.equals(
                                                    m.getParameterTypes(),
                                                    new Class<?>[] {
                                                        List.class, playlistType, continuationType
                                                    }),
                            "PlaylistDao.insertTracksToPlaylist");
            playlistDaoDeleteTracks =
                    HostReflection.uniqueMethod(
                            playlistDaoType,
                            m ->
                                    !Modifier.isStatic(m.getModifiers())
                                            && Arrays.equals(
                                                    m.getParameterTypes(),
                                                    new Class<?>[] {
                                                        List.class, String.class, continuationType
                                                    }),
                            "PlaylistDao.deleteTracksFromPlaylist");
            Class<?> playlistArrayType = Array.newInstance(playlistType, 0).getClass();
            playlistDaoDeleteRows =
                    findPlaylistDeleteRows(r, playlistDaoType, playlistDaoImpl, playlistArrayType, continuationType);
            playlistDaoGetOrderedTracksFlow =
                    findFlowMethodBySql(
                            r,
                            playlistDaoType,
                            playlistDaoImpl,
                            1,
                            "FROM PlaylistTrack PT",
                            false,
                            "PlaylistDao.getOrderedTracksByIdFlow");
            playlistRepoQueryAllFlow =
                    HostReflection.uniqueMethod(
                            playlistRepoType,
                            m ->
                                    Modifier.isPublic(m.getModifiers())
                                            && !Modifier.isStatic(m.getModifiers())
                                            && m.getParameterCount() == 0
                                            && m.getReturnType() == flowType,
                            "PlaylistRepo.queryAllFlow");
        }

        private static Method abstractDaoGetter(Class<?> db, Class<?> daoType)
                throws ReflectiveOperationException {
            return HostReflection.uniqueMethod(
                    db,
                    m ->
                            Modifier.isAbstract(m.getModifiers())
                                    && m.getParameterCount() == 0
                                    && m.getReturnType() == daoType,
                    "AppDatabase." + daoType.getSimpleName());
        }

        private static Method repoSingletonGetter(Class<?> repoType)
                throws ReflectiveOperationException {
            List<Method> matches = new ArrayList<>();
            for (Class<?> inner : repoType.getDeclaredClasses()) {
                for (Method m : inner.getDeclaredMethods()) {
                    if (Modifier.isPublic(m.getModifiers())
                            && m.getParameterCount() == 0
                            && m.getReturnType() == repoType) {
                        m.setAccessible(true);
                        matches.add(m);
                    }
                }
            }
            if (matches.size() != 1)
                throw new ReflectiveOperationException(
                        "Expected unique singleton getter on " + repoType.getName() + ", found " + matches.size());
            return matches.getFirst();
        }

        private static Class<?> findDaoImpl(
                HostReflection r, Class<?> dbImpl, Class<?> daoIface, ClassLoader loader)
                throws Exception {
            Set<Class<?>> found = new LinkedHashSet<>();
            for (ClassFile.Member m : r.classFile(dbImpl).methods()) {
                for (ClassFile.Instruction ins : m.instructions()) {
                    if (ins.opcode() == 187 && ins.operand() instanceof String cn) {
                        Class<?> cand = Class.forName(cn.replace('/', '.'), false, loader);
                        if (daoIface.isAssignableFrom(cand)) found.add(cand);
                    }
                }
            }
            if (found.size() != 1)
                throw new ReflectiveOperationException(
                        "Expected unique DAO impl for " + daoIface.getName() + ", found " + found.size());
            return found.iterator().next();
        }

        private static Method findListSuspendMethod(
                Class<?> daoIface, Class<?> elementType, Class<?> contType, String label)
                throws ReflectiveOperationException {
            return HostReflection.uniqueMethod(
                    daoIface,
                    m -> {
                        if (Modifier.isStatic(m.getModifiers())) return false;
                        Class<?>[] pts = m.getParameterTypes();
                        if (pts.length != 2 || pts[0] != List.class || pts[1] != contType)
                            return false;
                        Type g0 = m.getGenericParameterTypes()[0];
                        return g0 instanceof ParameterizedType pt
                                && pt.getActualTypeArguments().length == 1
                                && pt.getActualTypeArguments()[0] == elementType;
                    },
                    label);
        }

        private static Method findFlowMethodBySql(
                HostReflection r,
                Class<?> daoIface,
                Class<?> daoImpl,
                int paramCount,
                String sqlPattern,
                boolean exact,
                String label)
                throws Exception {
            ClassFile cf = r.classFile(daoImpl);
            List<Method> matches = new ArrayList<>();
            for (Method m : daoIface.getDeclaredMethods()) {
                if (Modifier.isStatic(m.getModifiers())
                        || m.getParameterCount() != paramCount
                        || !m.getReturnType().getName().equals("kotlinx.coroutines.flow.Flow"))
                    continue;
                Method implMethod = daoImpl.getDeclaredMethod(m.getName(), m.getParameterTypes());
                boolean hasSql =
                        cf.method(implMethod).instructions().stream()
                                .map(ClassFile.Instruction::operand)
                                .filter(String.class::isInstance)
                                .map(String.class::cast)
                                .anyMatch(
                                        s ->
                                                exact
                                                        ? s.trim().equalsIgnoreCase(sqlPattern)
                                                        : s.contains(sqlPattern));
                if (hasSql) {
                    m.setAccessible(true);
                    matches.add(m);
                }
            }
            if (matches.size() != 1)
                throw new ReflectiveOperationException(
                        "Expected unique " + label + ", found " + matches.size());
            return matches.getFirst();
        }

        private record ArtistFlowBinding(Method flowMethod, Method unwrapArtist) {}

        private static Class<?> tryType(HostReflection r, String name) {
            try {
                return r.type(name);
            } catch (Exception ignored) {
                return null;
            }
        }

        private static Method tryFlowMethodBySql(
                HostReflection r,
                Class<?> daoIface,
                Class<?> daoImpl,
                int paramCount,
                String sqlPattern,
                boolean exact)
                throws Exception {
            try {
                return findFlowMethodBySql(
                        r, daoIface, daoImpl, paramCount, sqlPattern, exact, "optional");
            } catch (ReflectiveOperationException ignored) {
                return null;
            }
        }

        private static ArtistFlowBinding findArtistRepoFlow(
                Class<?> repoType, Class<?> flowType, Class<?> artistType)
                throws ReflectiveOperationException {
            List<ArtistFlowBinding> matches = new ArrayList<>();
            for (Method m : repoType.getDeclaredMethods()) {
                if (!Modifier.isPublic(m.getModifiers())
                        || Modifier.isStatic(m.getModifiers())
                        || m.getParameterCount() != 0
                        || m.getReturnType() != flowType) continue;
                if (!(m.getGenericReturnType() instanceof ParameterizedType flowPt)) continue;
                Type[] flowArgs = flowPt.getActualTypeArguments();
                if (flowArgs.length != 1
                        || !(flowArgs[0] instanceof ParameterizedType listPt)
                        || listPt.getRawType() != List.class) continue;
                Type[] listArgs = listPt.getActualTypeArguments();
                if (listArgs.length != 1 || !(listArgs[0] instanceof Class<?> elemType)) continue;
                if (elemType == artistType) {
                    m.setAccessible(true);
                    matches.add(new ArtistFlowBinding(m, null));
                } else {
                    List<Method> getters =
                            Arrays.stream(elemType.getDeclaredMethods())
                                    .filter(
                                            gm ->
                                                    !gm.isSynthetic()
                                                            && Modifier.isPublic(gm.getModifiers())
                                                            && !Modifier.isStatic(gm.getModifiers())
                                                            && gm.getParameterCount() == 0
                                                            && gm.getReturnType() == artistType)
                                    .toList();
                    if (getters.size() == 1) {
                        m.setAccessible(true);
                        Method unwrap = getters.getFirst();
                        unwrap.setAccessible(true);
                        matches.add(new ArtistFlowBinding(m, unwrap));
                    }
                }
            }
            if (matches.size() != 1) {
                throw new ReflectiveOperationException(
                        "Expected unique ArtistRepo Flow<List<Artist|Summary>>, found "
                                + matches.size());
            }
            return matches.getFirst();
        }

        private static Method findPlaylistDeleteRows(
                HostReflection r,
                Class<?> daoIface,
                Class<?> daoImpl,
                Class<?> playlistArrayType,
                Class<?> contType)
                throws Exception {
            ClassFile cf = r.classFile(daoImpl);
            List<Method> candidates =
                    Arrays.stream(daoIface.getDeclaredMethods())
                            .filter(
                                    m ->
                                            !Modifier.isStatic(m.getModifiers())
                                                    && Arrays.equals(
                                                            m.getParameterTypes(),
                                                            new Class<?>[] {
                                                                playlistArrayType, contType
                                                            }))
                            .toList();
            List<Method> deletes = new ArrayList<>();
            for (Method m : candidates) {
                Method implMethod = daoImpl.getDeclaredMethod(m.getName(), m.getParameterTypes());
                // Room 生成的 delete 方法通过 lambda 调 EntityDeleteOrUpdateAdapter（而非 EntityInsertAdapter）
                boolean callsDeleteOrUpdate = false;
                for (ClassFile.Member helper : cf.methods()) {
                    if (!helper.name().equals(implMethod.getName())) continue;
                    boolean usesDeleteAdapter =
                            helper.instructions().stream()
                                    .anyMatch(
                                            i ->
                                                    i.member() != null
                                                            && i.member()
                                                                    .owner()
                                                                    .equals(
                                                                            "androidx/room/EntityDeleteOrUpdateAdapter"));
                    if (usesDeleteAdapter) callsDeleteOrUpdate = true;
                }
                if (callsDeleteOrUpdate) {
                    m.setAccessible(true);
                    deletes.add(m);
                }
            }
            // 若同方法名有多个辅助 lambda，排除明确使用 EntityInsertAdapter 的那个
            if (deletes.size() != 1 && candidates.size() == 2) {
                deletes.clear();
                for (Method m : candidates) {
                    boolean isInsert =
                            cf.methods().stream()
                                    .filter(
                                            hm ->
                                                    hm.name().equals(m.getName())
                                                            && hm.descriptor()
                                                                    .contains(
                                                                            "SQLiteConnection"))
                                    .anyMatch(
                                            hm ->
                                                    hm.instructions().stream()
                                                            .anyMatch(
                                                                    i ->
                                                                            i.member() != null
                                                                                    && i.member()
                                                                                            .owner()
                                                                                            .equals(
                                                                                                    "androidx/room/EntityInsertAdapter")));
                    if (!isInsert) {
                        m.setAccessible(true);
                        deletes.add(m);
                    }
                }
            }
            if (deletes.size() != 1)
                throw new ReflectiveOperationException(
                        "Expected unique PlaylistDao.delete(Playlist[]), found " + deletes.size());
            return deletes.getFirst();
        }

        private static Field findArtistCoverUpdateAdapterField(
                HostReflection r, Class<?> artistDaoImpl, ClassLoader loader) throws Exception {
            String ownerSlash = artistDaoImpl.getName().replace('.', '/');
            ClassFile cf = r.classFile(artistDaoImpl);
            List<Field> matches = new ArrayList<>();
            for (ClassFile.Member m : cf.methods()) {
                if (!m.name().equals("<init>")) continue;
                String pendingInner = null;
                for (ClassFile.Instruction ins : m.instructions()) {
                    if (ins.opcode() == 187 && ins.operand() instanceof String cn) {
                        if (cn.startsWith(ownerSlash + "$")) pendingInner = cn;
                    } else if (ins.opcode() == 181
                            && ins.member() != null
                            && ins.member().owner().equals(ownerSlash)
                            && ins.member()
                                    .descriptor()
                                    .equals("Landroidx/room/EntityDeleteOrUpdateAdapter;")
                            && pendingInner != null) {
                        Class<?> inner = Class.forName(pendingInner.replace('/', '.'), false, loader);
                        boolean isCoverUpdate =
                                r.classFile(inner).methods().stream()
                                        .flatMap(im -> im.instructions().stream())
                                        .map(ClassFile.Instruction::operand)
                                        .filter(String.class::isInstance)
                                        .map(String.class::cast)
                                        .anyMatch(
                                                sql ->
                                                        sql.contains("UPDATE")
                                                                && sql.contains("`Artist`")
                                                                && sql.contains("`cover`")
                                                                && !sql.contains("`isFavorite`"));
                        if (isCoverUpdate) {
                            Field f = artistDaoImpl.getDeclaredField(ins.member().name());
                            f.setAccessible(true);
                            matches.add(f);
                        }
                        pendingInner = null;
                    }
                }
            }
            if (matches.size() != 1) {
                throw new ReflectiveOperationException(
                        "Expected unique Artist cover UPDATE adapter on "
                                + artistDaoImpl.getName()
                                + ", found "
                                + matches.size());
            }
            return matches.getFirst();
        }
    }

    public static void verify(ClassLoader loader) throws Exception {
        Bindings b = new Bindings(loader);
        if (!b.getDatabase.canAccess(null))
            throw new IllegalAccessException("VoxzenDatabase.getDatabase is not accessible");
        if (!b.flowFirst.canAccess(null))
            throw new IllegalAccessException("FlowKt.first is not accessible");
        if (!b.coroutineSuspended.canAccess(null))
            throw new IllegalAccessException("IntrinsicsKt.getCOROUTINE_SUSPENDED is not accessible");
        if (b.coroutineSuspended.invoke(null) == null)
            throw new IllegalStateException("IntrinsicsKt.getCOROUTINE_SUSPENDED returned null");
        if (!b.emptyContextInstance.canAccess(null) || b.emptyContextInstance.get(null) == null)
            throw new IllegalAccessException("EmptyCoroutineContext.INSTANCE is not accessible");
        // 实测用真实宿主字节码构造内存实体（验证所有非空参数与 getter 签名，不触碰数据库或音频引擎）
        Object sampleTrack =
                b.trackCtor.newInstance(
                        "spw-emby-verify",
                        "Verify",
                        "Artist",
                        "Album",
                        "Artist",
                        "",
                        2024,
                        1,
                        false,
                        0,
                        0,
                        "https://spw-emby.local/verify/song/1",
                        true,
                        0L,
                        0L,
                        0L,
                        0,
                        1000L,
                        16,
                        44100,
                        320f,
                        b.emptyReplayGain,
                        "");
        if (!"spw-emby-verify".equals(b.trackType.getMethod("getId").invoke(sampleTrack)))
            throw new IllegalStateException("Track sample verification failed");
        b.trackUpdateCtor.newInstance(
                "spw-emby-verify",
                "Verify",
                "Artist",
                "Album",
                "Artist",
                "",
                2024,
                1,
                "https://spw-emby.local/verify/song/1",
                true,
                0L,
                0L,
                0L,
                0,
                1000L,
                16,
                44100,
                320f,
                b.emptyReplayGain);
        Object sampleArtist =
                b.artistCtor.newInstance("Artist", true, "", 0L, 0, "", "", false, false);
        if (!"Artist".equals(b.artistType.getMethod("getName").invoke(sampleArtist)))
            throw new IllegalStateException("Artist sample verification failed");
        Object sampleArtistUpdate =
                b.artistUpdateCtor.newInstance(
                        "Artist", true, "https://spw-emby.local/verify/artist/1", 0L, 1);
        if (sampleArtistUpdate == null)
            throw new IllegalStateException("ArtistUpdate sample verification failed");
        if (b.playlistUpdateCtor != null) {
            Object samplePlaylistUpdate =
                    b.playlistUpdateCtor.newInstance("pl-verify", "Title", "Desc");
            if (samplePlaylistUpdate == null)
                throw new IllegalStateException("PlaylistUpdate sample verification failed");
        }
        if (!b.dbUtilPerformSuspending.canAccess(null))
            throw new IllegalAccessException("DBUtil.performSuspending is not accessible");
        NativeCoverBridge.verify(loader);
    }

    public NativeLibraryBridge(ClassLoader loader) throws Exception {
        this.loader = loader;
        this.b = new Bindings(loader);
    }

    private synchronized void ensureInstances() throws Exception {
        if (database != null) return;
        database = b.getDatabase.invoke(null);
        trackDao = b.dbTrackDao.invoke(database);
        artistDao = b.dbArtistDao.invoke(database);
        playlistDao = b.dbPlaylistDao.invoke(database);
        trackRepo = invokeCompanionSingleton(b.trackRepoType, b.trackRepoInstance);
        artistRepo = invokeCompanionSingleton(b.artistRepoType, b.artistRepoInstance);
        playlistRepo = invokeCompanionSingleton(b.playlistRepoType, b.playlistRepoInstance);
        repoService = b.repoServiceInstance.get(null);
    }

    private static Object invokeCompanionSingleton(Class<?> repoType, Method getter)
            throws Exception {
        if (Modifier.isStatic(getter.getModifiers())) {
            return getter.invoke(null);
        }
        Class<?> companionType = getter.getDeclaringClass();
        Field companionField =
                HostReflection.uniqueField(
                        repoType,
                        f -> Modifier.isStatic(f.getModifiers()) && f.getType() == companionType,
                        repoType.getSimpleName() + ".Companion");
        Object companion = companionField.get(null);
        return getter.invoke(companion);
    }

    private Object invokeSuspend(Method method, Object receiver, Object... prefixArgs)
            throws Exception {
        CompletableFuture<Object> future = new CompletableFuture<>();
        Object emptyContext = b.emptyContextInstance.get(null);
        Object cont =
                Proxy.newProxyInstance(
                        b.continuationType.getClassLoader(),
                        new Class<?>[] {b.continuationType},
                        (p, m, args) -> {
                            switch (m.getName()) {
                                case "getContext" -> {
                                    return emptyContext;
                                }
                                case "resumeWith" -> {
                                    Object result = args[0];
                                    Throwable err = unwrapKotlinResultFailure(result);
                                    if (err != null) future.completeExceptionally(err);
                                    else future.complete(result);
                                    return null;
                                }
                                case "equals" -> {
                                    return p == args[0];
                                }
                                case "hashCode" -> {
                                    return System.identityHashCode(p);
                                }
                                case "toString" -> {
                                    return "SpwEmbyContinuation";
                                }
                                default -> {
                                    return null;
                                }
                            }
                        });
        Object[] allArgs = Arrays.copyOf(prefixArgs, prefixArgs.length + 1);
        allArgs[prefixArgs.length] = cont;
        Object immediate;
        try {
            immediate = method.invoke(receiver, allArgs);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof Exception ex) throw ex;
            if (cause instanceof Error err) throw err;
            throw e;
        }
        if (immediate == b.coroutineSuspended.invoke(null)) {
            try {
                return future.get(SUSPEND_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            } catch (ExecutionException e) {
                Throwable cause = e.getCause();
                if (cause instanceof Exception ex) throw ex;
                throw new RuntimeException(cause);
            }
        }
        return immediate;
    }

    private Throwable unwrapKotlinResultFailure(Object value) {
        if (value == null) return null;
        if (value.getClass().getName().equals("kotlin.Result$Failure")) {
            try {
                Field f = value.getClass().getField("exception");
                return (Throwable) f.get(value);
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    private Object firstFromFlow(Object flow) throws Exception {
        return invokeSuspend(b.flowFirst, null, flow);
    }

    private static String nn(String value) {
        return value == null ? "" : value;
    }

    private Object toSpwTrack(TrackRecord r) throws Exception {
        return b.trackCtor.newInstance(
                nn(r.id()),
                nn(r.title()),
                nn(r.artist()),
                nn(r.album()),
                nn(r.albumArtist()),
                nn(r.genre()),
                r.year(),
                r.number(),
                r.favorite(),
                r.playCount(),
                r.order(),
                nn(r.path()),
                r.readable(),
                r.sizeBytes(),
                r.addedTimeMs(),
                r.modifiedTimeMs(),
                r.coverRevision(),
                r.durationMs(),
                r.bitsPerSample(),
                r.sampleRate(),
                r.bitrateKbps(),
                b.emptyReplayGain,
                "");
    }

    private Object toSpwTrackUpdate(TrackRecord r) throws Exception {
        return b.trackUpdateCtor.newInstance(
                nn(r.id()),
                nn(r.title()),
                nn(r.artist()),
                nn(r.album()),
                nn(r.albumArtist()),
                nn(r.genre()),
                r.year(),
                r.number(),
                nn(r.path()),
                r.readable(),
                r.sizeBytes(),
                r.addedTimeMs(),
                r.modifiedTimeMs(),
                r.coverRevision(),
                r.durationMs(),
                r.bitsPerSample(),
                r.sampleRate(),
                r.bitrateKbps(),
                b.emptyReplayGain);
    }

    private TrackRecord fromSpwTrack(Object t) throws Exception {
        Class<?> c = b.trackType;
        return new TrackRecord(
                nn((String) c.getMethod("getId").invoke(t)),
                nn((String) c.getMethod("getTitle").invoke(t)),
                nn((String) c.getMethod("getArtist").invoke(t)),
                nn((String) c.getMethod("getAlbum").invoke(t)),
                nn((String) c.getMethod("getAlbumArtist").invoke(t)),
                nn((String) c.getMethod("getGenre").invoke(t)),
                (int) c.getMethod("getYear").invoke(t),
                (int) c.getMethod("getNumber").invoke(t),
                (boolean) c.getMethod("isFavorite").invoke(t),
                (int) c.getMethod("getPlayCount").invoke(t),
                (int) c.getMethod("getOrder").invoke(t),
                nn((String) c.getMethod("getPath").invoke(t)),
                (boolean) c.getMethod("getReadable").invoke(t),
                (long) c.getMethod("getSize").invoke(t),
                (long) c.getMethod("getAddedTime").invoke(t),
                (long) c.getMethod("getModifiedTime").invoke(t),
                (int) c.getMethod("getCoverRevision").invoke(t),
                (long) c.getMethod("getDuration").invoke(t),
                (int) c.getMethod("getBitsPerSample").invoke(t),
                (int) c.getMethod("getSampleRate").invoke(t),
                (float) c.getMethod("getBitrate").invoke(t));
    }

    private ArtistRecord fromSpwArtist(Object a) throws Exception {
        Class<?> c = b.artistType;
        return new ArtistRecord(
                nn((String) c.getMethod("getName").invoke(a)),
                (boolean) c.getMethod("isAlbumArtist").invoke(a),
                nn((String) c.getMethod("getCover").invoke(a)),
                (long) c.getMethod("getCoverModifiedTime").invoke(a),
                (int) c.getMethod("getCoverRevision").invoke(a),
                nn((String) c.getMethod("getAbout").invoke(a)),
                nn((String) c.getMethod("getWebsite").invoke(a)),
                (boolean) c.getMethod("isFavorite").invoke(a),
                (boolean) c.getMethod("isUserEdited").invoke(a));
    }

    @Override
    public List<TrackRecord> readAllTracks() throws Exception {
        ensureInstances();
        Object flow = b.trackDaoGetAllFlow.invoke(trackDao);
        List<?> list = (List<?>) firstFromFlow(flow);
        List<TrackRecord> out = new ArrayList<>(list.size());
        for (Object item : list) out.add(fromSpwTrack(item));
        return out;
    }

    @Override
    public void insertTracks(List<TrackRecord> tracks) throws Exception {
        if (tracks.isEmpty()) return;
        ensureInstances();
        List<Object> converted = new ArrayList<>(tracks.size());
        for (TrackRecord r : tracks) converted.add(toSpwTrack(r));
        invokeSuspend(b.trackDaoInsertOrIgnore, trackDao, converted);
    }

    @Override
    public void updateTracks(List<TrackRecord> tracks) throws Exception {
        if (tracks.isEmpty()) return;
        ensureInstances();
        List<Object> converted = new ArrayList<>(tracks.size());
        for (TrackRecord r : tracks) converted.add(toSpwTrackUpdate(r));
        invokeSuspend(b.trackDaoUpdate, trackDao, converted);
    }

    @Override
    public void updateTrackFavorite(String trackId, boolean favorite) throws Exception {
        ensureInstances();
        // 读取现有记录后经 Room 安全重插保持最新红心（不依赖私有 SQLite 连接反射）
        for (TrackRecord r : readAllTracks()) {
            if (!r.id().equals(trackId)) continue;
            if (r.favorite() == favorite) return;
            TrackRecord updated =
                    new TrackRecord(
                            r.id(),
                            r.title(),
                            r.artist(),
                            r.album(),
                            r.albumArtist(),
                            r.genre(),
                            r.year(),
                            r.number(),
                            favorite,
                            r.playCount(),
                            r.order(),
                            r.path(),
                            r.readable(),
                            r.sizeBytes(),
                            r.addedTimeMs(),
                            r.modifiedTimeMs(),
                            r.coverRevision(),
                            r.durationMs(),
                            r.bitsPerSample(),
                            r.sampleRate(),
                            r.bitrateKbps());
            invokeSuspend(b.trackRepoDeleteIds, trackRepo, List.of(trackId), database);
            invokeSuspend(b.trackDaoInsertOrIgnore, trackDao, List.of(toSpwTrack(updated)));
            return;
        }
    }

    @Override
    public void deleteTrackIds(List<String> trackIds) throws Exception {
        if (trackIds.isEmpty()) return;
        ensureInstances();
        // 分批删除，避免 SQLite IN 参数上限（999）
        for (int i = 0; i < trackIds.size(); i += 400) {
            List<String> chunk = trackIds.subList(i, Math.min(i + 400, trackIds.size()));
            invokeSuspend(b.trackRepoDeleteIds, trackRepo, chunk, database);
        }
    }

    @Override
    public List<ArtistRecord> readAllArtists() throws Exception {
        ensureInstances();
        Object flow =
                b.artistDaoGetAllFlow != null
                        ? b.artistDaoGetAllFlow.invoke(artistDao)
                        : b.artistRepoGetAllFlow.invoke(artistRepo);
        List<?> list = (List<?>) firstFromFlow(flow);
        List<ArtistRecord> out = new ArrayList<>(list.size());
        for (Object item : list) {
            Object artist =
                    b.artistSummaryUnwrap != null ? b.artistSummaryUnwrap.invoke(item) : item;
            if (artist != null) out.add(fromSpwArtist(artist));
        }
        return out;
    }

    @Override
    public void updateArtists(List<ArtistRecord> artists) throws Exception {
        if (artists.isEmpty()) return;
        ensureInstances();
        List<Object> updates = new ArrayList<>(artists.size());
        for (ArtistRecord a : artists) {
            updates.add(
                    b.artistUpdateCtor.newInstance(
                            nn(a.name()),
                            a.albumArtist(),
                            nn(a.cover()),
                            a.coverModifiedTime(),
                            a.coverRevision()));
        }
        Object adapter = b.artistCoverUpdateAdapterField.get(artistDao);
        Object block =
                Proxy.newProxyInstance(
                        b.function1Type.getClassLoader(),
                        new Class<?>[] {b.function1Type},
                        (p, m, args) -> {
                            if (m.getDeclaringClass() == Object.class) {
                                return switch (m.getName()) {
                                    case "equals" -> p == args[0];
                                    case "hashCode" -> System.identityHashCode(p);
                                    default -> "spw-emby-artist-update";
                                };
                            }
                            b.adapterHandleMultiple.invoke(adapter, args[0], updates);
                            return b.kotlinUnit;
                        });
        invokeSuspend(b.dbUtilPerformSuspending, null, database, Boolean.FALSE, Boolean.TRUE, block);
    }

    @Override
    public void updateArtistFavorite(String artistName, boolean favorite) throws Exception {
        ensureInstances();
        invokeSuspend(b.artistRepoUpdateFavorite, artistRepo, artistName, favorite);
    }

    @Override
    public List<PlaylistRecord> readAllPlaylists() throws Exception {
        ensureInstances();
        Object flow = b.playlistRepoQueryAllFlow.invoke(playlistRepo);
        List<?> playlists = (List<?>) firstFromFlow(flow);
        List<PlaylistRecord> out = new ArrayList<>(playlists.size());
        Method getId = b.playlistType.getMethod("getId");
        Method getTitle = b.playlistType.getMethod("getTitle");
        Method getDesc = b.playlistType.getMethod("getDescription");
        Method tipGetTrack = b.trackInPlaylistType.getMethod("getTrack");
        Method trackGetId = b.trackType.getMethod("getId");
        for (Object p : playlists) {
            String id = nn((String) getId.invoke(p));
            String title = nn((String) getTitle.invoke(p));
            String desc = nn((String) getDesc.invoke(p));
            Object tracksFlow = b.playlistDaoGetOrderedTracksFlow.invoke(playlistDao, id);
            List<?> tips = (List<?>) firstFromFlow(tracksFlow);
            List<String> trackIds = new ArrayList<>(tips.size());
            for (Object tip : tips) {
                Object track = tipGetTrack.invoke(tip);
                if (track != null) trackIds.add((String) trackGetId.invoke(track));
            }
            out.add(new PlaylistRecord(id, title, desc, trackIds));
        }
        return out;
    }

    private List<Object> resolveSpwTrackEntities(List<String> trackIds) throws Exception {
        Object flow = b.trackDaoGetAllFlow.invoke(trackDao);
        List<?> all = (List<?>) firstFromFlow(flow);
        Method trackGetId = b.trackType.getMethod("getId");
        Map<String, Object> byId = new HashMap<>(all.size());
        for (Object t : all) byId.put((String) trackGetId.invoke(t), t);
        List<Object> ordered = new ArrayList<>(trackIds.size());
        for (String id : trackIds) {
            Object found = byId.get(id);
            if (found != null) ordered.add(found);
        }
        return ordered;
    }

    private Object findSpwPlaylistEntity(String playlistId) throws Exception {
        Object flow = b.playlistRepoQueryAllFlow.invoke(playlistRepo);
        List<?> all = (List<?>) firstFromFlow(flow);
        Method getId = b.playlistType.getMethod("getId");
        for (Object p : all) {
            if (playlistId.equals(getId.invoke(p))) return p;
        }
        return null;
    }

    @Override
    public String createPlaylist(String title, String description, List<String> trackIds)
            throws Exception {
        ensureInstances();
        List<Object> tracks = resolveSpwTrackEntities(trackIds);
        Object created =
                invokeSuspend(
                        b.playlistDaoInsertImported,
                        playlistDao,
                        title,
                        description == null ? "" : description,
                        tracks);
        return (String) b.playlistType.getMethod("getId").invoke(created);
    }

    @Override
    public void updatePlaylistMetadata(String playlistId, String title, String description)
            throws Exception {
        if (b.playlistUpdateCtor == null || b.playlistDaoUpdateMetadata == null) return;
        ensureInstances();
        Object update =
                b.playlistUpdateCtor.newInstance(
                        nn(playlistId), nn(title), description == null ? "" : description);
        invokeSuspend(b.playlistDaoUpdateMetadata, playlistDao, update);
    }

    @Override
    public void addTracksToPlaylist(String playlistId, List<String> trackIds) throws Exception {
        if (trackIds.isEmpty()) return;
        ensureInstances();
        Object playlist = findSpwPlaylistEntity(playlistId);
        if (playlist == null) return;
        List<Object> tracks = resolveSpwTrackEntities(trackIds);
        if (tracks.isEmpty()) return;
        invokeSuspend(b.playlistDaoInsertTracks, playlistDao, tracks, playlist);
    }

    @Override
    public void removeTracksFromPlaylist(String playlistId, List<String> trackIds)
            throws Exception {
        if (trackIds.isEmpty()) return;
        ensureInstances();
        List<Object> tracks = resolveSpwTrackEntities(trackIds);
        if (tracks.isEmpty()) return;
        invokeSuspend(b.playlistDaoDeleteTracks, playlistDao, tracks, playlistId);
    }

    @Override
    public void deletePlaylists(List<String> playlistIds) throws Exception {
        if (playlistIds.isEmpty()) return;
        ensureInstances();
        Object flow = b.playlistRepoQueryAllFlow.invoke(playlistRepo);
        List<?> all = (List<?>) firstFromFlow(flow);
        Method getId = b.playlistType.getMethod("getId");
        Set<String> targets = new HashSet<>(playlistIds);
        List<Object> matched = new ArrayList<>();
        for (Object p : all) {
            if (targets.contains(getId.invoke(p))) matched.add(p);
        }
        if (matched.isEmpty()) return;
        Object array = Array.newInstance(b.playlistType, matched.size());
        for (int i = 0; i < matched.size(); i++) Array.set(array, i, matched.get(i));
        invokeSuspend(b.playlistDaoDeleteRows, playlistDao, array);
    }

    @Override
    public void rebuildDerivedLibraries() throws Exception {
        ensureInstances();
        b.repoServiceRebuild.invoke(repoService);
    }
}
