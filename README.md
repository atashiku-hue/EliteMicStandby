# EliteMicStandby · 耳機聽寫待命

EliteMicStandby manages Jabra Elite 10 earbuds and prepares their microphone for dictation. It releases the voice route when media or calls take priority. The dictation part also works with other Bluetooth headsets. It runs on Android 12 or later. See [Releases](https://github.com/atashiku-hue/EliteMicStandby/releases) for debug APKs and release notes.

## 管理耳機 · Earbud manager（0.7.0）

| | 這支 App | Jabra Sound+ |
|---|---|---|
| 左耳、右耳、充電盒電量 | ✓ | ✓ |
| 降噪／通透／關閉、通透強度 | ✓，下拉選單也能切 | ✓ |
| 五段等化器和現成曲線 | ✓ | ✓ |
| 按鍵改功能（聽音樂、來電、通話中） | ✓ | ✓ |
| 拿下暫停、提示聲、自動關機 | ✓ | ✓ |
| 讓耳機響 | 附近找得到，沒有地圖 | ✓，有地圖 |
| 韌體更新、空間音效、改耳機名稱 | — | ✓ |
| 先開耳機麥克風給聽寫用、記錄是哪支麥克風在收 | ✓ | — |

每次改設定都會再讀一次耳機，畫面顯示的是耳機回報的值。耳機沒有套用，畫面會改回去並說明。兩個 App 搶同一條藍牙線，用這支之前要到手機設定把 Sound+「強制停止」，只滑掉不算；連不上時首頁有按鈕直接帶過去，也能複製連線紀錄看卡在哪一步。要用 Sound+ 時，從「設定 → 讓出連線，打開 Sound+」過去。離開 App 約 8 秒會自動讓出。

只有 Elite 10 和 Elite 85t 可以改設定，其他型號只顯示讀得到的內容。

**Earbud manager.** Battery, sound mode, hear-through level, five-band equalizer, button actions, on-ear pause, prompts and sleep timer are read from the earbuds over Bluetooth serial, and every change is read back before it is shown as done. Settings can be changed only on the Elite 10 and Elite 85t. Force-stop Sound+ first; both apps need the same connection. If it fails, the home page shows why and offers a connection log without addresses.

## 騎車模式 · Riding mode（0.6.0）

直接點懸浮球時，錄音會比藍牙麥克風早開始，那一句多半是手機在收。騎車模式把順序倒過來：先開耳機麥克風，再點懸浮球。

1. 開啟騎車模式。音樂放著，按耳機一下暫停。
2. 聽到「嗶嗶」再點 Typeless 懸浮球。之後不要再按耳機，會變成靜音。
3. 講完留 12 秒接下一句。沒有下一句，音樂自己接回去。

聽到一聲低音，代表那一句是手機在收：照常講完，等「嗶嗶」，下一句就是耳機收。App 首頁會列出最近十句是哪支麥克風收的。點懸浮球要碰手機，請停好車再點；收音時耳機通透可能會關掉。

**Riding mode.** Pausing music from the earbud opens the headset microphone first. Two short beeps mean the microphone is ready; then tap the dictation bubble. One low tone means the phone microphone is recording that phrase. The headset stays ready for 12 seconds between phrases, and music paused this way continues afterwards. Navigation prompts, alarms and gaps between tracks do not open the microphone. Stop the vehicle before touching the phone.

## 使用方法

1. 連接支援通話的耳機，開啟 App 並確認顯示「自動待命已開啟」。如要保留一般音樂與通透模式，維持預設設定。
2. 傳統藍牙耳機連線時，App 會嘗試自動準備耳麥。通知顯示「耳機麥克風好了」後，20 秒內點 Typeless 自己的懸浮球說話。每句結束後可在 12 秒內開始下一句。也可從通知點「準備本次聽寫」，音樂會先暫停，用完再接回去。
3. 「聽寫 → 進階」可以改用耳機的語音助理手勢開麥克風（試驗）。
4. 使用「查看系統收音紀錄」比對錄音輸入。通訊裝置顯示藍牙時，錄音仍可能使用手機麥克風。全機紀錄無法確認錄音屬於哪個 App。

**Quick start.** Connect a headset, enable standby, then use your dictation app’s own controls when the headset input is ready. Media playback, calls and wired or USB microphones take priority. Leaving the voice route open can affect audio quality and battery life.

## Device testing

On v0.5.11, a ZenFone 11 Ultra running Android 16 with Jabra Elite 10 earbuds successfully entered text via Typeless after YouTube playback and after reopening the app. Android reported both headset and built-in microphone inputs during that period. The input for each transcript remains unverified. Version 0.7.0 did not work in its first try on a phone. Version 0.7.2 connected to the settings of an Elite 10 (firmware 4.6.0) on the same phone, read the battery, equalizer and buttons, and switched all three sound modes. In version 0.7.3 the Typeless bubble appeared on the talk page; one phrase was recorded by the phone and a later one by the headset. Version 0.7.5 keeps the text field shut until the headset is ready, keeps an interrupted video paused between phrases, and no longer restarts a video outside the talk page. Measured on that phone without music playing, a plain request for the headset gave sound within about 0.13 seconds in six out of six tries, while its log showed the app asking 1.4 to 1.6 seconds after three phrases had begun. Version 0.7.6 therefore asks as soon as a recording starts. On the phone it was then triggered reliably when speech started about one second after the tap. Version 0.7.7 adds a page that records one sentence through the headset and through the phone, to find out why the dictation text is worse with the headset. The clips stay in the app cache until the next comparison and leave the phone only through the share button. On that phone the headset clip ended at 3.8 kHz and the phone clip at 8 kHz: telephone sound. The system log showed why. The earbuds offer wideband speech, but the phone matched them to its `INTEROP_DISABLE_CODEC_NEGOTIATION` list and used the narrow format each time. An app cannot change that list. Version 0.7.8 reads the part of the list that ships with the phone and can compare the headset over LE Audio, which does not use it. In its first try on the phone, with LE Audio on, the earbuds kept dropping and coming back after the app was opened. The app was asking for their settings over classic Bluetooth, up to twelve times in a row; version 0.7.9 no longer does that while they use LE Audio. That was not enough: with 0.7.9 they still dropped, so LE Audio is not recommended with this pair. The shipped part of the list does not name the earbuds, so the phone added them itself. Cutting the treble off the phone clip hardly changed the text of an offline recognizer in a quiet room, so telephone sound alone does not explain the wrong words. Version 0.8.0 gives every step of the talk page and the tests its own colour and words, and adds a reading test that marks what the dictation app wrote against the sentence on the screen, through the headset and through the phone. That change, riding mode and the music handover have passed automated tests only. You can report another combination using the [compatibility template](.github/ISSUE_TEMPLATE/compatibility.md).

## Permissions and diagnostics · 權限與診斷

- The foreground service uses nearby-device access to identify the headset and phone-state access to yield during calls. On supported Android versions, allow notifications to see the standby status.
- 日常待命不需要麥克風權限。「量目前輸入的音量（六秒）」才會詢問麥克風權限。先結束其他錄音，再依提示安靜兩秒、說話四秒。量測只留裝置與音量統計，不存音檔。
- The system log reports visible recording routes and formats. It cannot attribute another app's audio samples or prove that a transcript is correct. The app has no Internet permission.
- 本工具使用原生音訊路由；操作 Typeless 時直接點其浮球。Jabra 耳機本體的單按沿用耳機自己的通話／靜音行為。Shizuku 和無線偵錯都不是使用條件。

## Build and verify · 自行編譯與驗證

Use JDK 17, Android SDK Platform 34 and Android SDK Build-Tools 34.0.0, and set `JAVA_HOME` and `ANDROID_HOME` to those installations. The included wrapper selects Gradle 8.9 and validates the distribution checksum. First-time builds require network access to download Gradle, Android Gradle Plugin, and test dependencies.

Windows PowerShell:

```powershell
.\gradlew.bat assembleDebug testDebugUnitTest lintDebug
```

macOS / Linux:

```sh
./gradlew assembleDebug testDebugUnitTest lintDebug
```

APK output: `app/build/outputs/apk/debug/app-debug.apk`. 從全新目錄執行上面的指令會編譯主程式、執行單元測試並檢查 Android lint。自建 debug APK 會使用建置者的 Android debug 簽章，不同簽章的 APK 無法彼此覆蓋更新。

## Credits and license · 來源與授權

The Android Bluetooth routing work in [Doug Lynch's BTMicFix](https://github.com/Endda/BTMicFix/tree/d38e6ccfb05d83ede27d99c68a4d2506073b9bd7) informed this implementation. EliteMicStandby was developed separately. The Jabra message format follows the documentation and hardware captures in [Hush](https://github.com/dmitthedazed/hush) (MIT, Elite 10 verified by KonradIT) and [JabraLibre](https://github.com/pLum0/JabraLibre), from which only documented protocol facts were used and no code. See [NOTICE](NOTICE). Typeless and Jabra are named to identify the tested app and headset. This project is not affiliated with GN Audio.

Project code is licensed under the [Apache License, Version 2.0](LICENSE). The Gradle wrapper files are generated by Gradle. Build and test dependencies retain their upstream licenses. The main APK has no external Gradle runtime dependencies.
