# RescueMesh Android

The Android project contains `:app`, the participant UI prototype, `:mesh-sdk`, a direct-peer transport library, and `:transport-demo`, a foreground app for the first two-phone feasibility check.

## Preview the participant app

Open the `android` folder in Android Studio, select the `app` run configuration, and run it on an emulator or phone. The SOS form includes category selection, an optional note, optional GPS, and a review dialog. Saving stores a test entry in the phone's Room database. Close and reopen the app, then open History to check persistence. The demo does not transfer SOS messages.

To try GPS, tap **Attach GPS location** and grant precise location while using the app. Use a synthetic fix on the emulator for demos. A phone uses its GPS provider and does not require internet. Review the coordinates, accuracy, and capture time, or remove the fix before saving. The app allows saving without a fix when permission is declined, location is off, or the search times out.

The **Mesh** tab can start and stop foreground discovery, list nearby peers, and confirm a direct connection by matching the code on both phones. The session stops when the app goes into the background. The transport demo can exchange raw test bytes.

To check direct SOS receipt, install the participant app on both phones. Disconnect both phones from the internet while leaving Bluetooth and Wi-Fi radios on. Start discovery, connect, and accept the matching code on both phones. Tap **Send drill fixture** on the sender. The receiver stores the fixed synthetic fixture in **History** before acknowledging it. Tap Send again while waiting to retry the same ID for that peer. After acknowledgement, the next send creates a new drill. Restart the receiving app and check that the fixture remains in History. Participant-entered SOS records, notes, and location stay local during this drill.

For M4 enrollment, open **Mesh → Staging device enrollment** and enter the trusted staging HTTPS origin and a one-time invitation from its operator. The app generates a signing key in Android Keystore and saves the registration returned by the server. A lost registration response can leave the invitation consumed. Contact the staging operator to reconcile the enrollment before resetting the app. Gateway uploads and signed receipt delivery are still pending.

The **Drill delivery** panel shows incoming local saves and outgoing peer confirmations separately. If a connection closes before confirmation, the outgoing receipt stays unconfirmed. Server acceptance is unavailable for this drill.

```powershell
.\gradlew.bat :app:assembleDebug :app:lintDebug :app:testDebugUnitTest
```

The participant APK is at `app/build/outputs/apk/debug/app-debug.apk`. Android Studio can also preview the light SOS screen and dark history screen in `RescueScreen.kt`.

## Build the transport test

Use JDK 17 and install Android SDK Platform 35. From this directory, run:

```powershell
.\gradlew.bat :transport-demo:assembleDebug
```

The APK is at `transport-demo/build/outputs/apk/debug/transport-demo-debug.apk`. Open the `android` directory as the Gradle project when using Android Studio.

## Two-phone test

1. Install the debug APK on two Android 10+ phones with Google Play services. Label them A and B in the app.
2. Turn off mobile data and disconnect from Wi-Fi networks on both phones. Keep Bluetooth and Wi-Fi radios enabled for nearby links. On API levels that require it, leave system location enabled for discovery.
3. Start both sessions and grant the requested permissions. On A, select B to connect. Compare the verification code on both phones and confirm on each.
4. Send a different test message from each phone. Verify each message in the receiving phone's log. The sender's transfer-completed message records transport completion.
5. Disconnect and reconnect, then repeat the exchange. Stop both sessions and check that the peer list clears. Deny a permission once and verify that the app points to permission recovery.

Record phone models, Android versions, radio state, and any Nearby error codes. A build or emulator run leaves the physical-device checkpoint open.

The transport uses Nearby Connections `P2P_CLUSTER` and supports byte payloads up to 1 KiB in this demo. Peer IDs are temporary. The demo closes the session when it leaves the foreground. Durable acknowledgements, authenticated RescueMesh envelopes, multi-hop forwarding, and the mobile SOS screens follow in later phases. [Nearby permissions and setup](https://developers.google.com/nearby/connections/android/get-started) · [Nearby connection authentication](https://developers.google.com/nearby/connections/android/manage-connections)
