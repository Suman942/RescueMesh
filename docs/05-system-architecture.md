# System architecture

![High-level architecture](diagrams/images/01-system.svg)

![End-to-end SOS flow](diagrams/images/02-sos-flow.svg)

Four independently bounded components are shipped as an Android app, an SDK library module, a FastAPI modular monolith and a static dashboard build. The app depends on the SDK public API. It also owns the HTTPS gateway client. Backend and dashboard communicate through a versioned REST API. PostgreSQL is private to the backend.

The Android app creates typed SOS data, encrypts it for the exercise backend and submits opaque bytes to the SDK. Nearby carries authenticated peer frames. The relay durably stores envelope and ciphertext, then makes forwarding decisions using only routing metadata. The backend verifies the origin identity, decrypts the payload and commits one incident plus a signed receipt. The dashboard reads authorized incident data over HTTPS.

Failure boundaries follow persistence. A local commit precedes peer ACK. A server commit precedes the signed receipt. A gateway retry repeats the same identifier. Operator acknowledgement is a separate server-side action. The MVP keeps peer networking in user-activated sessions and dashboard refresh in polling. This reduces Android lifecycle and server deployment complexity.

- [Android](06-android-architecture.md)
- [SDK](07-mesh-sdk-architecture.md)
- [Backend](09-backend-architecture.md)
- [Dashboard](10-dashboard-architecture.md)

Google's Cluster strategy supplies direct connections within radio range. RescueMesh implements message propagation across those connections. [Nearby Connections strategies](https://developers.google.com/nearby/connections/strategies)
