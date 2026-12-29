# SPW Emby

[English](README.md) | **繁體中文** | [简体中文](README.zh-CN.md)

將 **Emby** 音樂庫直接整合進 **Salt Player for Windows（SPW）** 的原生音樂庫中。同步歌曲、專輯、藝術家（包含 Emby 藝術家頭像）、播放清單與智慧播放清單後，就能直接在 SPW 原生介面享受無損音訊播放（WASAPI／ASIO／獨占直出）、高畫質封面、歌詞外掛協作與雙向同步。

本專案參考並致謝 [Mystery00/spw-navidrome-plugin](https://github.com/Mystery00/spw-navidrome-plugin) 與 [FUFUTPR/spw-netease-plugin](https://github.com/FUFUTPR/spw-netease-plugin)，詳見 [第三方授權說明](THIRD_PARTY.md)。

## 功能特色

- **SPW 原生音樂庫整合（像本機檔案一樣聽 Emby）**
  - 可選擇同步全部或指定的 Emby 音樂庫，將歌曲（含音質資訊、曲風、年份、音軌編號）、專輯、藝術家（含 **Emby 藝術家頭像**）與音訊播放清單直接寫入 SPW 原生資料庫。
  - 採用獨立虛擬 URI（`https://spw-emby.local/...`），與本機音訊檔案、自建播放清單以及你手動更換過的藝術家頭像完全隔離；並提供直接清除已匯入音樂庫，以及移除外掛時自動清理。
  - 透過原生 Coil3 封面橋接與磁碟快取，在 SPW 原生歌曲、專輯、藝術家、播放清單與播放頁面完整顯示封面與頭像（支援 Emby 圖片繼承與無頭像藝術家的曲目封面替補）。
- **「Emby 最愛」、「Emby 最近新增」與雙向同步**
  - 可將 Emby 最愛歌曲自動匯入為 SPW 原生播放清單 **「Emby 最愛」**；在清單內增減曲目時，會自動雙向同步回 Emby 最愛狀態。
  - 可選啟用 **「Emby 最近新增」** 唯讀智慧播放清單（依新增時間自動收錄最新 50 首歌曲）。
  - 支援已同步播放清單的曲目增減自動雙向同步，並可將 SPW 新建且包含 Emby 曲目的播放清單手動或自動推送到 Emby 伺服器。
- **無損串流直連與播放進度回報**
  - 在 SPW 原生介面播放 Emby 曲目時，即時透過本機 `127.0.0.1` 串流代理讀取原始無損音訊（`static=true`、HTTP `Range`、512 MiB 音訊快取與 256 MiB 封面快取，並顯示即時快取空間），同時自動回報 `Sessions/Playing`、`Progress` 與 `Stopped`。
- **雙模式歌詞與第三方歌詞外掛協作**
  - 同時支援 Emby 4.8–4.10+ 的獨立 `.lrc` 檔案與內嵌歌詞，並透過官方 `PlaybackExtensionPoint.onAfterLoadLyrics` 接入 SPW 歌詞流程。
  - 曲目沒有歌詞時回傳 `null`，也提供獨立開關可完整關閉 Emby 歌詞，交由 SPW 或其他第三方歌詞與美化外掛處理。
- **三語介面即時切換與彈性同步控制**
  - 自動跟隨 SPW 的語言設定，於 **English**、**繁體中文（台灣）**、**简体中文** 之間免重啟即時切換。
  - 提供同步控制台（啟動自動增量同步、背景排程增量同步：關閉／每 30 分鐘／每 60 分鐘、快取空間顯示與清除），並保留「線上快覽」方便臨時搜尋與試聽。
- **加密憑證保存**
  - 僅使用 Windows DPAPI 為目前使用者加密儲存 Emby 登入權杖（`AccessToken`），絕不保存明文密碼。

## 相容環境

- **Salt Player for Windows**：`1.20.0`／`1.21.0`（已於 SPW 1.20.0 與 1.21.0 實測驗證）
- **Emby Server**：`4.8`／`4.9`／`4.10+`（支援 HTTPS、反向代理子路徑如 `/emby`，以及手動勾選後的區域網路 HTTP）

## 安裝與使用

1. 前往 [Steam 創意工坊](https://steamcommunity.com/sharedfiles/filedetails/?id=3858933112) 訂閱，或從 [GitHub Releases](https://github.com/Ryanrrt/spw-emby-plugin/releases) 下載最新版本的 `.spmod` 檔案。
2. 在 SPW 開啟「設定 → 創意工坊 → 模組管理」，匯入並啟用 **SPW Emby**，授予「允許修改應用程式行為與介面（`class-transform`）」權限後重新啟動 SPW。
3. 從左側導覽列點選 **「Emby」**，輸入 Emby 伺服器網址、使用者名稱與密碼，點選「連線並儲存」。
4. 點選 **「立即同步到 SPW 音樂庫」**（或等待啟動自動同步完成），之後即可直接回到 SPW 原生的「歌曲／專輯／藝術家／播放清單」頁面瀏覽與播放。

## 從原始碼建置

```powershell
# 使用本機安裝的 SPW 執行完整測試、實際 SPW ABI、Coil3／Room 橋接與 DPAPI 驗證並封裝 .spmod
.\build.ps1

# 僅執行 Java 核心、多語系、同步引擎與通訊協定回歸測試
.\build.ps1 -TestOnly

# 無本機 SPW 環境的獨立建置
.\build.ps1 -Standalone
```

## 授權條款

本專案採用 [MIT 授權條款](LICENSE)，為非官方第三方外掛，與 Salt Player、Emby 均無從屬關係。
