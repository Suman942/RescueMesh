# RescueMesh

See the [backend setup](backend/README.md) to run the API and PostgreSQL locally.
See the [Render and Neon deployment guide](docs/DEPLOYMENT.md) for online staging.
See the [Android transport test](android/README.md) to build the demo and run the first two-phone checkpoint.
Download the [beginner Android walkthrough (MP4, 1 min 20 sec)](docs/rescuemesh-sos-history-ui-guide.mp4?raw=true) and open it in your video player. It shows how to save a test SOS, find it in History after a restart, and start the Mesh drill.
Download the [two-phone offline relay setup explainer (MP4, 1 min 2 sec)](docs/rescuemesh-prepare-offline-relay.mp4?raw=true) to see where to prepare both enrolled phones and check for **Ready**.
Open the [animated RescueMesh demo](docs/rescuemesh-demo.html) in a browser to follow an SOS through the mesh.

RescueMesh is an Android-first disaster communication prototype. Nearby phones carry SOS messages across intermittent contacts. A phone with internet access can upload an SOS to a dashboard for authorized exercise operators.

- [Project overview](docs/01-project-overview.md) and [problem statement](docs/02-problem-statement.md)
- [Functional requirements](docs/03-functional-requirements.md) and [quality targets](docs/04-non-functional-requirements.md)
- [System architecture](docs/05-system-architecture.md), [mesh protocol](docs/08-mesh-networking-protocol.md) and [data model](docs/11-database-design.md)
- [API contract](docs/api/openapi.yaml), [security design](docs/13-security-and-privacy.md) and [architecture decisions](docs/adr/README.md)
- [Operator web dashboard flow diagram](dashboard_web/README.md#end-to-end-flow) and [implementation plan](docs/10-dashboard-architecture.md)
- [Roadmap](docs/16-development-roadmap.md), [testing strategy](docs/14-testing-strategy.md), [demo plan](docs/18-competition-demo-plan.md) and [diagram catalog](docs/diagrams/README.md)

The competition exercise uses synthetic incidents. The Android app sends and relays SOS messages, and the operator web client provides sign-in, an incident queue and incident details. Operator acknowledgement is available through the staging API. Delivery depends on contact opportunities and gateway availability.
