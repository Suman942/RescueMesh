# Mesh SDK architecture

![SDK component architecture](diagrams/images/04-sdk.svg)

![Discovery and connection](diagrams/images/05-discovery.svg)

The reusable Kotlin SDK handles opaque payloads and never parses SOS data. Proposed API surfaces are session start/stop, submit payload with QoS, observe peers and delivery events, claim gateway candidates and import a signed receipt. App-supplied adapters provide certificate trust, storage and time. Durable facts can be queried independently of event subscriptions.

- **Transport adapter.** Advertise, discover, connect, send and disconnect using Nearby Connections P2P_CLUSTER. Translate ephemeral endpoint IDs into session handles.
- **Session manager.** Authenticate device identity before accepting frames. Resolve simultaneous connections by keeping one deterministic session per logical peer. Apply timeouts and bounded connection retries.
- **Frame codec and verifier.** Validate version, bounded bytes, certificates, signatures and expiry before writes. Emit typed validation errors without logging payloads.
- **Relay engine.** Select eligible peers, lease outbox work, enforce per-peer backpressure and persist evidence. Prefer urgent traffic with bounded fairness.
- **Persistence adapter.** Store body, seen IDs, peer outbox, ACKs and receipt tombstones in Room transactions that survive process exit.
- **Streams.** Expose current peers and committed delivery state as Flow. An event collector crash has no effect on persistence.

Tests use a fake transport, virtual clock and deterministic partitions. Nearby remains a direct link transport. Other adapters can be added after the MVP.
