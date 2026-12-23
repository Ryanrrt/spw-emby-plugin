package io.github.ryanrrt.spw.emby.host;

import java.net.URLClassLoader;
import java.nio.file.Path;

/** 对实际安装包做不启动播放服务的全量 ABI 检查（播放引擎 + Room 原生曲库桥接 + 封面 Hook）。 */
public final class HostBindingsTest {
    public static void main(String[] args) throws Exception {
        try (var loader =
                new URLClassLoader(
                        new java.net.URL[] {Path.of(args[0]).toUri().toURL()},
                        ClassLoader.getPlatformClassLoader())) {
            Class<?> verifier = Class.forName("io.github.ryanrrt.spw.emby.host.HostBindings");
            verifier.getDeclaredMethod("verify", ClassLoader.class).invoke(null, loader);
            System.out.println("PASS dynamic host playback bindings against supplied SPW host");

            Class<?> libVerifier =
                    Class.forName("io.github.ryanrrt.spw.emby.host.NativeLibraryBridge");
            libVerifier.getDeclaredMethod("verify", ClassLoader.class).invoke(null, loader);
            System.out.println(
                    "PASS dynamic Room native library + Coil3 cover bridge bindings against supplied SPW host");

            Class<?> localeVerifier = Class.forName("io.github.ryanrrt.spw.emby.i18n.HostLocale");
            localeVerifier.getDeclaredMethod("verify", ClassLoader.class).invoke(null, loader);
            System.out.println("PASS dynamic SPW AppConfig languageTag binding against supplied SPW host");

            Class<?> tagCoverVerifier =
                    Class.forName("io.github.ryanrrt.spw.emby.host.TagParserCoverBridge");
            tagCoverVerifier.getDeclaredMethod("verify", ClassLoader.class).invoke(null, loader);
            System.out.println(
                    "PASS live TagParser.readImageToByteArray cover snapshot verification against supplied SPW host");
        }
    }
}
