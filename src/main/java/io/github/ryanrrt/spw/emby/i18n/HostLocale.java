package io.github.ryanrrt.spw.emby.i18n;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Locale;

/**
 * 动态读取 SPW 宿主 com.xuncorp.voxzen.util.AppConfig.INSTANCE.getLanguageTag()。
 * 底层由 SPW 的 Compose SpkvStateProperty (MutableState<String>) 驱动，
 * 因此在 @Composable 中每次调用 current() 都会自动订阅语言状态，实现切换 SPW 语言时零重启即时刷新。
 */
public final class HostLocale {
    private static final String APP_CONFIG_CLASS = "com.xuncorp.voxzen.util.AppConfig";

    private static volatile Object appConfigInstance;
    private static volatile Method getLanguageTagMethod;
    private static volatile AppLang testOverride;

    private HostLocale() {}

    /** 在插件启动时绑定宿主 AppConfig；在无宿主的测试环境中自动降级到系统默认语言。 */
    public static void install(ClassLoader loader) {
        if (loader == null) return;
        try {
            Class<?> appConfig = Class.forName(APP_CONFIG_CLASS, true, loader);
            Field instanceField = appConfig.getField("INSTANCE");
            Object instance = instanceField.get(null);
            Method getter = appConfig.getMethod("getLanguageTag");
            if (instance != null && getter.getReturnType() == String.class) {
                getter.setAccessible(true);
                // 预读一次确认可正常调用
                getter.invoke(instance);
                appConfigInstance = instance;
                getLanguageTagMethod = getter;
            }
        } catch (Throwable e) {
            appConfigInstance = null;
            getLanguageTagMethod = null;
            System.err.println(
                    "[SPW Emby] Host language binding unavailable, falling back to system locale: "
                            + e.getClass().getSimpleName());
        }
    }

    /** 仅用于 HostBindingsTest 对真实 SPW 安装包做离线 ABI 校验（不触发静态初始化）。 */
    public static void verify(ClassLoader loader) throws Exception {
        Class<?> appConfig = Class.forName(APP_CONFIG_CLASS, false, loader);
        Field instanceField = appConfig.getField("INSTANCE");
        if (!Modifier.isStatic(instanceField.getModifiers())
                || instanceField.getType() != appConfig) {
            throw new IllegalStateException("AppConfig.INSTANCE field signature mismatch");
        }
        Method getter = appConfig.getMethod("getLanguageTag");
        if (getter.getParameterCount() != 0 || getter.getReturnType() != String.class) {
            throw new IllegalStateException("AppConfig.getLanguageTag() signature mismatch");
        }
    }

    /** 每次实时调用宿主 getter，切勿缓存返回值，以确保 Compose Snapshot 监听生效。 */
    public static String rawTag() {
        Object instance = appConfigInstance;
        Method getter = getLanguageTagMethod;
        if (instance == null || getter == null) return "";
        try {
            Object val = getter.invoke(instance);
            return val instanceof String s ? s : "";
        } catch (Throwable ignored) {
            return "";
        }
    }

    public static AppLang current() {
        AppLang override = testOverride;
        if (override != null) return override;
        return AppLang.fromTag(rawTag(), Locale.getDefault());
    }

    public static void setOverrideForTest(AppLang lang) {
        testOverride = lang;
    }

    public static void clearForTest() {
        testOverride = null;
        appConfigInstance = null;
        getLanguageTagMethod = null;
    }
}
