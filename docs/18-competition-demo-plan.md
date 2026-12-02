# Competition demo plan

## Setup

Enroll A, B and C on the same staging realm and prepare an authorized operator and authenticated API client. Seat the phones within reliable radio range. Enforce permitted peer pairs A–B and B–C using a debug-only topology control. Disable mobile data and disconnect WLAN clients on A and B while keeping peer radios enabled. Keep C offline until upload. Use synthetic data.

## Live sequence

1. Show the topology and an empty incident list from the staging API.
2. Create a synthetic SOS on A. Show queued locally.
3. Connect B and show A's peer receipt. Keep C unreachable and show the pending message on B, without precise location or note.
4. Restart B's process and reactivate its session. Introduce C and show the relayed message with the A–C link disabled.
5. Enable C's internet access. Show one incident in the staging API and one signed server receipt. Trigger a duplicate upload and confirm the row count remains one.
6. Acknowledge via the authenticated operator API. Bring A online and refresh its incident history to show the acknowledgement. The signed server receipt can also return through the mesh if a contact path appears.

Capture a recording of a successful rehearsal, setup instructions, architecture overview, evidence of Codex use and a timing trace. If the staged radios fail, show the recorded physical run and demonstrate the backend against a synthetic fixture. Label which parts are live.
