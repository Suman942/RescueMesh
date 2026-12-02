# Diagram catalog

Editable sources use Graphviz DOT. SVG is the primary documentation format. PNG exports are scaled for slides or handouts.

- [System architecture](images/01-system.svg) · [PNG](images/01-system.png) · [DOT](source/01-system.dot)
- [End-to-end SOS communication](images/02-sos-flow.svg) · [PNG](images/02-sos-flow.png) · [DOT](source/02-sos-flow.dot)
- [Android Clean Architecture](images/03-android.svg) · [PNG](images/03-android.png) · [DOT](source/03-android.dot)
- [RescueMesh SDK architecture](images/04-sdk.svg) · [PNG](images/04-sdk.png) · [DOT](source/04-sdk.dot)
- [Device discovery and connection](images/05-discovery.svg) · [PNG](images/05-discovery.png) · [DOT](source/05-discovery.dot)
- [Multi-hop message forwarding](images/06-forwarding.svg) · [PNG](images/06-forwarding.png) · [DOT](source/06-forwarding.dot)
- [Duplicate detection](images/07-dedup.svg) · [PNG](images/07-dedup.png) · [DOT](source/07-dedup.dot)
- [Store-and-forward networking](images/08-store-forward.svg) · [PNG](images/08-store-forward.png) · [DOT](source/08-store-forward.dot)
- [Gateway synchronization](images/09-gateway.svg) · [PNG](images/09-gateway.png) · [DOT](source/09-gateway.dot)
- [Message acknowledgement flow](images/10-acknowledgements.svg) · [PNG](images/10-acknowledgements.png) · [DOT](source/10-acknowledgements.dot)
- [Emergency message lifecycle](images/11-lifecycle.svg) · [PNG](images/11-lifecycle.png) · [DOT](source/11-lifecycle.dot)
- [Backend modular monolith](images/12-backend.svg) · [PNG](images/12-backend.png) · [DOT](source/12-backend.dot)
- [Dashboard architecture](images/13-dashboard.svg) · [PNG](images/13-dashboard.png) · [DOT](source/13-dashboard.dot)
- [Database entity relationships](images/14-database.svg) · [PNG](images/14-database.png) · [DOT](source/14-database.dot)
- [Staging deployment](images/15-deployment.svg) · [PNG](images/15-deployment.png) · [DOT](source/15-deployment.dot)
- [Authentication and trust flow](images/16-security.svg) · [PNG](images/16-security.png) · [DOT](source/16-security.dot)
- [Failure handling and retry](images/17-retry.svg) · [PNG](images/17-retry.png) · [DOT](source/17-retry.dot)

To regenerate an individual export with native Graphviz from the repository root, run the following commands.

```powershell
dot -Tsvg docs/diagrams/source/01-system.dot -o docs/diagrams/images/01-system.svg
dot -Gdpi=300 -Tpng docs/diagrams/source/01-system.dot -o docs/diagrams/images/01-system.png
```

For a consistent layout and render across platforms, install the same Arial family or provide an equivalent font configuration.
