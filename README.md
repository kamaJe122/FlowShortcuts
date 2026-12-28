# Flow 捷徑 (FlowShortcuts) — Android 專注模式自動換桌布 & 多步驟捷徑中心

原生 **Kotlin + Jetpack Compose (Material 3)** 開發的 Android 自動化與專注桌布應用程式，將 iOS「專注模式綁定主畫面/鎖屏桌布」與「捷徑多步驟動作串聯 / 個人自動化」完整移植並深度整合至 Android 底層 API。

---

## 核心功能總覽

### 1. 多組自訂專注模式 + 自動切換桌布 (`FocusScreen` & `FocusModeManager`)
- **內建與無限擴充專注模式**：預設提供「日常預設、工作專注、睡眠模式、深度閱讀、個人時光、運動健身」6 組模式，並可隨時新增自訂專注模式（自選代表色與圖示）。
- **主畫面 / 鎖定畫面桌布獨立或同步綁定 (`WallpaperController`)**：
  - 支援 **「主畫面與鎖屏共用」、「主畫面與鎖屏分別設定」、「僅更換主畫面」、「僅更換鎖定畫面」**。
  - **兩種桌布來源**：
    1. **從手機相簿挑選任意照片**：自動處理 EXIF 旋轉並安全複製至 App 私有空間 (`filesDir/wallpapers/`)，背景排程絕不因 URI 授權過期而失效。
    2. **6 款內建高解析程序化美學桌布**：極光靛藍、靜謐午夜星空 (OLED 護眼)、琥珀暖陽書頁、森林松石綠、動能珊瑚橘、晨光極簡，開箱即用。
- **結束專注自動還原日常桌布**：手動點擊「結束專注」或排程結束時間一到，自動切換回「日常預設」所設定的日常桌布與通知狀態。
- **Android 系統勿擾雙向連動**：支援自動切換 `優先通知 (勿擾)`、`僅鬧鐘`、`完全靜音` 或 `允許所有通知`；開啟「雙向同步」後，從手機下拉控制中心手動開關系統勿擾也會同步切換專注桌布！
- **下拉控制中心磁貼 (`FocusTileService`)** 與 **桌面一鍵釘選圖示 (`LauncherPinHelper`)**。

### 2. 精準時間排程 (`ScheduleCoordinator` & `ScheduleAlarmReceiver`)
- 支援設定多組排程（包含同日如 `09:00 → 18:00` 與跨午夜如 `23:00 → 07:00`），自選星期一至星期日。
- 透過 `AlarmManager.setExactAndAllowWhileIdle` 搭配開機廣播 (`BOOT_COMPLETED`) 與 `WorkManager` 巡檢，待機休眠下依然準時切換專注模式與桌布。

### 3. iOS 風格多步驟「捷徑動作編輯器」(`ShortcutsScreen` & `ShortcutRunner`)
支援自由新增、排序（上移/下移）、測試執行與釘選至桌面，涵蓋 **19 種核心動作積木**：
- **專注與桌布**：切換專注模式、直接更換主畫面/鎖屏桌布
- **系統控制**：設定勿擾等級、調整媒體/鈴聲/鬧鐘/通知音量、調整螢幕亮度、開關手電筒、震動回饋、開啟系統設定面板
- **啟動與連線**：開啟手機已安裝 App（內建搜尋選擇器）、開啟網址/Deep Link、發送 HTTP API 請求 (`GET`/`POST`/`PUT`)
- **Google 地圖**：查路程要多久（開車、機車、大眾運輸、走路，看現在的路況）、查天氣與降雨機率。結果是一句話，下一步用 `{{last_output}}` 就能通知或唸出來。要先在「設定與權限」貼上自己的免費金鑰（Maps Demo Key），只存在手機裡；資料來自 Google Maps
- **通知與文字**：發送自訂系統通知、底部 Toast 提示、中文語音朗讀 (`TextToSpeech`)、寫入剪貼簿（皆支援魔法變數 `{{time}}`、`{{battery}}`、`{{focus_mode}}`、`{{clipboard}}`、`{{last_output}}`）
- **流程邏輯**：等待延遲 (`DELAY`)、視覺化條件判斷 (`IF_CONDITION` If / Then / Else：支援電量門檻、是否充電中、時間區間、目前專注模式、上一步輸出比對、上一步的數字高於多少)

### 4. 個人自動化觸發器 (`AutomationsScreen` & `AutomationMonitorService`)
- 支援 **特定時間、進入專注模式時、離開專注模式時、接上充電器、拔除充電器、電量低於設定百分比、系統勿擾變更** 時，自動切換專注桌布或執行指定捷徑。

---

## 建置指令

```bash
./gradlew testDebugUnitTest assembleRelease
```

打包完成的安裝檔位於：
- `app/build/outputs/apk/release/app-release.apk`
- `app/build/outputs/apk/debug/app-debug.apk`
