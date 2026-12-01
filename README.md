# Send File to TV

A starter Android app for sending files between Android phones and Android TV / Google TV over the same local Wi-Fi network.

## Features in this starter

- One app can act as sender or receiver.
- Local TCP/HTTP transfer on port `8765`; no cloud service or internet connection is used for the transfer.
- TV receiver displays its local IPv4 address and a random six-digit PIN.
- PIN check before accepting a file.
- Streams files in 256 KiB buffers instead of loading the whole file into memory.
- GitHub Actions builds a debug APK and publishes it as a workflow artifact.

## Build locally

1. Install Android Studio and a JDK 17.
2. Open this folder in Android Studio.
3. Let Gradle sync, then choose **Build > Build Bundle(s) / APK(s) > Build APK(s)**.

Or run:

```bash
gradle assembleDebug
```

APK output: `app/build/outputs/apk/debug/app-debug.apk`.

## Build with GitHub Actions

1. Create a new empty repository on GitHub named `SendFileToTV`.
2. Extract this project ZIP.
3. In the extracted folder, run:

```bash
git init
git add .
git commit -m "Initial Send File to TV app"
git branch -M main
git remote add origin https://github.com/YOUR-USERNAME/SendFileToTV.git
git push -u origin main
```

4. Open the repository's **Actions** tab. The workflow builds the debug APK.
5. Open the successful workflow run and download **Send-File-to-TV-debug-apk** under Artifacts.

## How to use

1. Install the same APK on the Android phone and Android TV / Google TV.
2. Connect both devices to the same Wi-Fi network. A 5 GHz Wi-Fi network generally gives better throughput.
3. On the TV, open the app and select **START TV RECEIVER**.
4. The TV shows its IP address and six-digit PIN.
5. On the phone, enter those details, choose a file, and tap **SEND FILE**.
6. Received files are stored in the app's external Downloads/Received folder. Use the TV's file manager to open them.

## Important notes / current limitations

- This is a functional starter, not a Play Store release. Test on your exact phone and TV.
- The receiver must remain open in the foreground while receiving. Android may stop background work if the app is closed or the device sleeps.
- This first version uses a manual IP/PIN connection; automatic discovery and QR pairing are not included yet.
- The receiver saves to app-specific external storage. Files may not appear in the public Downloads folder on every TV.
- Both devices must be on the same LAN; guest Wi-Fi or router client isolation can block device-to-device connections.
- The app uses HTTP on the local network. The six-digit PIN is a basic local pairing check, not end-to-end encryption. Only use it on a trusted private Wi-Fi network and stop the receiver when finished.
- Actual speed depends on Wi-Fi generation, router, signal strength, device storage, and interference. A 5 GHz/6 GHz Wi-Fi 6/6E/7 network can help, but no app can guarantee a specific maximum speed.
- This starter does not yet include transfer resume, folder transfer, background receiving, or checksum verification.

## Project structure

```text
SendFileToTV/
├── app/
│   ├── build.gradle
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── java/com/example/sendfiletotv/
│       │   ├── MainActivity.java
│       │   └── TransferServer.java
│       └── res/values/styles.xml
├── .github/workflows/build-apk.yml
├── build.gradle
├── gradle.properties
└── settings.gradle
```
