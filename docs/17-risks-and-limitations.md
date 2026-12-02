# Risks and limitations

- **Physical contact and OEM behavior.** Radios, shared spectrum and battery policies affect connectivity. Start physical testing on day 1 and require an explicit session. Use a fallback demonstration matching observed capabilities.
- **Missing gateway or return path.** Relays hold until an eligible peer appears or TTL expires. The dashboard and origin can legitimately disagree about current delivery evidence.
- **Offline onboarding.** Previously enrolled devices can create SOS offline. First-time installation, expired credentials and revocation freshness remain operational limitations.
- **Untrusted reports and relays.** Authorization and signatures establish origin identity. Operator verification is needed for report contents. A relay may drop packets or misstate hop data.
- **Location accuracy and confidentiality.** Offline GNSS can be slow or unavailable. Keep location optional and label time/accuracy. Treat location and note as sensitive.
- **Time and storage pressure.** Clock errors alter expiry behavior. Bound queues, prioritize active SOS and report explicit capacity errors rather than silently evicting protected outbox items.
- **External staging dependencies.** OIDC, tiles and hosting can fail. Keep the list usable during tile failure and rehearse with a local HTTPS staging fallback and a recorded backup.
- **Operational readiness.** The MVP serves a controlled exercise. Field validation and organizational agreements precede use for emergency response.
