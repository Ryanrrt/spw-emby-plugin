package io.github.ryanrrt.spw.emby.ui

import io.github.ryanrrt.spw.emby.host.HostReflection

object HostUiResolverTest {
    class PaletteFixture(val warning: Long, val highlight: Long, val text: Long) {
        fun misleadingName(): Long = 123L
    }

    @JvmStatic
    fun main(args: Array<String>) {
        val reflection =
            HostReflection(PaletteFixture::class.java.classLoader, PaletteFixture::class.java)
        val resolved =
            HostUiResolver.longProperties(
                reflection,
                PaletteFixture::class.java,
                setOf("highlight", "text", "warning"),
            )
        val instance = PaletteFixture(19L, 37L, 83L)
        check(resolved.getValue("highlight").invoke(instance) == 37L)
        check(resolved.getValue("warning").invoke(instance) == 19L)
        check(resolved.getValue("text").invoke(instance) == 83L)
        try {
            HostUiResolver.longProperties(reflection, PaletteFixture::class.java, setOf("missing"))
            error("Missing semantic property must fail")
        } catch (_: ReflectiveOperationException) {}
        if (args.isNotEmpty()) {
            val archive = java.nio.file.Path.of(args[0])
            java.net
                .URLClassLoader(
                    arrayOf(archive.toUri().toURL()),
                    HostUiResolverTest::class.java.classLoader,
                )
                .use { loader ->
                    val renamed = HostReflection(loader, listOf(archive))
                    val colors =
                        renamed.type("io.github.ryanrrt.spw.emby.host.fixtures.MetadataColors")
                    val names = renamed.constructorParameterNames(colors, 11)
                    val methods = HostUiResolver.longProperties(renamed, colors, names.toSet())
                    val probe =
                        colors
                            .getConstructor(*Array(11) { Long::class.javaPrimitiveType })
                            .newInstance(*Array<Any>(11) { (it + 1).toLong() })
                    for ((index, name) in names.withIndex()) check(
                        methods.getValue(name).invoke(probe) == (index + 1).toLong(),
                    )
                }
        }
        println("PASS metadata constructor semantics and synthetic palette mapping")
    }
}
