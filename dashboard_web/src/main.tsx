import { useCallback, useEffect, useState, type FormEvent, type ReactNode } from 'react'
import { createRoot } from 'react-dom/client'
import { acknowledgeIncident, ApiError, authStatus, incidentDetail, incidentPage, incidentSummary, label, operatorSession,
  signInLocal, signOut, type IncidentDetail, type Session, type Summary } from './api'
import type { Incident } from './incidents'
import { DemoSignIn, DemoWorkspace } from './demo'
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
        <p className="muted">Review SOS reports from your Realm.</p>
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
        <div className="session"><span className="operator-role">{tag}</span>{action}</div>
      </header>
      <main className="workspace">{children}</main>
    </>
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

function LocalAdminSignIn({ onSignedIn }: { onSignedIn: () => void }) {
  const [changingPassword, setChangingPassword] = useState(false)
  const [pending, setPending] = useState(false)
  const [error, setError] = useState('')

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const fields = new FormData(event.currentTarget)
    setPending(true)
    setError('')
    try {
      await signInLocal(
        String(fields.get('email')), String(fields.get('password')),
        changingPassword ? String(fields.get('newPassword')) : undefined,
      )
      onSignedIn()
    } catch (failure) {
      const status = failure instanceof ApiError ? failure.status : 0
      if (status === 428) setChangingPassword(true)
      else if (status === 401) setError('The username or password is incorrect.')
      else if (status === 403) setError('The temporary password expired. Request a fresh one.')
      else if (status === 429) setError('Too many attempts. Try again in five minutes.')
      else if (status === 422) {
        setChangingPassword(false)
        setError('Try signing in again. If prompted, choose a different password with at least 15 characters.')
      } else setError('Sign-in failed. Try again.')
    } finally {
      setPending(false)
    }
  }

  return (
    <form className="operator-login" onSubmit={(event) => void submit(event)}>
      <label>Email <input name="email" type="email" autoComplete="username" maxLength={254} required /></label>
      <label>Password <input name="password" type="password" autoComplete="current-password" maxLength={256} required /></label>
      {changingPassword && (
        <label>Choose a new password (at least 15 characters)
          <input name="newPassword" type="password" autoComplete="new-password" minLength={15} maxLength={256} required />
        </label>
      )}
      {error && <p role="alert">{error}</p>}
      <button type="submit" className="primary" disabled={pending}>
        {pending ? 'Signing in…' : changingPassword ? 'Set password and sign in' : 'Sign in as administrator'}
      </button>
    </form>
  )
}

function LiveApp() {
  const [session, setSession] = useState<Session | null>(null)
  const [auth, setAuth] = useState<'loading' | 'ready' | 'unconfigured' | 'failed'>('loading')
  const [signingOut, setSigningOut] = useState(false)
  const [logoutFailed, setLogoutFailed] = useState(false)
  const [retry, setRetry] = useState(0)
  const [methods, setMethods] = useState({ oidc: false, local: false, demo: false, demoRegistration: false })
  const [showDemoSignIn, setShowDemoSignIn] = useState(false)

  function refreshSession() {
    setAuth('loading')
    setRetry((value) => value + 1)
  }

  useEffect(() => {
    const abort = new AbortController()
    async function load() {
      try {
        const status = await authStatus(abort.signal)
        const { configured, localConfigured = false, demoConfigured = false } = status
        if (abort.signal.aborted) return
        setMethods({
          oidc: configured,
          local: localConfigured,
          demo: demoConfigured,
          demoRegistration: status.demoRegistrationEnabled === true,
        })
        if (!configured && !localConfigured && !demoConfigured) {
          setAuth('unconfigured')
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
      {auth === 'ready' && methods.local && (!methods.demo || !showDemoSignIn) && (
        <LocalAdminSignIn onSignedIn={refreshSession} />
      )}
      {auth === 'ready' && methods.demo && (showDemoSignIn || !methods.local) && (
        <DemoSignIn registrationEnabled={methods.demoRegistration} onSignedIn={refreshSession} />
      )}
      {auth === 'ready' && methods.local && methods.demo && (
        <button className="demo-sign-in-toggle back" type="button" onClick={() => setShowDemoSignIn((value) => !value)}>
          {showDemoSignIn ? 'Use administrator sign-in' : 'Use demo sign-in'}
        </button>
      )}
      {auth === 'ready' && methods.oidc && <a className="primary sign-in" href="/auth/login">Sign in as operator</a>}
      {auth === 'unconfigured' && <p role="status">Operator sign-in is not configured on this server.</p>}
      {auth === 'failed' && (
        <>
          <p role="alert">Could not reach the operator session service.</p>
          <button className="primary" onClick={() => { setAuth('loading'); setRetry(retry + 1) }}>Try again</button>
        </>
      )}
    </Entry>
  )
  return (
    <Workspace tag={session.identity === 'demo' ? session.displayName ?? 'RescueMesh Demo' : label(session.role)} action={
      <button disabled={signingOut} onClick={() => void logout()}>{signingOut ? 'Signing out…' : 'Sign out'}</button>
    }>
      {logoutFailed && <p role="alert">Could not sign out. Try again.</p>}
      {session.identity === 'demo' ? <DemoWorkspace expire={expire} /> : <LiveIncidents session={session} expire={expire} />}
    </Workspace>
  )
}

createRoot(document.getElementById('root')!).render(<LiveApp />)
