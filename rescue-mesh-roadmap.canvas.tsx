import { useHostTheme } from "cursor/canvas";

const milestones = [
  {
    days: "Days 1–3",
    title: "Prove offline transport",
    work: "Scaffold Android in Kotlin. Implement Nearby Connections discovery, permissions, connection lifecycle and byte payloads. Disable mobile data and disconnect from Wi-Fi networks while keeping the peer radios enabled.",
    gate: "Two physical phones exchange a payload without internet. Attempt an A → B → C relay with no A ↔ C session.",
  },
  {
    days: "Days 4–7",
    title: "Prove multi-hop forwarding",
    work: "Add a versioned message envelope with an ID, expiration and hop count. Forward to eligible peers, ignore duplicates and log the sender, relay and receiver for the demo.",
    gate: "Repeat the three-phone relay with direct A ↔ C pairing disabled in the test setup. Replaying a message produces one SOS at C. If the relay is unreliable by day 7, prioritize the two-device proof and gateway flow.",
  },
  {
    days: "Days 8–11",
    title: "Persist messages across interruptions",
    work: "Use Room for messages and the outbox. Persist each message before confirming receipt. Replay eligible messages when a new peer connects and track local receipt separately from server confirmation.",
    gate: "B accepts an SOS, survives an app restart and forwards it when C connects later. Expired messages stop forwarding.",
  },
  {
    days: "Days 12–13",
    title: "Build the SOS experience",
    work: "Add emergency type, a short note and location when available. Allow submission without a GPS fix. Show whether the SOS is queued, received by a peer or confirmed by the server when confirmation is available.",
    gate: "A user can create an SOS with internet off and location permission denied. The app shows the actual delivery state.",
  },
  {
    days: "Days 14–17",
    title: "Connect a gateway and dashboard",
    work: "Let any participating phone upload its outbox when internet returns. Add an idempotent FastAPI intake keyed by message ID and a dashboard showing time, type, location when available and relay hops.",
    gate: "C uploads the relayed SOS and the dashboard shows one incident, even after repeated upload attempts.",
  },
  {
    days: "Days 18–20",
    title: "Rehearse and package the submission",
    work: "Run physical-device tests for disconnects, restarts, duplicate delivery and failed uploads. Prepare setup instructions, an architecture diagram, evidence of Codex use and a recorded backup demo.",
    gate: "Demonstrate on three devices that B can store an SOS while disconnected, forward it later and have C upload it after reconnecting to the internet.",
  },
];

export default function RescueMeshRoadmap() {
  const theme = useHostTheme();

  return (
    <main style={{ maxWidth: 860, margin: "0 auto", padding: "24px 20px", color: theme.text.primary, lineHeight: 1.55 }}>
      <header>
        <h1 style={{ fontSize: 24, margin: 0 }}>RescueMesh project roadmap</h1>
        <p style={{ color: theme.text.secondary }}>
          An Android emergency communication prototype that relays SOS messages through nearby phones during an internet outage. Each phone can store a message and forward it later. A phone that regains internet access uploads it to a rescue dashboard.
        </p>
      </header>

      <section aria-labelledby="demo" style={{ background: theme.fill.tertiary, padding: "12px 16px", borderRadius: 8 }}>
        <h2 id="demo" style={{ fontSize: 17, margin: 0, color: theme.accent.primary }}>Competition demo</h2>
        <p style={{ fontWeight: 600, margin: "8px 0" }}>A creates an SOS → B stores and relays it → C uploads it → dashboard displays it</p>
        <p style={{ margin: 0 }}>Plan for 20 development days, around 60–80 hours, and three physical Android phones. Use a controlled demo with explicitly active networking sessions and simulated incidents.</p>
      </section>

      <section aria-labelledby="milestones">
        <h2 id="milestones" style={{ fontSize: 18 }}>Milestones and acceptance checks</h2>
        {milestones.map(({ days, title, work, gate }) => (
          <article key={days} style={{ borderTop: `1px solid ${theme.stroke.secondary}`, padding: "12px 0" }}>
            <span style={{ color: theme.text.secondary, fontSize: 13 }}>{days}</span>
            <h3 style={{ margin: "2px 0 6px", fontSize: 16 }}>{title}</h3>
            <p style={{ margin: "0 0 6px" }}>{work}</p>
            <p style={{ margin: 0 }}><strong>{days === "Days 4–7" ? "Decision point." : "Complete when."}</strong> {gate}</p>
          </article>
        ))}
      </section>

      <footer style={{ borderTop: `1px solid ${theme.stroke.secondary}` }}>
        <h2 style={{ fontSize: 17 }}>After the competition</h2>
        <p>Evaluate longer-running background operation, field reliability and extracting a reusable Android SDK. Any operational emergency-service integration would require coordination with the relevant organizations.</p>
        <a style={{ color: theme.text.link }} href="https://chatgpt.com/share/6b0f93f0-92a8-83ee-ba13-5300b549b1b2">Shared RescueMesh proposal</a>
      </footer>
    </main>
  );
}
