# SPW Emby

[English](README.md) | [繁體中文](README.zh-TW.md) | **简体中文**

将 **Emby** 音乐库作为原生曲库来源接入 **Salt Player for Windows (SPW)**：把 Emby 中的歌曲、专辑、艺术家（含 Emby 艺术家头图）、歌单与智能歌单直接同步进 SPW 原生曲库，在 SPW 原生界面享受完整高清封面、原生无损音频引擎（WASAPI / ASIO / 独占直出）、歌词插件协作与双向同步体验。

本项目参考并致谢 [Mystery00/spw-navidrome-plugin](https://github.com/Mystery00/spw-navidrome-plugin) 与 [FUFUTPR/spw-netease-plugin](https://github.com/FUFUTPR/spw-netease-plugin)，详见 [第三方说明](THIRD_PARTY.md)。

## 功能特性

- **SPW 原生曲库深度同步（像本地曲库一样使用 Emby）**
  - 支持选择全部或指定 Emby 音乐库，将曲目（含音质参数、流派、年份、轨号）、专辑、艺术家（含 **Emby 艺术家头图**）与 Emby 音频歌单直接同步到 SPW 原生数据库。
  - 使用稳定虚拟 URI（`https://spw-emby.local/...`），与本地音频文件、本地自建歌单及用户手动编辑过的艺术家头图完全隔离；提供一键清除已导入曲库及卸载自动清理。
  - 通过原生 Coil3 封面桥接与本地磁盘封面缓存，在 SPW 原生歌曲列表、专辑、艺术家、歌单与播放页完整显示高清封面和艺术家头图（自动支持 Emby 图片继承与无头图艺术家的曲目封面兜底）。
- **「Emby 收藏」、「Emby 最近新增」与双向同步**
  - 可将 Emby 中标红心（收藏）的歌曲自动导入为 SPW 原生歌单 **「Emby 收藏」**；在该歌单中增删歌曲会自动双向同步 Emby 歌曲红心状态。
  - 可选开启 **「Emby 最近新增」** 只读智能歌单（按入库时间自动同步最新 50 首歌曲）。
  - 向已同步的 Emby 歌单增删曲目自动写回 Emby；在 SPW 中新建包含 Emby 歌曲的歌单支持手动一键推送或自动推送到 Emby。
- **原生无损直连播放与播放状态上报**
  - 在 SPW 原生界面点播 Emby 曲目时动态解析为本机 `127.0.0.1` 回环流代理（`static=true` + HTTP `Range` + 512 MiB 音频缓存与 256 MiB 封面缓存，支持实时查看磁盘占用），自动上报 `Sessions/Playing`、`Progress` 与 `Stopped`。
- **双模式歌词与歌词插件协作**
  - 同时支持 Emby 4.8–4.10+ 的外置 `.lrc` 歌词与内嵌歌词，通过官方 `PlaybackExtensionPoint.onAfterLoadLyrics` 接入 SPW 歌词管线。
  - 无歌词时返回 `null`，并提供独立开关可完全关闭 Emby 歌词提供，将歌词处理完全交由 SPW 及第三方歌词/歌词美化插件。
- **三语界面零重启即时切换与灵活同步选项**
  - 自动跟随 SPW 语言设置，支持 **English**、**繁體中文（台灣）**、**简体中文** 零重启即时切换。
  - 提供同步控制台（启动自动增量同步、可选后台定时增量同步：关闭 / 每 30 分钟 / 每 60 分钟、缓存统计与清理）及顶部「在线快览」入口用于临时在线搜索与试听。
- **安全凭据存储**
  - 仅保存 Windows DPAPI 当前用户加密的 Emby 会话令牌（`AccessToken`），不保存明文密码。

## 兼容环境

- **Salt Player for Windows**：`1.20.0` / `1.21.0`（已在 SPW 1.20.0 与 1.21.0 实机验证）
- **Emby Server**：`4.8` / `4.9` / `4.10+`（支持 HTTPS、反向代理子路径如 `/emby`，以及显式勾选后的局域网 HTTP）

## 安装与使用

1. 前往 [Steam 创意工坊](https://steamcommunity.com/sharedfiles/filedetails/?id=3858933112) 订阅，或从 [GitHub Releases](https://github.com/Ryanrrt/spw-emby-plugin/releases) 下载最新版本的 `.spmod` 安装包。
2. 在 SPW「设置 → 创意工坊 → 模组管理」中导入并启用 **SPW Emby**，授予「允许修改应用行为与界面（`class-transform`）」权限后重启 SPW。
3. 从左侧导航栏 **「Emby」** 进入同步控制台，输入 Emby 服务器地址、用户名与密码，点击「连接并保存」。
4. 点击 **「立即同步到 SPW 曲库」**（或等待启动自动同步完成），之后即可直接回到 SPW 的「歌曲 / 专辑 / 艺术家 / 歌单」原生页面浏览与播放。

## 从源码构建

```powershell
# 使用本机安装的 SPW（执行全量单测、真实宿主 ABI、Coil3/Room 桥接与 DPAPI 校验并打包 .spmod）
.\build.ps1

# 仅运行 Java 核心、本地化、同步引擎与协议回归测试
.\build.ps1 -TestOnly

# 无本地 SPW 环境的独立构建
.\build.ps1 -Standalone
```

## 许可证

本项目采用 [MIT 许可证](LICENSE)，是非官方第三方插件，与 Salt Player、Emby 无隶属关系。
