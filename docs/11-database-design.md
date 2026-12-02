# Database design

![Room and PostgreSQL entity relationships](diagrams/images/14-database.svg)

## Android Room

All identifiers are UUID strings unless stated. UTC times are stored as epoch seconds. Foreign keys cascade for child work and receipts except receipt tombstones, which must survive independently.

- **device_identity**. PK installation_id, realm_id, key_alias, key_id, cert, cert_expires_at. Store the signing key in Android Keystore.
- **mesh_message**. PK message_id, digest, origin_device_id, priority, created_at, expires_at, max_hops, min_observed_hop, signed_envelope bytes. Index expiry and (priority, created_at). UUID plus digest comparisons happen inside a transaction.
- **emergency_request**. PK/FK message_id → mesh_message, category, encrypted_local_details, created_at. Origin records and their history marker survive payload pruning via an independent local history projection or a retained parent stub. Relay rows have no SOS projection.
- **known_peer**. PK device_id, certificate fingerprint, last_seen_at. Runtime endpoint handles are in memory. Expire inactive peer metadata after seven days.
- **forwarding_work**. PK (message_id, peer_id), FKs to mesh_message and known_peer, attempted_hop, best_acked_hop, attempts, next_attempt_at, lease_until and state. Index (state, next_attempt_at) and peer_id.
- **gateway_outbox**. PK/FK message_id → mesh_message, attempts, next_attempt_at, lease_until, state and last_error_code. Index (state, next_attempt_at).
- **peer_ack**. PK (message_id, peer_id), FKs to mesh_message and known_peer, digest, acked_at and best_acked_hop.
- **server_receipt**. PK (message_id, digest), accepted_at, expires_at, signed_receipt, minimum receipt hop. Keep independent of mesh_message for receipt-before-data ordering.
- **receipt_forwarding_work**. PK (message_id, digest, peer_id), FK (message_id, digest) → server_receipt and peer_id → known_peer, attempts, next_attempt_at, lease_until and state. Index (state, next_attempt_at). Repeated receipt transmission is bounded by receipt expiry, per-peer work and the receipt hop limit.

Create the origin SOS row, mesh row and gateway row atomically. A received copy creates mesh and gateway rows atomically. Foreign keys and unique work keys prevent duplicate claims; compare lease ownership on completion. Prune expired relay bodies on next run. Keep minimal local origin history for 30 days.

## PostgreSQL

Use uuid keys, timestamptz timestamps and explicit check constraints for status, coordinates and priority.

- **users**. PK id, issuer, subject, disabled_at. UNIQUE (issuer, subject). Only operator identities are needed in the MVP.
- **rescue_operators**. PK/FK user_id → users, realm_id, role. Roles are viewer, operator and admin. The MVP supports one exercise realm per operator.
- **devices**. PK id, realm_id, key_id, public_key, enrolled_at, cert_expires_at and revoked_at. UNIQUE (realm_id, key_id). Never store device private keys.
- **enrollment_invites**. PK id, token_hash UNIQUE, realm_id, expires_at, used_at, device_id FK → devices. Consume with a conditional transactional update.
- **device_auth_challenges**. PK id, nonce_hash UNIQUE, purpose, realm_id, requested_device_id, key_thumbprint, public_key, expires_at, consumed_at and nullable invite_id FK → enrollment_invites. Index expires_at for the planned retention job. Consume the challenge and, where applicable, its invite in the same transaction as device creation.
- **operator_sessions**. PK token_hash, user_id FK → rescue_operators, csrf_token_hash, expires_at, revoked_at. Index expires_at for the planned daily retention job.
- **operator_login_states**. PK state_hash, browser_hash, nonce_hash, code_verifier and expires_at. Index expires_at. A matching browser cookie can consume the state once within five minutes. The next login prunes expired states.
- **emergency_requests**. PK id, message_id UNIQUE, digest, realm_id, origin_device_id FK → devices, category, priority, note, latitude, longitude, accuracy_m, captured_at, origin_created_at, received_at, status, version and signed_receipt JSONB. The stored receipt includes the signing key ID. Location fields are null together or valid together. Index (realm_id, received_at DESC, id DESC), (realm_id, status, received_at DESC) and (realm_id, category, priority, received_at DESC). Start with numeric viewport filtering and evaluate a spatial index from actual query plans.
- **emergency_status_history**. PK id, incident_id FK → emergency_requests, actor_user_id nullable FK → users, from_status, to_status, version and changed_at. UNIQUE (incident_id, version). Initial ingestion has a null actor.
- **message_relay_records**. PK (incident_id, gateway_device_id), FKs to emergency_requests and devices, reported_hops, first_seen_at, last_seen_at. Treat hop values as estimates and avoid storing full paths.
- **audit_logs**. PK id, realm_id, actor_kind, actor_id, action, target_id, outcome and created_at. Index (realm_id, created_at DESC). Store metadata without payloads or credentials. Keep audit references after incident purge.

Purge closed incidents by latest closing event after 30 days and cascade child history/relay rows. Keep incident metadata only as long as needed during active exercise management. Expire audit events after 90 days. Apply a 30-day backup maximum. Archive neither sensitive notes nor GPS into logs.

Room exports schemas and tests migrations from every shipped version. Alembic revisions run before backend readiness. Prefer additive changes, test a populated upgrade and restore a staging snapshot before rehearsing any destructive migration.
