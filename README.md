# BT Nudge (safe Android starter)

This is a minimal Kotlin Android project based on the supplied code.

Included:
- Nearby Bluetooth device discovery
- Select a device and send one user-approved pairing request
- RFCOMM server for receiving text from another compatible app instance
- Send a text message to a paired device running the same service UUID

Removed:
- Pairing flood
- Rapid-connect / DoS flood
- Hidden RFCOMM channel probing

## Build a free APK with GitHub Actions

1. Create a **public** GitHub repository.
2. Upload the contents of this folder (not the ZIP file itself) to the repository root.
3. Open the repository's **Actions** tab.
4. Select **Build Android APK** and click **Run workflow** (or wait for the automatic build after pushing).
5. Open the completed workflow run, scroll to **Artifacts**, and download `BTNudge-debug-apk`.
6. Extract the downloaded artifact ZIP; install `app-debug.apk` on your Android phone.

The app needs Bluetooth permissions. Android may show system prompts; approve only when you intend to scan, pair, or connect.

Note: sending messages works with another device running a compatible app that listens on the same RFCOMM service UUID. It is not a generic SMS or notification sender.
