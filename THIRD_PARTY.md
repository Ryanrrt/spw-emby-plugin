# Third-Party Notices / 第三方授權說明 / 第三方说明

## English

This project references and acknowledges the following open-source projects:

- **Mystery00/spw-navidrome-plugin** (MIT, Copyright (c) 2026 Mystery0 M): Referenced for dynamic host Metadata reflection, loopback HTTP Range stream proxying and segmented caching, Windows DPAPI credential storage, host theme reading, and packaging verification structure. Full license text is available in `licenses/navidrome-MIT.txt`.
- **FUFUTPR/spw-netease-plugin** (MIT, Copyright (c) 2025 TPR): Upstream inspiration for host bridging and plugin package layout. Full license text is available in `licenses/netease-MIT.txt`.

SPW Workshop API (Apache-2.0), PF4J (Apache-2.0), Kotlin, and Compose (Apache-2.0) are provided by the host application at runtime; they are referenced as `compileOnly` dependencies and are not bundled into the plugin package. Windows credential protection reuses the host's JNA `Crypt32Util` via reflection without bundling JNA. Automated tests use the JDK's `jdk.httpserver`, which exists only in test sources and is excluded from `.spmod`.

Builds use JDK, Python, the Kotlin/Compose compiler, and Gradle. This repository includes the Gradle Wrapper (Apache-2.0); see `licenses/Apache-2.0.txt`.

This is an unofficial third-party plugin and is not affiliated with Salt Player or Emby.

---

## 繁體中文

本專案參考並致謝以下開源專案：

- **Mystery00/spw-navidrome-plugin**（MIT，Copyright (c) 2026 Mystery0 M）：參考其動態 Metadata 反射橋接、本機 HTTP Range 串流代理與分段快取、Windows DPAPI 憑證保存、SPW 主題讀取與封裝驗證架構。授權條款全文請見 `licenses/navidrome-MIT.txt`。
- **FUFUTPR/spw-netease-plugin**（MIT，Copyright (c) 2025 TPR）：上游橋接設計與外掛封裝結構參考來源。授權條款全文請見 `licenses/netease-MIT.txt`。

SPW Workshop API（Apache-2.0）、PF4J（Apache-2.0）、Kotlin 與 Compose（Apache-2.0）皆由 SPW 主程式於執行時提供，僅於編譯階段引用，不會封裝進外掛檔案。Windows 憑證加密透過反射重複使用主程式內建的 JNA `Crypt32Util`，不另行隨附 JNA。測試採用的 JDK `jdk.httpserver` 僅存在於測試原始碼中，不包含於 `.spmod` 內。

專案建置使用 JDK、Python、Kotlin／Compose 編譯器與 Gradle。本儲存庫包含 Gradle Wrapper（Apache-2.0），授權條款見 `licenses/Apache-2.0.txt`。

本外掛為非官方第三方作品，與 Salt Player、Emby 均無從屬關係。

---

## 简体中文

本项目参考并致谢以下开源项目：

- **Mystery00/spw-navidrome-plugin**（MIT，Copyright (c) 2026 Mystery0 M）：参考了其动态宿主 Metadata 反射适配、回环 HTTP Range 流代理与分段缓存、Windows DPAPI 凭据存储、宿主主题读取与打包校验结构。许可证全文见 `licenses/navidrome-MIT.txt`。
- **FUFUTPR/spw-netease-plugin**（MIT，Copyright (c) 2025 TPR）：上游宿主桥接与安装包结构来源。许可证全文见 `licenses/netease-MIT.txt`。

SPW Workshop API（Apache-2.0）、PF4J（Apache-2.0）、Kotlin 与 Compose（Apache-2.0）均由宿主提供，编译引用但不打入插件包。Windows 凭据保护通过反射复用宿主 JNA 的 `Crypt32Util`，不随插件打包 JNA。测试使用 JDK 的 `jdk.httpserver`，仅存在于测试源码，不打入 `.spmod`。

构建使用 JDK、Python、Kotlin/Compose 编译器与 Gradle。仓库包含 Gradle Wrapper（Apache-2.0），许可证见 `licenses/Apache-2.0.txt`。

本插件是非官方第三方插件，与 Salt Player、Emby 均无隶属关系。
