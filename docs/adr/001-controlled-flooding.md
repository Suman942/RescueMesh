# ADR 001 · Direct transport and controlled flooding

**Status** Accepted for MVP.

Use Nearby P2P_CLUSTER as the default direct radio transport. Implement bounded flooding above a narrow transport port using hop caps, expiry, durable deduplication and per-peer work. This allows delayed encounters without predicting topology.

Alternative approaches were a custom BLE/Wi-Fi transport and routes maintained through periodic topology exchange. Both add testing burden under partitions. Flooding consumes extra airtime and battery, so measure queue depth, copy count and reference-device energy use before expanding the demo.
