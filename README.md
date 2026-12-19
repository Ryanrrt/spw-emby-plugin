# SPW Emby

将 **Emby** 音乐库作为原生曲库来源接入 **Salt Player for Windows (SPW)**：直接把 Emby 中的歌曲、专辑、艺术家（含 Emby 艺术家头图）、歌单以及 **「Emby 收藏」红心歌单** 同步进 SPW 原生曲库，在 SPW 原生界面享受完整封面、原生无损音频引擎（WASAPI / ASIO / 直出）、双模式歌词与双向同步体验。

本项目参考并致谢 [Mystery00/spw-navidrome-plugin](https://github.com/Mystery00/spw-navidrome-plugin) 与 [FUFUTPR/spw-netease-plugin](https://github.com/FUFUTPR/spw-netease-plugin)，详见 [第三方说明](THIRD_PARTY.md)。

## 功能特性（v0.3.0）

- **SPW 原生曲库深度同步（像本地曲库一样使用 Emby）**：
  - 支持选择全部或指定 Emby 音乐库，将曲目（含音质参数、流派、年份、轨号）、专辑、艺术家（含 **Emby 艺术家头图**）与 Emby 音频歌单直接同步到 SPW 原生数据库。
  - 使用稳定虚拟 URI（`https://spw-emby.local/...`），与本地音频文件、本地自建歌单及用户手动编辑过的艺术家头图完全隔离；提供「一键清除已导入曲库」及卸载自动清理。
  - 通过原生 Coil3 封面桥接与本地磁盘封面缓存，在 SPW 原生歌曲列表、专辑、艺术家、歌单与播放页完整显示高清封面和艺术家头图（自动支持 Emby 图片继承与无头图艺术家的曲目封面兜底）。
- **「Emby 收藏」红心歌单与双向同步**：
  - 自动将 Emby 中标红心（收藏）的歌曲导入为 SPW 原生歌单 **「Emby 收藏」**；
  - 开启双向同步后，在 SPW「Emby 收藏」歌单中增删歌曲会自动同步到 Emby 歌曲红心状态；
  - 向已同步的 Emby 歌单增删曲目自动写回 Emby；在 SPW 中新建包含 Emby 歌曲的歌单支持「一键推送到 Emby」或开启「自动推送新建的纯 Emby 歌单」。
- **原生无损直连播放与播放状态上报**：
  - 在 SPW 原生界面点播 Emby 曲目时动态解析为本机 `127.0.0.1` 回环流代理（`static=true` + HTTP `Range` + 512 MiB 分段缓存），自动上报 `Sessions/Playing`、`Progress` 与 `Stopped`。
- **双模式歌词与歌词插件协作**：
  - 同时支持 Emby 4.8~4.10+ 的外置 `.lrc` 歌词与内嵌歌词；通过官方 `PlaybackExtensionPoint.onAfterLoadLyrics` 接入 SPW 歌词管线，无歌词时返回 `null` 完美协作其他歌词与歌词美化插件。
- **同步控制台 + 在线快览双模式**：
  - 默认展示 Emby 同步控制台（状态统计、音乐库范围、红心歌单与双向同步开关、SPW 歌单推送、清理曲库），并保留顶部「在线快览」入口用于临时在线搜索与试听。
- **安全凭据存储**：仅保存 Windows DPAPI 当前用户加密的 Emby 会话令牌（`AccessToken`），不保存明文密码，重启自动恢复连接并支持启动自动增量同步。

## 兼容环境

- **Salt Player for Windows**：`1.20.0`（已在 SPW 1.20.0 实机验证）
- **Emby Server**：`4.8` / `4.9` / `4.10+`（支持 HTTPS、反向代理子路径如 `/emby`，以及显式勾选后的局域网 HTTP）

## 安装与使用

1. 从 [Releases](https://github.com/Ryanrrt/spw-emby-plugin/releases) 下载 `plugin-io.github.ryanrrt.spw.emby-0.3.0.spmod`（或从 Steam 创意工坊订阅）。
2. 在 SPW「设置 → 创意工坊 → 模组管理」中导入并启用 **SPW Emby**，授予「允许修改应用行为与界面（`class-transform`）」权限后重启 SPW。
3. 从左侧导航栏 **「Emby」** 进入同步控制台，输入 Emby 服务器地址、用户名与密码，点击「连接并保存」。
4. 点击 **「立即同步到 SPW 曲库」**（或等待启动自动同步完成），之后即可直接回到 SPW 的「歌曲 / 专辑 / 艺术家 / 歌单」原生页面浏览与播放。

## 从源码构建

```powershell
# 使用本机安装的 SPW（执行全量单测、真实宿主 ABI、Coil3/Room 桥接与 DPAPI 校验并打包 .spmod）
.\build.ps1

# 仅运行 Java 核心、同步引擎与协议回归测试
.\build.ps1 -TestOnly

# 无本地 SPW 环境的独立构建
.\build.ps1 -Standalone
```

## 许可证

本项目采用 [MIT 许可证](LICENSE)，是非官方第三方插件，与 Salt Player、Emby 无隶属关系。
