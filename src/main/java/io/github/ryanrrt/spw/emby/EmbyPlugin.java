package io.github.ryanrrt.spw.emby;

import com.xuncorp.spw.workshop.api.PluginContext;
import com.xuncorp.spw.workshop.api.PluginPermission;
import com.xuncorp.spw.workshop.api.PluginPermissionDeniedException;
import com.xuncorp.spw.workshop.api.SpwPlugin;
import com.xuncorp.spw.workshop.api.WorkshopApi;
import io.github.ryanrrt.spw.emby.credentials.CredentialStore;
import io.github.ryanrrt.spw.emby.host.NativeCoverBridge;
import io.github.ryanrrt.spw.emby.host.NativeLibraryBridge;
import io.github.ryanrrt.spw.emby.host.ReflectiveHost;
import io.github.ryanrrt.spw.emby.host.TagParserCoverBridge;
import io.github.ryanrrt.spw.emby.i18n.HostLocale;
import io.github.ryanrrt.spw.emby.i18n.I18n;
import io.github.ryanrrt.spw.emby.sync.NativeLibraryPort;
import java.nio.file.Path;

/** 插件生命周期入口；协调原生曲库桥接、封面 Hook 与 Compose 同步控制台。 */
public final class EmbyPlugin extends SpwPlugin {
    public static final String ID = "io.github.ryanrrt.spw.emby";
    private static volatile AppSession activeSession;

    private final PluginContext context;
    private volatile AppSession session;
    private volatile NativeCoverBridge coverBridge;
    private volatile TagParserCoverBridge tagCoverBridge;

    public EmbyPlugin(PluginContext context) {
        super(context);
        this.context = context;
    }

    /** 供 EmbyPlaybackExtension 在 SPW IO 线程按需查询当前 Emby 歌曲歌词。 */
    static String loadLyricsForLocation(String location) {
        AppSession current = activeSession;
        return current == null ? null : current.loadLyricsForExtension(location);
    }

    /** 供 EmbyPlaybackExtension 在切歌瞬间立刻唤醒封面与 SMTC 刷新。 */
    static void notifyTrackChanged(String location) {
        AppSession current = activeSession;
        if (current != null) current.triggerMetadataRefresh(location);
    }

    @Override
    public synchronized void start() {
        if (session != null) return;
        HostLocale.install(getClass().getClassLoader());
        if (!WorkshopApi.manager().isPermissionGranted(PluginPermission.CLASS_TRANSFORM)) {
            showConfigurationHelp();
            System.out.println("[SPW Emby] Native integration disabled: permission not granted");
            return;
        }
        try {
            String data = System.getenv("LOCALAPPDATA");
            if (data == null) data = System.getProperty("user.home");
            Path root = Path.of(data, "SPW-Emby");
            ClassLoader loader = getClass().getClassLoader();
            NativeLibraryPort libraryPort = null;
            try {
                libraryPort = new NativeLibraryBridge(loader);
            } catch (Exception | LinkageError e) {
                System.err.println(
                        "[SPW Emby] Native library sync bridge unavailable: " + e.getMessage());
            }
            session =
                    new AppSession(
                            new ReflectiveHost(context.getSpwVersion(), loader),
                            root.resolve("audio-cache"),
                            root.resolve("artwork-cache"),
                            root,
                            libraryPort);
            activeSession = session;
            try {
                NativeCoverBridge bridge =
                        new NativeCoverBridge(loader, session::resolveArtworkBytes);
                bridge.install();
                coverBridge = bridge;
            } catch (Exception | LinkageError e) {
                System.err.println(
                        "[SPW Emby] Native Coil3 cover bridge unavailable: " + e.getMessage());
            }
            try {
                TagParserCoverBridge tagBridge =
                        new TagParserCoverBridge(
                                loader, root, session::resolveArtworkBytesForTrackId);
                tagBridge.install();
                tagCoverBridge = tagBridge;
            } catch (Exception | LinkageError e) {
                System.err.println(
                        "[SPW Emby] TagParser cover snapshot bridge unavailable: "
                                + e.getMessage());
            }
            Class.forName("io.github.ryanrrt.spw.emby.ui.NativeUiHost")
                    .getMethod("install", String.class, AppSession.class, CredentialStore.class)
                    .invoke(
                            null,
                            context.getSpwVersion(),
                            session,
                            new CredentialStore(
                                    WorkshopApi.manager()
                                            .createConfigManager()
                                            .getConfig()
                                            .getConfigPath()
                                            .getParent()));
            System.out.println("[SPW Emby] Plugin started (v0.4.1 native library sync)");
        } catch (Exception | LinkageError e) {
            if (tagCoverBridge != null) {
                tagCoverBridge.close();
                tagCoverBridge = null;
            }
            if (coverBridge != null) {
                coverBridge.close();
                coverBridge = null;
            }
            if (session != null) {
                if (activeSession == session) activeSession = null;
                session.close();
                session = null;
            }
            Throwable cause = e;
            while (cause instanceof java.lang.reflect.InvocationTargetException
                    && cause.getCause() != null) cause = cause.getCause();
            if (cause instanceof PluginPermissionDeniedException) {
                showConfigurationHelp();
                System.out.println("[SPW Emby] Native integration disabled: registration denied");
                return;
            }
            System.err.println("[SPW Emby] Native UI startup failed");
            throw new IllegalStateException("Native UI startup failed", e);
        }
    }

    public static void showConfigurationHelp() {
        WorkshopApi.ui()
                .toast(I18n.current().permissionHelpToast, WorkshopApi.Ui.ToastType.Warning);
    }

    @Override
    public synchronized void stop() {
        if (session == null) return;
        if (tagCoverBridge != null) {
            try {
                tagCoverBridge.close();
            } finally {
                tagCoverBridge = null;
            }
        }
        if (coverBridge != null) {
            try {
                coverBridge.close();
            } finally {
                coverBridge = null;
            }
        }
        try {
            Class.forName("io.github.ryanrrt.spw.emby.ui.NativeUiHost")
                    .getMethod("uninstall")
                    .invoke(null);
        } catch (Exception | LinkageError e) {
            System.err.println("[SPW Emby] UI cleanup failed");
        }
        AppSession old = session;
        if (activeSession == old) activeSession = null;
        session = null;
        if (old != null) old.close();
        System.out.println("[SPW Emby] Plugin stopped");
    }

    @Override
    public synchronized void delete() {
        AppSession current = session;
        if (current != null) {
            current.clearOnUninstall();
        }
        stop();
    }
}
