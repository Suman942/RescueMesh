# Security and privacy

![Authentication and security flow](diagrams/images/16-security.svg)

## Enrollment and trust

Exercise enrollment is online and uses a single-use high-entropy invitation plus a server nonce and signing-key proof of possession. Bind the challenge to the intended realm, device ID and public key. Store invite and refresh credentials as hashes where applicable. Keep private P-256 keys in Android Keystore. Server-signed credentials are short lived and revocable. Offline peers verify the pinned issuer, realm, expiry and a cached revocation list. Online ingestion checks current revocation.

## Authenticity and confidentiality

Use TLS for API traffic, an established JOSE library for ES256 signatures and a standard JWE envelope with ECDH-ES plus A256GCM to encrypt notes and coordinates to the backend public key. The sender verifies the exercise encryption key during enrollment and caches the key with its validity window. Keep receipt and enrollment signing keys separate. Retain old decrypt keys only through the acceptance window for enrolled devices. Use authenticated encryption at rest for origin SOS detail fields with a Keystore-protected key and app-internal storage. Exclude sensitive app data from cloud backup. Restrict database and backup access and encrypt disks.

Nearby peers prove certificate possession with signed fresh challenges and the local transport-session binding. A trusted peer ACK is evidence of the peer's claim only. Origin signatures and server receipts are verified independently. Replay is bounded by a signed expiration, durable ID and digest tracking, server idempotency and handshake nonces. Reject unregistered origins, malformed frames, signature failures, oversized messages, wrong realms and conflicting message IDs. Apply per-peer queue limits and gateway/account/IP rate limits. Audit enrollments, rejections, permission changes and incident status events without location or notes.

## Operator authorization and residual risk

Use OIDC Authorization Code with PKCE and a same-origin backend session. Store the session in a Secure, HttpOnly, SameSite cookie and verify an anti-CSRF token for mutations. Backend role and realm checks apply to every incident query and mutation. Operators see exact location only inside their assigned realm and use individual accounts. Limit precision in exported exercise material and use synthetic demo incidents.

Enrollment and rate limits make abuse harder. An authorized origin can still report false details. An enrolled relay can drop traffic and misreport hops, and offline peers can miss a newly issued revocation. Clock changes can affect local expiry. Traffic metadata can reveal relay activity even with encrypted payloads. Use exercise keys and a staffed verification process before any broader pilot.

- [JWE specification](https://www.rfc-editor.org/rfc/rfc7516)
- [JWA specification](https://www.rfc-editor.org/rfc/rfc7518)
- [JSON Canonicalization Scheme](https://www.rfc-editor.org/rfc/rfc8785)
