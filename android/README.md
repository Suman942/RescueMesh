# RescueMesh Android

See the [queued SOS relay plan and sequence diagram](../docs/19-queued-sos-relay.md) for authenticated transfer and the two-phone acceptance test.

For a direct staging test, enroll the phone, go offline, and save a fresh synthetic SOS. Reconnect without tapping Upload. WorkManager schedules the pending SOS for upload when connected, and History changes to **Accepted by staging** after the receipt is saved. The entry provides a message ID for **Mesh → Staging incident status**. **Upload test SOS to staging** is available as a manual retry. Android postpones background work after a force-stop until you reopen RescueMesh.

The Android project contains `:app`, the participant UI prototype, `:mesh-sdk`, a direct-peer transport library, and `:transport-demo`, a foreground app for the first two-phone feasibility check.

## Preview the participant app

Open the `android` folder in Android Studio, select the `app` run configuration, and run it on an emulator or phone. The SOS form includes category selection, an optional note, optional GPS, and a review dialog. Saving stores a test entry in the phone's Room database. Close and reopen the app, then open History to check persistence. The demo does not transfer SOS messages.

To try GPS, tap **Attach GPS location** and grant precise location while using the app. On a phone, stay on the SOS screen for up to 30 seconds with a clear view of the sky. Capture uses the GPS provider and works offline. Use a synthetic fix on the emulator for demos. Review the coordinates, accuracy, and capture time, or remove the fix before saving. The app allows saving without a fix when permission is declined, location is off, or the search times out.

The **Mesh** tab can start and stop foreground discovery, list nearby peers, and confirm a direct connection by matching the code on both phones. The session stops when the app goes into the background. The transport demo can exchange raw test bytes.

To check direct SOS receipt, install the same participant app build on both phones. Disconnect both phones from the internet while leaving Bluetooth and Wi-Fi radios on. Start discovery, connect, and accept the matching code on both phones. In **Mesh**, tap **Send drill fixture** on the connected peer, choose a practice category, and confirm the send. The receiver stores that category in **History** before acknowledging it. Use the retry action in **Drill delivery** to resend the same drill. Restart the receiving app and check that the drill and its category remain in History. Participant-entered SOS records, notes, and location stay local during this drill.

For M4 enrollment, open **Mesh → Staging device enrollment** and enter the trusted staging HTTPS origin and a one-time invitation from its operator. The app generates a signing key in Android Keystore and saves the registration returned by the server. A lost registration response can leave the invitation consumed. Contact the staging operator to reconcile the enrollment before resetting the app. Gateway uploads and signed receipt delivery are still pending.

After enrollment, saving a new test SOS also saves its signed, encrypted envelope in the durable Room outbox. **Queued locally for mesh delivery** appears in History after the transaction completes. Earlier entries and entries saved before enrollment have no envelope. The outbox is ready for relay integration. The current Mesh drill sends its own practice message.

The **Drill delivery** panel shows incoming local saves and outgoing peer confirmations separately. If a connection closes before confirmation, the outgoing receipt stays unconfirmed. Server acceptance is unavailable for this drill.

The receiver's **History** shows **Received from [peer name]**, using the name advertised during Nearby pairing. Once the receiver confirms the new drill, the sender also saves it to **History** with **Received and saved by [peer name]**. These practice entries stay outside the SOS outbox.

### M7 staging incident status

On an enrolled origin phone, open **Mesh → Staging incident status**, enter the message ID of an incident already submitted under that device identity, and tap **Refresh incident status**. After an operator acknowledges the incident on staging, refresh again to see **Acknowledged by operator**. Turn off internet access and retry to check that the last known result remains visible. The panel uses the authenticated origin status response. It does not create an incident or validate the signed delivery receipt.

### M6 recovery and TalkBack checks

- With TalkBack enabled and internet disabled, select an SOS category, skip GPS, review the request, save it, and find it in History. Repeat at a larger system font size.
- Deny precise location, then repeat with device location switched off. Check that the appropriate settings action and GPS retry are available and that saving without GPS still works.
- Deny Nearby permissions. Check that the Mesh screen explains how to retry or open app settings, and that the SOS tab still works.
- On two phones, disconnect the target peer during a drill. Check that the receipt stays unconfirmed and reconnect or retry when the same peer is available. Check that TalkBack announces the delivery change.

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
