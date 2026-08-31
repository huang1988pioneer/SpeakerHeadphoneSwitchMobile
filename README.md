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

## 重要的手機平台限制

手機不允許一般 App 像 Windows `IPolicyConfig` 一樣改變「整支手機／其他 App」的全域預設輸出。這個版本切換的是**本 App 的音訊 session/track**：

- Android 以 `AudioTrack.setPreferredDevice`（媒體）與 Android 12+ 的 `AudioManager.setCommunicationDevice`（通訊）套用路由；其他 App 的音訊不會被強制搬移。
- iOS 以 `AVAudioSession` 控制本 App，外接裝置的精確選擇交給系統 `AVRoutePickerView`。iOS 不提供第三方 App 寫入系統音量或全域輸出裝置的 API。
- Android 的 A2DP 裝置通常只回報「藍牙音訊」類型；程式會依裝置名稱與 BLE speaker 類型辨識藍牙喇叭，若 OEM 沒有提供可辨識名稱，仍會保留原始裝置名稱供手動選擇。
- 「0% → 切換 → 33%」因此是**本 App 音訊閘門**的安全流程，不會偷偷改動手機的實體音量鍵設定。畫面會明確顯示這一點。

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
3. 將本 App 閘門恢復到 33%，再讀回驗證目前路由。

若目標裝置消失、系統拒絕路由或驗證逾時，服務會回報失敗並嘗試恢復原本路由；不會把未驗證的狀態顯示成「切換完成」。
