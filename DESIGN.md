# Mobile audio route design

## Product intent

提供一個一按即完成的手機音訊路由切換器，讓使用者在「手機喇叭」、有線耳機、藍牙喇叭與藍牙耳機之間快速切換本 App 的播放與通訊音訊。視覺語言沿用桌面版的深色面板、金色主操作色與可讀的三步驟狀態。

## Safety contract

桌面版能寫入 Windows endpoint volume；Android/iOS 不提供同等的全域 API。因此 Mobile target 使用自己的音訊閘門（route track/session gain）模擬相同的防爆音順序，並在 UI 與文件中標示「本 App」。媒體路由或音量無法確認時，停止切換並嘗試復原。Android 通訊裝置設定只在支援時附帶請求，不能代替媒體輸出驗證。

## Platform mapping

| 桌面概念 | Android | iOS |
| --- | --- | --- |
| 列舉輸出裝置 | `AudioManager.getDevices(GET_DEVICES_OUTPUTS)` | `AVAudioSession.currentRoute` + `availableInputs` |
| 喇叭 | `TYPE_BUILTIN_SPEAKER` | `.builtInSpeaker` / `overrideOutputAudioPort(.speaker)` |
| 有線耳機 | `TYPE_WIRED_HEADPHONES`, `TYPE_WIRED_HEADSET`, USB | `.headphones`, `.headsetMic`, USB/line out |
| 藍牙喇叭 | A2DP/BLE speaker 類型或裝置名稱線索 | `.bluetoothA2DP`／BLE speaker 名稱線索 |
| 藍牙耳機 | A2DP、SCO、BLE headset | `.bluetoothA2DP`, `.bluetoothHFP`, `.bluetoothLE` |
| 設定路由 | `AudioTrack.setPreferredDevice`; API 31+ `setCommunicationDevice` | `AVAudioSession` + `AVRoutePickerView` |

## App-local default roles

使用者可以在每個裝置列上指定其角色：預設喇叭、預設耳機、預設藍牙喇叭、預設藍牙耳機。Android 使用 `SharedPreferences`，iOS 使用 `UserDefaults`；這些是本 App 的偏好，不是手機的全域預設輸出。快速切換會先尋找已連線且符合角色的裝置，找不到時才退回其他可用路由。

## 試聽

試聽只由使用者按下按鈕觸發。它在目前裝置播放兩個淡入淡出的短音，使用獨立音軌和目標音量。目標為 0% 或輸出未確認時停用。切換、掃描、調整滑桿都不會自動播放。Android 會在音軌開頭保留 300 毫秒靜音以核對輸出。

## Non-goals

- 改變其他 App 的音訊路由或系統主音量。
- 在沒有連接耳機時虛構一個可選的耳機路由。
- 以 session 狀態冒充硬體端點音量或以「呼叫成功」冒充路由已生效。
