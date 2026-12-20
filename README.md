# SpeakerHeadphoneSwitchMobile

以 [SpeakerHeadphoneSwitch](https://github.com/huang1988pioneer/SpeakerHeadphoneSwitch) 的「先降低音量、再切換、最後恢復」概念為基礎，改成手機上的音訊路由工具：

- 手機喇叭
- 有線耳機（3.5 mm、USB-C/Lightning 音訊轉接器）
- 藍牙喇叭（A2DP / BLE speaker）
- 藍牙耳機（A2DP / HFP / BLE）

每個已列舉的裝置都可以指定成四種**本 App 預設角色**之一：預設喇叭、預設耳機、預設藍牙喇叭、預設藍牙耳機。角色會保存裝置 UID 與名稱，重新連線後自動嘗試恢復；裝置未連線時不會虛構成可用路由。

本專案提供兩個原生 App target：

| 平台 | 實作 | 目標版本 |
| --- | --- | --- |
| Android | Kotlin + Android SDK（無第三方 UI 依賴） | Android 8.0（API 26）以上 |
| iOS | Swift + SwiftUI + AVAudioSession | iOS 16.0 以上 |

## Android 介面預覽

[下載 Android 測試版 APK](https://github.com/huang1988pioneer/SpeakerHeadphoneSwitchMobile/releases/latest) · 適用於 Android 8.0 以上

> 從 v1.0.0 升級至 v1.1.0 或更新版時，因測試版簽章不同，需先解除安裝舊版。解除安裝會清除本 App 的預設裝置偏好。

| 藍牙耳機已連線，仍使用手機喇叭 | 切換完成，使用藍牙耳機 | 展開預設裝置 |
| :---: | :---: | :---: |
| <img src="docs/screenshots/connected.png" width="300" alt="Pixel 8 喇叭使用中，可切換至藍牙耳機"> | <img src="docs/screenshots/active.png" width="300" alt="AirPods Pro 使用中，可切換回喇叭"> | <img src="docs/screenshots/defaults.png" width="300" alt="展開預設裝置，顯示藍牙優先選項與四種預設角色，AirPods Pro 已設為預設藍牙耳機"> |

點選金色按鈕即可切換輸出。點選裝置旁的星號可指定預設裝置，展開「預設裝置」即可查看或清除偏好。

截圖取自 Android 模擬器，使用模擬的 Pixel 8 與 AirPods Pro 連線狀態。安裝版會顯示手機實際偵測到的裝置。

## 音量與裝置偏好

- 拖動「目標」滑桿可設定 0% 至 100%，預設為 50%。拖動時只保存偏好，下次切換成功後才套用。若想立即套用且保留目前輸出，點選「對齊音量至 N%」。
- 在「預設裝置」中，可分別開啟喇叭與耳機的藍牙優先選項。預設優先使用手機喇叭和有線耳機。點選星號可指定同類裝置中的首選。
- 若藍牙裝置分類錯誤，在「預設裝置」中點選裝置名稱，可指定為藍牙喇叭、藍牙耳機，或恢復自動判斷。Android 無法取得裝置位址時可能以名稱辨識，同名裝置可能共用分類。
- 已指定的裝置離線時會顯示提示。快速切換會先找同類裝置，再找另一種連線方式。只有手機喇叭和藍牙喇叭時，仍可在兩者間切換。

## 重要的手機平台限制

手機不允許一般 App 像 Windows `IPolicyConfig` 一樣改變「整支手機／其他 App」的全域預設輸出。這個版本切換的是**本 App 的音訊 session/track**：

- Android 以 `AudioTrack.setPreferredDevice`（媒體）與 Android 12+ 的 `AudioManager.setCommunicationDevice`（通訊）套用路由；其他 App 的音訊不會被強制搬移。
- iOS 以 `AVAudioSession` 控制本 App，外接裝置的精確選擇交給系統 `AVRoutePickerView`。iOS 不提供第三方 App 寫入系統音量或全域輸出裝置的 API。
- Android 的 A2DP 裝置通常只回報「藍牙音訊」類型；程式會依裝置名稱與 BLE speaker 類型辨識藍牙喇叭，若 OEM 沒有提供可辨識名稱，仍會保留原始裝置名稱供手動選擇。
- 音量百分比只代表本 App 的音訊增益。Android 使用靜音 AudioTrack，以 setVolume 的回傳結果確認寫入，未啟用時不顯示數值。iOS 讀回 App 混音器的增益。這些數值無法反映耳機實際音量，也不會改變系統音量。

若需求是讓 Spotify、YouTube 等其他 App 一起切換，請使用 Android 系統輸出切換器或 iOS 控制中心；App 內提供開啟系統設定／路由選擇器的入口。

## Android 建置

先設定 Android SDK（`ANDROID_SDK_ROOT` 或 `ANDROID_HOME`），再執行：

```bash
cd android
export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home
./gradlew assembleDebug
```

產物位於 `android/app/build/outputs/apk/debug/app-debug.apk`。若使用 Android Studio，直接開啟 `android/` 即可。

要驗證發行變體，可執行 `./gradlew assembleRelease`；沒有 signing 設定時，產物會是
`android/app/build/outputs/apk/release/app-release-unsigned.apk`。

## iOS 建置

需要 Xcode 與 `xcodegen`：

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
Release target 建置，並輸出 `dist/SpeakerHeadphoneSwitchMobile-v1.0.0-ios-unsigned.ipa`：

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

## 行為與回復

切換過程固定顯示三個步驟：

1. 將本 App 的音訊閘門降到 0（不改系統主音量）。
2. 套用目標路由並等待系統回報。
3. 將本 App 音量設為已儲存的目標值，再確認目前路由。

若目標裝置消失、系統拒絕路由或驗證逾時，服務會回報失敗並嘗試恢復原本路由及音量；不會把未驗證的狀態顯示成「切換完成」。
