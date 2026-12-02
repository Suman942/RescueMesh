# ADR 002 · Durable delivery evidence

**Status** Accepted for MVP.

Persist the message before peer ACK and commit the server record before issuing a receipt. Use message ID plus digest for repeat processing. Track local persistence, authenticated peer ACK, signed server receipt and explicit operator action as independent evidence.

Optimistic send callbacks could simplify UI but provide weak evidence after a process failure. Durable work tables add DB transactions and expiry cleanup. Keep these guarantees at the repository and ingestion boundaries.
