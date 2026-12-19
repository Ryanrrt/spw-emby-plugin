package io.github.ryanrrt.spw.emby.host.fixtures

/** 编译后由测试工具改写 JVM 名称，Metadata 保留原始语义。 */
class MetadataColors(
    val highlight: Long,
    val text: Long,
    val subText: Long,
    val background: Long,
    val surface: Long,
    val alternate: Long,
    val border: Long,
    val onHighlight: Long,
    val success: Long,
    val warning: Long,
    val error: Long,
)

class MetadataDynamicColors(val light: MetadataColors, val dark: MetadataColors)

class MetadataDistractor(val highlight: String, val text: Long)
