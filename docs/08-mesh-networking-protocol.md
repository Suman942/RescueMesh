# Mesh networking protocol

![Multi-hop forwarding](diagrams/images/06-forwarding.svg)
![Duplicate detection](diagrams/images/07-dedup.svg)
![Store and forward](diagrams/images/08-store-forward.svg)
![Gateway synchronization](diagrams/images/09-gateway.svg)
![Acknowledgement flow](diagrams/images/10-acknowledgements.svg)
![Emergency lifecycle](diagrams/images/11-lifecycle.svg)
![Retry flow](diagrams/images/17-retry.svg)

## Identity and wire format

See the [queued SOS relay implementation plan](19-queued-sos-relay.md) for the two-phone flow and acceptance checks.

The backend enrolls an installation UUID and public P-256 signing key into one exercise realm. Applications pin the exercise trust root. The device certificate binds realm, installation ID, public key, key ID and validity interval. Nearby endpoint IDs are ephemeral connection handles. Peer identity is the certified installation ID demonstrated in a nonce challenge. Reinstalling creates a new identity.

Use bounded UTF-8 JSON frames with a mandatory integer major version of 1. Reject unsupported versions and unknown types before processing. Base64url encodes binary fields. Use RFC 8785 canonical JSON for signed objects and keep protocol numbers within safe integer range. Maximum frame size is 24 KiB and maximum decoded ciphertext is 8 KiB. The DATA frame carries the origin certificate and the OpenAPI Envelope object. The immutable object is Envelope with hopCount and originSignatureJws omitted. It includes protocolVersion, realmId, messageId (UUIDv4), originDeviceId, originKeyId, createdAt, expiresAt, priority, maxHops, payloadType and ciphertextJwe. Use UTC timestamps with seconds precision. The origin signs the UTF-8 canonical bytes via detached ES256 JWS and uses SHA-256 of those same bytes as the envelope digest, serialized as lowercase hex. The compact JWE string is included exactly as received. The scope of hopCount is the current route and it is outside the origin signature.

- **HELLO / AUTH.** Exchange 32-byte random challenges and certificates. Sign a domain-separated transcript including protocol version, both nonces, both certified device IDs, roles ordered by handshake initiator and a binding derived from the local transport session. The Nearby adapter derives the binding as SHA-256 of the raw link authentication token. Each side supplies its own local binding during verification and sends neither the token nor its hash. Only bounded handshake frames are allowed before authentication. Reject missing binding or invalid proof. Verify binding behavior with two physical devices. [Nearby ConnectionInfo reference](https://developers.google.com/android/reference/com/google/android/gms/nearby/connection/ConnectionInfo)
- **DATA.** The top-level fields are `protocolVersion`, `type` set to `DATA`, `originCertificate`, and `envelope`. The nested envelope carries the signed immutable fields and mutable hop count. Sending over the first radio link yields hopCount 1. A receiver at maxHops may upload but may not forward. The Android SDK codec checks structure, version, expiry, and hop bounds. Authenticating the certificate and signature is a separate step before relay.
- **PEER_ACK.** Send message ID, immutable envelope digest, received hop count and accepted or duplicate result on the authenticated session. Apply the ACK only to a matching outstanding send to that peer, so a delayed ACK for an older hop cannot complete newer work. A local rejection does not count as delivered.
- **SERVER_RECEIPT.** Carry the OpenAPI Receipt object and separate relay hop count. Sign the same canonical representation with receiptJws omitted, using the separate receipt signing key. Verify the signature and bind it to the exact message ID and digest before suppressing further sends.

Default hop limit is 6, permitted bounds are 1–8 and maximum SOS lifetime is 24 hours. Allow up to five minutes of future clock skew on createdAt, never extend signed expiry. Time-based cleanup uses current UTC with last trusted server time when available. A clock outside tolerance should surface an actionable warning. A receipt lives up to 48 hours from acceptance and is flooded with its own separate hop budget of 6. Signed receipt content suppresses only the exact matching envelope digest.

## Processing and failure behavior

1. Admit frames from one authenticated session per logical peer. Check size, realm, origin certificate, signature, hop range and expiry. Check origin credential validity at current time and require certificate validity through message expiry.
2. In one transaction, insert first valid copy and its expiry and minimum observed hop, or detect a duplicate by ID and digest. Reject conflicting digests. Identical copies with a smaller valid hop can lower the stored hop and reopen eligible forwarding for peers previously reached with a strictly worse hop. Use bounded hop values and at most three attempts per candidate per hop value.
3. Emit PEER_ACK after commit. Origin UI counts it as nearby receipt. For an eligible peer other than the latest inbound sender, claim queued work. Prefer urgent traffic and send a normal item after five consecutive urgent items if any are ready. Start from 500 ms jittered retry delay, cap at 30 seconds, and release a lease on disconnect. Exhausted work is retried on a fresh authenticated contact subject to a five-minute cooldown and the message TTL.
4. Persist before returning from a send callback. Transport acceptance means only bytes were handed to Nearby. Only authenticated peer ACK completes that peer's work. Conflicting ACK digest is ignored. Across a partition, pending work waits for new eligible peers. Process recovery reclaims leases and reloads persisted messages. Sessions resume after explicit activation.
5. With a network hint, the app claims valid gateway items and uploads batches of up to 25. API authenticates gateway and origin independently. Retry lost responses using the same UUID and digest. Transient failures apply capped exponential backoff and Retry-After. Permanent invalid items are quarantined with a typed reason. Multiple gateways receive the same logical receipt for accepted work.
6. Commit a verified server receipt locally and enqueue it for bounded propagation. Keep a tombstone even if it arrives before DATA. The operator's acknowledgement is a distinct dashboard action. The origin can fetch operator status when online using its own device identity. An offline origin may never see a server receipt or operator update if no return path appears.

Visited-node lists and global routing knowledge are unnecessary. Unique IDs, stable digests, bounded hops, limits, expiration and per-peer durable state constrain loops. Signed content prevents an intermediary from changing priority or lifetime. A dishonest enrolled relay can still lie about hop count or drop traffic. See [security design](13-security-and-privacy.md).
