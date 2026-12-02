# Project overview

A participant creates an SOS, optionally attaches a location and leaves a mesh session active. Nearby enrolled devices accept and persist authenticated messages, then pass them on as contacts appear. Any enrolled phone with internet can submit eligible messages. Operators review requests and explicitly acknowledge them in the dashboard.

The Android app owns SOS workflows. The SDK owns transport and generic delivery. FastAPI owns server acceptance and incident management. The React dashboard owns the operator experience.

Success is a repeatable three-device demonstration with an enforced A–B–C topology, relay restart, delayed gateway connectivity and one incident on the dashboard. See the [demo plan](18-competition-demo-plan.md).
