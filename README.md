# 喇叭／耳機切換器 · SpeakerHeadphoneSwitchMobile

一鍵切換本 App 的音訊輸出，支援手機喇叭、有線耳機、藍牙喇叭與藍牙耳機。切換前可以先在目前裝置試聽目標音量。

[下載 Android v1.3.1 測試版 APK](https://github.com/huang1988pioneer/SpeakerHeadphoneSwitchMobile/releases/download/v1.3.1/SpeakerHeadphoneSwitchMobile-v1.3.1-android-debug-signed.apk) · [版本紀錄與 SHA-256](https://github.com/huang1988pioneer/SpeakerHeadphoneSwitchMobile/releases/tag/v1.3.1)

- **Android 8.0 以上**可安裝測試版。v1.3.1 使用 CI 臨時 Debug 簽章。若與舊版簽章不同，請先記下偏好設定再解除安裝舊版，解除安裝會清除本機資料。
- **iOS 16.0 以上**提供 SwiftUI 原始碼，需自行使用 Xcode 建置。
- **只控制本 App**。若要切換 Spotify、YouTube 等其他 App 的輸出，請使用系統輸出選擇器。

## Android 介面預覽

| 藍牙耳機已連線，仍使用手機喇叭 | 切換完成，使用藍牙耳機 | 展開預設裝置 |
| :---: | :---: | :---: |
| <img src="docs/screenshots/connected.png" width="300" alt="Pixel 8 喇叭使用中，可切換至藍牙耳機"> | <img src="docs/screenshots/active.png" width="300" alt="AirPods Pro 使用中，可切換回喇叭"> | <img src="docs/screenshots/defaults.png" width="300" alt="展開預設裝置，顯示藍牙優先選項與四種預設角色，AirPods Pro 已設為預設藍牙耳機"> |

截圖取自 Android 模擬器。Pixel 8 和 AirPods Pro 為示範資料，安裝版會讀取實際裝置。

## 開始使用

1. 先將耳機或喇叭連到手機。Android 若只有手機喇叭可用，點選「開啟藍牙設定」即可前往配對。回到 App 後，也可以點「重新掃描」。
2. 拖曳「目標」滑桿設定 0% 至 100% 的音量，預設為 50%。點「試聽」會在**目前的輸出裝置**播放兩個短音，保留原本的 App 音量。目標值為 0% 時，試聽按鈕停用。
3. 點選金色切換按鈕或清單中的裝置。App 會先將自己的音量降至 0%，確認輸出裝置後套用目標音量，再次核對路由。若只想變更本 App 音量，點選「對齊音量至 N%」即可。

試聽音使用獨立音軌。音量百分比代表 App 內的增益，耳機的實際音量還會受到手機音量和裝置本身影響。

## 預設裝置與藍牙偏好

- 點選星號，可在手機喇叭、有線耳機、藍牙喇叭、藍牙耳機四個類別各指定一台首選裝置。展開「預設裝置」可查看或清除偏好。
- 預設優先使用手機喇叭和有線耳機。喇叭與耳機可以分別開啟藍牙優先。指定裝置離線時，App 會提示並改找可用裝置。
- 若 App 把藍牙喇叭辨識成耳機，可在「預設裝置」中點選裝置名稱，手動更改種類或恢復自動判斷。
- Android 會優先比對裝置識別碼。舊版設定或無法取得穩定位址時，僅在同類別有唯一同名裝置時才用名稱配對。若名稱有重複且無法確認身分，請重新指定星號。

## 運作方式與限制

本專案沿用 [桌面版](https://github.com/huang1988pioneer/SpeakerHeadphoneSwitch) 的切換順序。手機版不更改系統主音量或其他 App 的預設輸出。

- Android 使用靜音的 `AudioTrack` 追蹤媒體輸出。Android 12 以上也會在支援時請求通訊裝置。只有媒體音軌回報的輸出符合目標，才會顯示「切換完成」。離開畫面後會暫停追蹤。
- iOS 使用 `AVAudioSession` 和 App 混音器。若 iOS 未列出想使用的耳機，請用右上角的系統輸出選擇器。
- 若輸出裝置斷線或無法驗證音訊路由，App 會嘗試復原。請依畫面提示確認目前裝置，必要時重新掃描。

## Android 建置與測試

請準備 JDK 17 和 Android SDK 35，設定 `JAVA_HOME` 和 `ANDROID_HOME`。

```bash
cd android
./gradlew testDebugUnitTest lintDebug assembleDebug
```

產物位於 `android/app/build/outputs/apk/debug/app-debug.apk`。若使用 Android Studio，直接開啟 `android/` 即可。

執行 `./gradlew assembleRelease` 可驗證發行組態。未設定簽章時，產物會是
`android/app/build/outputs/apk/release/app-release-unsigned.apk`。

### 自動發布 Android 測試版

更新 Android 的 `versionName` 與 `versionCode` 後，推送對應的新標籤（例如 `v1.3.1`）。GitHub Actions 會執行單元測試、Lint 和 Debug 建置。若 APK 版本與標籤不符或 Lint 回報錯誤，發布會中止。通過後，GitHub Release 會附上 APK 與 `SHA256SUMS.txt`。

一般分支推送不會發版。每次建置使用臨時 Debug 簽章，簽章不同的版本無法直接覆蓋安裝。

## iOS 建置

請先安裝 Xcode 與 `xcodegen`。

```bash
cd ios
xcodegen generate
xcodebuild -project SpeakerHeadphoneSwitchMobile.xcodeproj \
  -scheme SpeakerHeadphoneSwitchMobile \
  -sdk iphoneos -destination 'generic/platform=iOS' \
  CODE_SIGNING_ALLOWED=NO CODE_SIGNING_REQUIRED=NO build
```

若 `xcodebuild` 回報尚未同意 Xcode license，請先在具備管理員權限的 Terminal 執行
`sudo xcodebuild -license`，再重試上述指令。

沒有 Apple signing identity 時，建置結果只能作為 unsigned/ad-hoc 開發產物，不能宣稱可直接安裝或送 TestFlight。可用 `scripts/build-ios-unsigned-ipa.sh` 封裝 unsigned IPA。

腳本會自動產生 Xcode project（必要時設定 `REGENERATE_PROJECT=1`）、以 generic iPhoneOS
Release target 建置，並輸出 `dist/SpeakerHeadphoneSwitchMobile-v1.3.0-ios-unsigned.ipa`。

```bash
./scripts/build-ios-unsigned-ipa.sh
```

可將輸出路徑作為第一個參數傳入。腳本會執行 `unzip -t`，並拒絕含有 `._*` 或
`__MACOSX` AppleDouble metadata 的 IPA。

## 專案結構

```text
android/                         Android 原生 target
  app/src/main/.../AudioRoute*   裝置分類、列舉與安全切換服務
  app/src/main/.../MainActivity  深色高對比手機 UI
ios/                             SwiftUI 原生 target
  SpeakerHeadphoneSwitchMobile/Services/AudioRouteController.swift
  SpeakerHeadphoneSwitchMobile/Views/ContentView.swift
scripts/build-ios-unsigned-ipa.sh
```
