# 第三方说明

本项目参考并致谢以下开源项目：

- **Mystery00/spw-navidrome-plugin**（MIT，Copyright (c) 2026 Mystery0 M）：参考了其动态宿主 Metadata 反射适配、回环 HTTP Range 流代理与分段缓存、Windows DPAPI 凭据存储、宿主主题读取与打包校验结构。许可证全文见 `licenses/navidrome-MIT.txt`。
- **FUFUTPR/spw-netease-plugin**（MIT，Copyright (c) 2025 TPR）：上游宿主桥接与安装包结构来源。许可证全文见 `licenses/netease-MIT.txt`。

SPW Workshop API（Apache-2.0）、PF4J（Apache-2.0）、Kotlin 与 Compose（Apache-2.0）均由宿主提供，编译引用但不打入插件包。Windows 凭据保护通过反射复用宿主 JNA 的 `Crypt32Util`，不随插件打包 JNA。测试使用 JDK 的 `jdk.httpserver`，仅存在于测试源码，不打入 `.spmod`。

构建使用 JDK、Python、Kotlin/Compose 编译器与 Gradle。仓库包含 Gradle Wrapper（Apache-2.0），许可证见 `licenses/Apache-2.0.txt`。

本插件是非官方第三方插件，与 Salt Player、Emby 均无隶属关系。
