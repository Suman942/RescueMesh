import { useCallback, useEffect, useState, type FormEvent, type ReactNode } from 'react'
import { createRoot } from 'react-dom/client'
import { acknowledgeIncident, ApiError, authStatus, incidentDetail, incidentPage, incidentSummary, label, operatorSession,
  signOut, type IncidentDetail, type Session, type Summary } from './api'
import { incidents, type Incident } from './incidents'
import './styles.css'

const timestamp = new Intl.DateTimeFormat(undefined, {
  dateStyle: 'medium',
  timeStyle: 'short',
})

function formatTime(value: string) {
  return timestamp.format(new Date(value))
}

function Brand() {
  return <span className="brand"><span className="mark" aria-hidden="true">◎</span>RescueMesh</span>
}

function IncidentDetails({ incident, history, onBack, onAcknowledge, saving, feedback }: {
  incident: Incident; history?: IncidentDetail['history']; onBack: () => void
  onAcknowledge?: () => void; saving?: boolean; feedback?: string
}) {
  return (
    <section className="surface detail" aria-labelledby="detail-heading">
      <button className="back" disabled={saving} onClick={onBack}>← Back to incident queue</button>
      <header className="detail-header">
        <div>
          {incident.id.startsWith('RM-') && <p className="eyebrow">{incident.id}</p>}
          <h1 id="detail-heading">{incident.category} SOS</h1>
        </div>
        <span className="status">{incident.status}</span>
      </header>
      {onAcknowledge && (
        <button className="primary" disabled={saving} onClick={onAcknowledge}>
          {saving ? 'Acknowledging…' : 'Acknowledge'}
        </button>
      )}
      {feedback && <p className="detail-section" role="status">{feedback}</p>}
      <dl className="facts">
        <div><dt>Priority</dt><dd><span className={`priority ${incident.priority.toLowerCase()}`}>{incident.priority}</span></dd></div>
        <div><dt>Received</dt><dd>{formatTime(incident.receivedAt)}</dd></div>
        <div><dt>Reported relay hops</dt><dd>{incident.reportedHops ?? 'Unavailable'}</dd></div>
        <div className="message-id"><dt>SOS message ID</dt><dd><code>{incident.messageId}</code></dd></div>
      </dl>
      <section className="detail-section">
        <h2>Sender note</h2>
        <p>{incident.note || 'No note attached.'}</p>
      </section>
      {history && history.length > 0 && (
        <section className="detail-section">
          <h2>Status history</h2>
          <ul>
            {history.map((event) => <li key={event.version}>{label(event.to)} · {formatTime(event.changedAt)}</li>)}
          </ul>
        </section>
      )}
      <section className="detail-section">
        <h2>Reported location</h2>
        {incident.location ? (
          <>
            <p>{incident.location.latitude}, {incident.location.longitude} · ±{incident.location.accuracyM} m</p>
            <p className="muted">Captured {formatTime(incident.location.capturedAt)}</p>
          </>
        ) : <p className="muted">No location attached.</p>}
      </section>
    </section>
  )
}

function IncidentQueue({ items, summary, status, setStatus, onOpen, nextPage, onRefresh }: {
  items: Incident[]; summary: Summary; status: string; setStatus: (status: string) => void
  onOpen: (incident: Incident) => void; nextPage?: () => void; onRefresh?: () => void
}) {

  return (
    <>
      <header className="page-heading">
        <p className="eyebrow">Operations</p>
        <h1>Incident queue</h1>
        <p className="muted">Review SOS reports from the exercise Realm.</p>
      </header>
      <dl className="summary">
        <div><dt>Total incidents</dt><dd>{summary.total}</dd></div>
        <div><dt>Awaiting acknowledgement</dt><dd>{summary.received}</dd></div>
        <div><dt>Acknowledged</dt><dd>{summary.acknowledged}</dd></div>
      </dl>
      <section className="surface queue" aria-labelledby="queue-heading">
        <header className="queue-header">
          <h2 id="queue-heading">SOS reports</h2>
          <label>
            <span>Status</span>
            <select value={status} onChange={(event) => setStatus(event.target.value)}>
              <option value="">All statuses</option>
              {['received', 'acknowledged', 'in_progress', 'resolved', 'dismissed'].map(
                (value) => <option key={value} value={value}>{label(value)}</option>,
              )}
            </select>
          </label>
          {onRefresh && <button className="back" onClick={onRefresh}>Refresh incidents</button>}
        </header>
        {items.length === 0 ? <p className="queue-header muted">No incidents match this status.</p> : (
          <div className="table-scroll" tabIndex={0} role="region" aria-label="Incident results">
          <table>
            <thead><tr><th scope="col">Incident</th><th scope="col">Priority</th><th scope="col">Status</th><th scope="col">Received</th></tr></thead>
            <tbody>
              {items.map((incident) => (
                <tr key={incident.id}>
                  <td>
                    <button className="incident-link" onClick={() => onOpen(incident)}>{incident.category} SOS</button>
                    {incident.id.startsWith('RM-') && <span className="muted incident-id">{incident.id}</span>}
                  </td>
                  <td><span className={`priority ${incident.priority.toLowerCase()}`}>{incident.priority}</span></td>
                  <td><span className="status">{incident.status}</span></td>
                  <td>{formatTime(incident.receivedAt)}</td>
                </tr>
              ))}
            </tbody>
          </table>
          </div>
        )}
        {nextPage && <footer className="queue-header"><button className="back" onClick={nextPage}>Next page →</button></footer>}
      </section>
    </>
  )
}

function Entry({ children }: { children: ReactNode }) {
  return (
    <main className="entry">
      <section className="entry-card" aria-labelledby="entry-heading">
        <Brand />
        <h1 id="entry-heading">Operator console</h1>
        {children}
      </section>
    </main>
  )
}

function Workspace({ tag, action, children }: { tag: string; action: ReactNode; children: ReactNode }) {
  return (
    <>
      <header className="topbar">
        <Brand />
        <div className="session"><span className="demo-label">{tag}</span>{action}</div>
      </header>
      <main className="workspace">{children}</main>
    </>
  )
}

function DemoAccess({ openDemo }: { openDemo: () => void }) {
  const [error, setError] = useState(false)

  function signIn(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const fields = new FormData(event.currentTarget)
    if (String(fields.get('email')).trim().toLowerCase() === 'admin@gmail.com' && fields.get('password') === 'admin') {
      openDemo()
    } else {
      setError(true)
    }
  }

  return (
    <section className="demo-access" aria-labelledby="demo-heading">
      <h2 id="demo-heading">Demo dashboard</h2>
      <p className="muted">Try the dashboard with sample SOS reports.</p>
      <button className="primary" onClick={openDemo}>Continue as demo operator <span aria-hidden="true">→</span></button>
      <details>
        <summary>Use the demo account</summary>
        <form onSubmit={signIn} onChange={() => setError(false)}>
          <p className="muted">Email <code>admin@gmail.com</code><br />Password <code>admin</code></p>
          <label>Email <input name="email" type="email" autoComplete="off" required /></label>
          <label>Password <input name="password" type="password" autoComplete="off" required /></label>
          {error && <p role="alert">Use the demo email and password shown above.</p>}
          <button className="primary" type="submit">Sign in to demo</button>
        </form>
      </details>
    </section>
  )
}

function DemoApp({ onExit }: { onExit: () => void }) {
  const [reports, setReports] = useState(incidents)
  const [selectedId, setSelectedId] = useState<string | null>(null)
  const [history, setHistory] = useState<Record<string, IncidentDetail['history']>>({})
  const [status, setStatus] = useState('')
  const selected = reports.find((incident) => incident.id === selectedId)

  function acknowledgeDemo(incident: Incident) {
    const version = incident.version + 1
    setReports((current) => current.map((report) => report.id === incident.id
      ? { ...report, status: 'Acknowledged', version }
      : report))
    const changedAt = new Date().toISOString()
    setHistory((current) => ({
      ...current,
      [incident.id]: [
        { to: 'received', changedAt: incident.receivedAt, version: incident.version },
        { to: 'acknowledged', changedAt, version },
      ],
    }))
  }

  return (
    <Workspace tag="Synthetic data" action={<button onClick={onExit}>Exit demo</button>}>
      {selected ? (
        <IncidentDetails incident={selected} history={history[selected.id]} onBack={() => setSelectedId(null)}
          onAcknowledge={selected.status === 'Received' ? () => acknowledgeDemo(selected) : undefined} />
      ) : (
        <IncidentQueue
          items={reports.filter((incident) => !status || incident.status.toLowerCase() === status)}
          summary={{
            total: reports.length,
            received: reports.filter((incident) => incident.status === 'Received').length,
            acknowledged: reports.filter((incident) => incident.status === 'Acknowledged').length,
          }}
          status={status} setStatus={setStatus} onOpen={(incident) => setSelectedId(incident.id)}
        />
      )}
    </Workspace>
  )
}

type ViewData = { items: Incident[]; nextCursor: string | null; summary: Summary } | IncidentDetail

function LiveIncidents({ session, expire }: { session: Session; expire: () => void }) {
  const [status, setStatus] = useState('')
  const [cursor, setCursor] = useState<string | null>(null)
  const [selected, setSelected] = useState<string | null>(null)
  const [refresh, setRefresh] = useState(0)
  const [data, setData] = useState<ViewData | null>(null)
  const [error, setError] = useState(false)
  const [saving, setSaving] = useState(false)
  const [feedback, setFeedback] = useState('')

  useEffect(() => {
    const abort = new AbortController()
    async function load() {
      try {
        if (selected) {
          const detail = await incidentDetail(selected, abort.signal)
          if (!abort.signal.aborted) setData(detail)
        } else {
          const [page, summary] = await Promise.all([
            incidentPage(status, cursor, abort.signal), incidentSummary(abort.signal),
          ])
          if (!abort.signal.aborted) setData({ ...page, summary })
        }
      } catch (failure) {
        if (abort.signal.aborted) return
        if (failure instanceof ApiError && failure.status === 401) expire()
        else setError(true)
      }
    }
    void load()
    return () => abort.abort()
  }, [status, cursor, refresh, selected, expire])

  function changeView(change: () => void) {
    setData(null)
    setError(false)
    setFeedback('')
    change()
  }

  async function acknowledge(incident: Incident) {
    setSaving(true)
    setFeedback('')
    try {
      setData(await acknowledgeIncident(incident, session.csrfToken))
      setFeedback('Incident acknowledged.')
    } catch (failure) {
      if (failure instanceof ApiError && failure.status === 401) {
        expire()
      } else if (failure instanceof ApiError && failure.status === 409) {
        setData(null)
        setFeedback('This incident changed. Review its latest status before taking action.')
        setRefresh((value) => value + 1)
      } else if (failure instanceof ApiError && failure.status === 403) {
        setFeedback('The server denied this acknowledgement. Check your access or sign in again.')
      } else {
        setFeedback('Could not acknowledge this incident. Try again.')
      }
    } finally {
      setSaving(false)
    }
  }

  if (error) return (
    <section className="surface detail">
      <p role="alert">Could not load incidents. Check your connection and try again.</p>
      <button className="back" onClick={() => changeView(() => setRefresh(refresh + 1))}>Try again</button>
      {selected && <p><button className="back" onClick={() => changeView(() => setSelected(null))}>Back to queue</button></p>}
    </section>
  )
  if (!data) return <p role="status">Loading {selected ? 'incident' : 'incidents'}…</p>
  if ('incident' in data) return (
    <IncidentDetails {...data} saving={saving} feedback={feedback}
      onBack={() => changeView(() => setSelected(null))}
      onAcknowledge={data.incident.status === 'Received' && ['admin', 'operator'].includes(session.role)
        ? () => void acknowledge(data.incident) : undefined} />
  )
  return (
    <IncidentQueue
      {...data} status={status}
      setStatus={(value) => changeView(() => { setCursor(null); setStatus(value) })}
      onOpen={(incident) => changeView(() => setSelected(incident.id))}
      onRefresh={() => changeView(() => { setCursor(null); setRefresh(refresh + 1) })}
      nextPage={data.nextCursor ? () => changeView(() => setCursor(data.nextCursor)) : undefined}
    />
  )
}

function LiveApp({ openDemo }: { openDemo: () => void }) {
  const [session, setSession] = useState<Session | null>(null)
  const [auth, setAuth] = useState<'loading' | 'ready' | 'unconfigured' | 'failed'>('loading')
  const [signingOut, setSigningOut] = useState(false)
  const [logoutFailed, setLogoutFailed] = useState(false)
  const [retry, setRetry] = useState(0)

  useEffect(() => {
    const abort = new AbortController()
    async function load() {
      try {
        const { configured } = await authStatus(abort.signal)
        if (!configured) {
          if (!abort.signal.aborted) setAuth('unconfigured')
          return
        }
        const current = await operatorSession(abort.signal)
        if (!abort.signal.aborted) {
          setSession(current)
          setAuth('ready')
        }
      } catch (failure) {
        if (abort.signal.aborted) return
        setAuth(failure instanceof ApiError && failure.status === 401 ? 'ready' : 'failed')
      }
    }
    void load()
    return () => abort.abort()
  }, [retry])

  const expire = useCallback(() => setSession(null), [])
  async function logout() {
    if (!session) return
    setSigningOut(true)
    setLogoutFailed(false)
    try {
      await signOut(session.csrfToken)
      expire()
    } catch (failure) {
      if (failure instanceof ApiError && failure.status === 401) expire()
      else setLogoutFailed(true)
    } finally {
      setSigningOut(false)
    }
  }

  if (!session) return (
    <Entry>
      {auth === 'loading' && <p role="status">Checking operator session…</p>}
      {auth === 'ready' && <a className="primary sign-in" href="/auth/login">Sign in as operator</a>}
      {auth === 'unconfigured' && <p role="status">Operator sign-in is not configured on this server.</p>}
      {auth === 'failed' && (
        <>
          <p role="alert">Could not reach the operator session service.</p>
          <button className="primary" onClick={() => { setAuth('loading'); setRetry(retry + 1) }}>Try again</button>
        </>
      )}
      <DemoAccess openDemo={openDemo} />
    </Entry>
  )
  return (
    <Workspace tag={label(session.role)} action={
      <button disabled={signingOut} onClick={() => void logout()}>{signingOut ? 'Signing out…' : 'Sign out'}</button>
    }>
      {logoutFailed && <p role="alert">Could not sign out. Try again.</p>}
      <LiveIncidents session={session} expire={expire} />
    </Workspace>
  )
}

function App() {
  const [showDemo, setShowDemo] = useState(false)
  const demoOnly = window.location.protocol === 'file:' || new URLSearchParams(window.location.search).has('demo')
  const openDemo = () => setShowDemo(true)

  if (showDemo) return <DemoApp onExit={() => setShowDemo(false)} />
  if (demoOnly) return <Entry><DemoAccess openDemo={openDemo} /></Entry>
  return <LiveApp openDemo={openDemo} />
}

createRoot(document.getElementById('root')!).render(<App />)
