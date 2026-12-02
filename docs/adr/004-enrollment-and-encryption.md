# ADR 004 · Exercise enrollment and encrypted SOS payloads

**Status** Accepted for MVP.

Issue short-lived credentials in a closed exercise realm and encrypt SOS bodies to the backend using standard JOSE algorithms. The SDK forwards ciphertext and verifies origin signatures. Operators authenticate through OIDC.

An open enrollment or trust-on-first-use model would simplify activation but weakens exercise abuse controls. Pre-enrollment requires initial connectivity and certificate refresh, and an offline device may have a stale revocation list. Test enrollment recovery, certificate expiry and keys before the demo.
