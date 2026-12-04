# Queued SOS relay implementation plan

The first milestone takes a test SOS already queued on phone A, transfers its signed and encrypted envelope to an authenticated phone B, and confirms receipt on A only after B commits it. Both devices use the same staging realm and can run the test offline after enrollment.

```mermaid
sequenceDiagram
    participant A as Phone A app
    participant AQ as A Room outbox
    participant B as Phone B app
    participant BI as B Room inbox
    A->>AQ: Save SOS history and signed encrypted envelope
    AQ-->>A: Commit and show Queued locally
    A->>B: Connect using Nearby and confirm matching codes
    Note over A,B: Both derive a local binding from the Nearby authentication token
    A->>B: HELLO with certificate and fresh nonce
    B-->>A: HELLO with certificate and fresh nonce
    A->>B: Send signed AUTH transcript
    B-->>A: Send signed AUTH transcript
    alt Peer identity verified on both phones
        A->>AQ: Load eligible unexpired envelope
        A->>B: DATA with origin certificate and hop count 1
        B->>B: Verify origin signature, realm, expiry, and hop count
        B->>BI: Insert or compare existing ID and digest in one transaction
        alt Commit succeeds or identical copy is already committed
            BI-->>B: Durable receipt
            B-->>A: PEER_ACK with message ID, digest, and hop count
            A->>AQ: Match peer and outstanding send, then commit evidence
            AQ-->>A: Show Received by a peer in SOS History
        else Conflict or save failure
            BI-->>B: Reject transfer
            Note over A,B: A keeps the request pending for eligible retries
        end
    else Peer identity rejected
        Note over A,B: A keeps the encrypted envelope queued
    end
```

## Implementation order

1. **Transport foundation.** Expose a scoped SHA-256 binding and the initiator role for confirmed Nearby connections. Let the participant app carry bounded 24 KiB protocol frames. Keep the standalone transport demo at its existing size limit. This slice is implemented. Verify that both phones derive the same binding and opposite roles on a real Nearby link before relying on it.
2. **Certificate trust and peer authentication.** Provision the exercise signing public key through the trusted staging HTTPS origin. Verify it against the existing local certificate before saving it for offline use. Provide an online refresh path for already-enrolled phones. Validate the certificate signature, issuer, audience, realm, key, and validity interval. Use two fresh nonces, ordered device identities, and the local link binding in the signed handshake transcript. Exchange relay frames only after both proofs pass. Clear authentication on disconnect and ignore delayed events from previous links.
3. **Transfer and durable receipt.** Read eligible frames from the outbox and advance the hop count. Validate the received origin certificate, detached signature, freshness, and hop limit. Use one Room transaction to store the encrypted envelope by message ID and digest or recognize an identical replay. A different digest for the same ID fails the check. Send a bounded peer acknowledgement only after the transaction succeeds. Keep the note and exact location encrypted.
4. **Delivery evidence and retries.** Tie acknowledgements to a pending send on the authenticated link using peer identity, message ID, digest, and hop count. Save receipt evidence before updating History. On disconnect or timeout, retain pending work and reuse the same message ID and digest for bounded retries. Stop retries when the envelope expires. Keep server acceptance and operator acknowledgement separate.
5. **Two-phone acceptance.** Enroll A and B in the same exercise realm. Take both offline, queue a test SOS on A, pair both phones, and confirm A shows **Received by a peer**. Restart B and verify one stored encrypted copy remains. Repeat with a lost acknowledgement and check that the replay creates no duplicate. Exercise wrong-realm peers, expired certificates and envelopes, reconnects, and persistence failure before moving on to A–B–C forwarding.

The transport test and the queued SOS relay serve different purposes. Matching Nearby codes establishes a local radio link. Certificate proof establishes the exercise identity used for relay. A transport send callback only confirms byte transfer. The acknowledgement is evidence of persistence on the recipient.

See the [mesh protocol](08-mesh-networking-protocol.md) for frame fields and bounds and the [competition demo plan](18-competition-demo-plan.md) for subsequent gateway and operator checks.

## Staging upload and operator flow

```mermaid
flowchart TD
    A["A saves a test SOS"] --> Q["Encrypted envelope waits in A's Room outbox"]
    Q -->|"Direct staging test · implemented"| D["A comes online and WorkManager uploads the saved SOS"]
    Q -->|"First-hop offline relay"| B["Authenticated B commits the same encrypted envelope"]
    B -->|"Durable peer acknowledgement"| P["A shows Received by a peer"]
    B -->|"B reconnects to internet"| G["B uploads the original SOS when online"]
    D --> S["Staging checks the origin signature and stores one incident"]
    G --> S
    S --> R["Server returns receipt for that message ID and digest"]
    R -->|"HTTPS response to A · implemented"| H["A stores receipt and shows Accepted by staging"]
    S --> O["Operator acknowledges the staging incident"]
    O --> L["A looks up its message ID in Staging incident status"]
```

For the direct staging test, enroll A, save a fresh synthetic SOS while offline, then reconnect to the internet without tapping Upload. WorkManager schedules each pending Room entry as unique, network-constrained work. The app reuses the signed outbox bytes and posts the original envelope to `/v1/sos` with a device access token. It checks the HTTPS receipt's realm, message ID, and envelope digest before storing it in Room. Transient failures retry with exponential backoff, up to five attempts per scheduled job. A failed or interrupted request leaves the envelope available for manual retry with the same ID. A retry after a lost response can recover the server's existing receipt. Reopening the app reconciles unscheduled pending entries, including after a force-stop.

After **Accepted by staging** appears, copy the SOS message ID from History and check **Mesh → Staging incident status** while online. An authorized operator must acknowledge the incident separately before that status can appear. The direct staging test records an authenticated HTTPS response. Before relaying server receipts between phones, provision the receipt verification key and verify the detached signature independently.

## First-hop relay test

Deploy the backend version that provides `GET /v1/device-auth/peer-trust` and install the matching Android APK on both enrolled phones. They must have invitations from the same exercise realm. While online, on both phones open **Mesh → Queued SOS relay → Prepare offline relay**. The app fetches the verifier over its enrolled HTTPS origin and checks its own certificate against that verifier before persisting it.

Disconnect both phones from the internet with peer radios enabled, then save a fresh synthetic SOS on A. Start Mesh and pair the phones. After the offline nonce and link-binding proofs pass, A sends the original envelope automatically. B stores its encrypted copy before sending a matching acknowledgement. Open A's History to see **Received by a peer**. Open B's History to find the **Relayed SOS** card and compare its message ID with A's. Restart B while offline to check that the card persists. Reconnect only B to the internet and verify B's card changes to **Accepted by staging**. The two phones can attempt upload independently, and staging deduplicates by the original message ID and immutable digest.

B's History displays delivery metadata while the envelope is in the relay inbox. New cards show the sender's paired device name. Older envelopes display **Received from a nearby phone**.

For enrollment and relay preparation on both phones, download the [setup explainer (MP4)](rescuemesh-prepare-offline-relay.mp4?raw=true).

The first-hop relay retains encrypted payloads until expiry, caps the inbox at 256 active entries, and accepts an identical retry without adding a copy. Delayed A–B–C forwarding and mesh propagation of signed server receipts remain separate phases.

## Previously verified checkpoints

- The two-phone offline practice drill passed. A showed that B saved the Supplies drill, and B still displayed it after a force-stop and restart.
- Staging enrollment and offline SOS persistence passed on a physical phone.
- Direct upload and status lookup passed. History showed **Accepted by staging** for the Supplies SOS, and the lookup showed **Received by server**.
- Automatic upload after reconnect passed on a physical phone. The queued SOS reached **Accepted by staging** without using the manual upload button.
- First-hop transfer passed on two physical phones. A showed **Received by a peer** and its message ID matched B's durable relay inbox. Upload of that relayed SOS from B still needs a live check.
