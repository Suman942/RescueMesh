# REST API design

[OpenAPI contract](api/openapi.yaml) defines request, response and shared error schemas. Relative paths refer to the staging HTTPS origin. Limit request bodies to 512 KiB and sync batches to 25. Return JSON errors with a stable code and request ID. Add Retry-After on 429 and transient 503 where available.

- **Device challenge and enrollment.** POST /v1/device-auth/challenges, POST /v1/devices and POST /v1/device-auth/tokens use single-use, 60-second server challenges. Enroll requires a valid invitation with public key. Token challenge requires a registered, unrevoked device and matching key. Bind each proof to audience, purpose, realm, device, nonce and key. Consumed or conflicting proofs return 409. Token lifetime is at most 15 minutes. A lost enrollment response can be recovered by proving possession to a token challenge and initiating an operator-assisted enrollment recovery for the existing device.
- **SOS submission and sync.** POST /v1/sos handles one item. POST /v1/sync returns outcomes in request order. Device bearer token identifies the submitting gateway. Origin signature and enrollment are verified separately. A valid accepted duplicate recovers the original receipt during the receipt recovery window, even after message expiry. An unknown expired message is rejected. Compare only the immutable envelope digest, never the mutable hop count. A digest mismatch is 409 for a single item and a rejected batch item for sync. Return a retry item for a transient isolated save failure. Reject structurally invalid request bodies before processing any items.
- **Origin state.** GET /v1/devices/me/sos/{messageId} returns the receipt and status when the authenticated device is the origin. Unknown or out-of-scope resources return 404.
- **Operator login.** A same-origin browser redirect flow uses GET /auth/login and GET /auth/callback with OIDC authorization code and PKCE S256. The callback consumes browser-bound login state, verifies the ID token and requires a provisioned issuer/subject identity. It sets a secure session cookie and redirects to the application root. GET /v1/operators/me returns the operator's current role, exercise realm and CSRF token. Failed or expired sessions return 401 from the REST API.
- **Incident reads.** GET /v1/incidents, GET /v1/incidents/summary and GET /v1/incidents/{incidentId} use the signed-in operator's exercise realm. An incident ID outside that realm returns 404. Lists default to 25 incidents with a maximum of 100. The signed cursor binds the realm and filters to the last (received_at, id) pair, ordered descending. A bounding box uses inclusive west,south,east,north coordinates and excludes incidents without locations. Notes are available on detail responses. The reported hop count is the minimum value reported by gateways and is unverified. Conditional list and summary responses use private ETags scoped to the query and operator realm. [HTTP conditional requests](https://www.rfc-editor.org/rfc/rfc9110.html#name-if-none-match)
- **Status writes.** PATCH /v1/incidents/{incidentId}/status requires operator or admin, CSRF token and expected version. Allowed transitions are received → acknowledged or dismissed, acknowledged → in_progress or dismissed, and in_progress → resolved or dismissed. A stale version is 409. On an ambiguous retry, fetch current state before another mutation. Terminal states have no outgoing transition in the MVP.
- **Health.** GET /health/live checks process liveness. GET /health/ready reports 503 on missing DB access or required keys and exposes no internal details.

The decrypted SOS payload uses the SosPayload schema. The app encrypts it before handing opaque bytes to the SDK. A structured origin signature binds the same ciphertext and header validated by the backend. Device clock skew, timestamp order, expiry, hop count relative to maxHops, JOSE limits and location ranges require application validation in addition to schema checks.

## Device proof format

Send a public P-256 JWK with 32-byte, unpadded base64url coordinates when requesting a challenge. For enrollment include the invitation. For token issuance use the registered device ID and key. Sign a compact ES256 JWT with the device's private key and put it in `proofJws`. Include these claims.

- `aud` is `rescuemesh-device-proof`.
- `sub` is the device UUID in canonical string form.
- `purpose` is either `enroll` or `token`.
- `challengeId`, `realmId` and `nonce` come from the challenge response.
- `keyId` is the SHA-256 JWK thumbprint encoded as unpadded base64url. [RFC 7638](https://www.rfc-editor.org/rfc/rfc7638)

The server enforces the challenge's 60-second lifetime. A successful proof consumes the challenge transactionally and enrollment also consumes the invitation. The returned ES256 device certificate has audience `rescuemesh-mesh-peer`, a device public JWK and an expiry of at most seven days. Device access tokens have audience `rescuemesh-device-api` and last at most 15 minutes. Both carry the configured issuer, subject, realm and device key ID. The JOSE header's `kid` identifies the server signing key. Provision the corresponding public signing key to exercise clients through a trusted channel.

## SOS cryptographic encoding

Use lowercase UUIDs and UTC timestamps at seconds precision with either `Z` or `+00:00`. Preserve those timestamp strings when forwarding or retrying. Encrypt the payload as compact JWE with `alg=ECDH-ES`, `enc=A256GCM`, and `kid` set to the encryption JWK from enrollment. Compression is unsupported.

Sign the envelope using detached compact ES256 JWS over RFC 8785 canonical JSON. Exclude `hopCount` and `originSignatureJws`. The receipt uses the same canonicalization with `receiptJws` excluded and a dedicated signing key. Signatures use the default base64url-encoded payload mode. A verified receipt can be recovered for 48 hours after acceptance. [JSON Canonicalization Scheme](https://www.rfc-editor.org/rfc/rfc8785)
