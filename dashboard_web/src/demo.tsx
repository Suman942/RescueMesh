import { useEffect, useRef, useState, type FormEvent } from 'react'
import {
  ApiError, demoDevices, demoIncidents, label, registerDemoReviewer, resetDemo, signInDemo, updateDemoStatus,
  type DemoDevice, type DemoIncident, type DemoStatus, type DemoStatusUpdate,
} from './api'

function demoAuthError(status: number, registering: boolean) {
  if (registering) {
    if (status === 404) return 'Reviewer registration is currently unavailable.'
    if (status === 409) return 'This email is already registered or reserved. Sign in or use a different email.'
    if (status === 429) return 'Too many registration attempts. Try again shortly.'
    if (status === 422) return 'Enter a valid email and a password of 12–128 characters.'
    return 'Could not create your reviewer account. Try again.'
  }
  if (status === 401) return 'The demo credentials are invalid or demo sign-in is unavailable.'
  if (status === 429) return 'Too many sign-in attempts. Try again shortly.'
  if (status === 422) return 'Check your demo email or username and password and try again.'
  return 'Demo sign-in failed. Try again.'
}

export function DemoSignIn({ registrationEnabled, onSignedIn }: {
  registrationEnabled: boolean; onSignedIn: () => void
}) {
  const [showRegistration, setShowRegistration] = useState(false)
  const [pending, setPending] = useState(false)
  const [error, setError] = useState('')
  const registering = registrationEnabled && showRegistration

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = event.currentTarget
    const fields = new FormData(form)
    setPending(true)
    setError('')
    try {
      const authenticate = registering ? registerDemoReviewer : signInDemo
      await authenticate(String(fields.get('email')), String(fields.get('password')))
      form.reset()
      onSignedIn()
    } catch (failure) {
      setError(demoAuthError(failure instanceof ApiError ? failure.status : 0, registering))
    } finally {
      setPending(false)
    }
  }

  return (
    <>
      <form key={String(registering)} className="operator-login" onSubmit={(event) => void submit(event)}>
        <label>{registering ? 'Reviewer email' : 'Demo email or username'}
          <input name="email" type={registering ? 'email' : 'text'} autoComplete="username"
            autoCapitalize="none" spellCheck={false} maxLength={254} required />
        </label>
        <label>{registering ? 'Create a password' : 'Demo password'}
          <input name="password" type="password" autoComplete={registering ? 'new-password' : 'current-password'}
            minLength={registering ? 12 : undefined} maxLength={registering ? 128 : 256}
            aria-describedby={registering ? 'reviewer-password-hint' : undefined} required />
        </label>
        {registering && <span id="reviewer-password-hint" className="muted">Use 12–128 characters.</span>}
        {error && <p role="alert">{error}</p>}
        <button type="submit" className="primary" disabled={pending}>
          {registering
            ? (pending ? 'Creating account…' : 'Create reviewer account')
            : (pending ? 'Signing in…' : 'Sign in to demo')}
        </button>
      </form>
      {registrationEnabled && (
        <button className="demo-sign-in-toggle back" type="button" disabled={pending} onClick={() => {
          setError('')
          setShowRegistration(!showRegistration)
        }}>
          {registering ? 'Back to demo sign-in' : 'Register as a reviewer'}
        </button>
      )}
    </>
  )
}

type DemoData = { incidents: DemoIncident[]; devices: DemoDevice[] }
type Action = { kind: 'reset' } | { kind: 'status'; incident: DemoIncident; status: DemoStatusUpdate }

const statusNames: Record<DemoStatus, string> = {
  received: 'Pending',
  acknowledged: 'Acknowledged',
  resolved: 'Resolved',
}

function DemoTime({ value }: { value: string }) {
  return <time dateTime={value}>{new Date(value).toLocaleString()}</time>
}

function ConfirmDemoAction({ action, confirm, cancel }: { action: Action; confirm: () => void; cancel: () => void }) {
  const dialog = useRef<HTMLDialogElement>(null)
  useEffect(() => {
    const element = dialog.current
    element?.showModal()
    return () => element?.close()
  }, [])

  const title = action.kind === 'reset' ? 'Reset Demo'
    : action.status === 'acknowledged' ? 'Acknowledge SOS' : 'Resolve SOS'
  return (
    <dialog className="demo-confirm" ref={dialog} aria-labelledby="demo-confirm-heading"
      onCancel={(event) => { event.preventDefault(); cancel() }}>
      <h2 id="demo-confirm-heading">{title}?</h2>
      <p>{action.kind === 'reset'
        ? 'Restore the original synthetic records for this session?'
        : 'Apply this change to the selected synthetic SOS in this session?'}</p>
      <div className="status-actions">
        <button className="back" type="button" onClick={cancel}>Cancel</button>
        <button className="primary" type="button" onClick={confirm}>Confirm {title}</button>
      </div>
    </dialog>
  )
}

export function DemoWorkspace({ expire, reviewer, csrfToken }: { expire: () => void; reviewer: boolean; csrfToken: string }) {
  const [data, setData] = useState<DemoData | null>(null)
  const [loading, setLoading] = useState(true)
  const [attempt, setAttempt] = useState(0)
  const [selectedId, setSelectedId] = useState<string | null>(null)
  const [confirmation, setConfirmation] = useState<Action | null>(null)
  const [busy, setBusy] = useState(false)
  const [message, setMessage] = useState<{ text: string; error: boolean } | null>(null)
  const mutation = useRef<AbortController | null>(null)

  useEffect(() => {
    const controller = new AbortController()
    async function load() {
      try {
        const [incidents, devices] = await Promise.all([demoIncidents(controller.signal), demoDevices(controller.signal)])
        if (!controller.signal.aborted) setData({ incidents: incidents.items, devices: devices.items })
      } catch (failure) {
        if (controller.signal.aborted) return
        if (failure instanceof ApiError && failure.status === 401) expire()
        else setMessage({ text: 'Could not load the demo data. Try again.', error: true })
      } finally {
        if (!controller.signal.aborted) setLoading(false)
      }
    }
    void load()
    return () => controller.abort()
  }, [attempt, expire])
  useEffect(() => () => mutation.current?.abort(), [])

  function reload() {
    setData(null)
    setLoading(true)
    setAttempt((value) => value + 1)
  }

  async function apply(action: Action) {
    if (!reviewer || !data || mutation.current) return
    if (action.kind === 'status' && action.incident.version === undefined) return
    const controller = new AbortController()
    mutation.current = controller
    setConfirmation(null)
    setBusy(true)
    setMessage(null)
    try {
      if (action.kind === 'reset') {
        const result = await resetDemo(csrfToken, controller.signal)
        if (controller.signal.aborted) return
        setData({ ...data, incidents: result.items })
        setSelectedId(null)
        setMessage({ text: 'The demo has been reset for this session.', error: false })
      } else if (action.incident.version !== undefined) {
        const updated = await updateDemoStatus(
          action.incident.id, action.status, action.incident.version, csrfToken, controller.signal,
        )
        if (controller.signal.aborted) return
        setData({ ...data, incidents: data.incidents.map((incident) => incident.id === updated.id ? updated : incident) })
        setMessage({ text: 'SOS ' + statusNames[updated.status].toLowerCase() + '.', error: false })
      }
    } catch (failure) {
      if (controller.signal.aborted) return
      const status = failure instanceof ApiError ? failure.status : undefined
      if (status === 401) expire()
      else if (status === 403) setMessage({ text: 'The server denied this demo action.', error: true })
      else {
        setMessage({ text: status === 409
          ? 'This SOS changed. Review its current status before trying again.'
          : 'Could not confirm the demo action. Review the refreshed records before trying again.', error: true })
        reload()
      }
    } finally {
      mutation.current = null
      if (!controller.signal.aborted) setBusy(false)
    }
  }

  const selected = data?.incidents.find((incident) => incident.id === selectedId)
  return (
    <div className="demo-workspace">
      <header className="page-heading">
        <h1>RescueMesh Demo</h1>
        {reviewer
          ? <p className="demo-mode-notice">Interactive Demo Mode — All emergency records and actions are simulated. No real emergency services or devices are affected.</p>
          : <p className="muted">Read-only workspace with synthetic SOS incidents and devices.</p>}
      </header>
      {reviewer && data && (
        <button className="back demo-reset" type="button" disabled={busy} onClick={() => setConfirmation({ kind: 'reset' })}>
          Reset Demo
        </button>
      )}
      {loading && <p role="status">Loading demo incidents and devices…</p>}
      {busy && <p role="status">Updating demo…</p>}
      {message && <p role={message.error ? 'alert' : 'status'}>{message.text}</p>}
      {!loading && !data && (
        <button className="primary" type="button" onClick={() => { setMessage(null); reload() }}>Try again</button>
      )}
      {data && (
        <>
          {reviewer && <DemoStatistics incidents={data.incidents} />}
          {selected && (
            <DemoIncidentReport incident={selected} busy={busy}
              device={data.devices.find((device) => device.id === selected.originDeviceId)?.label}
              onClose={() => setSelectedId(null)}
              onStatus={reviewer && selected.version !== undefined
                ? (status) => setConfirmation({ kind: 'status', incident: selected, status })
                : undefined} />
          )}
          <DemoProjections {...data} selectedId={selectedId} onOpen={setSelectedId} />
        </>
      )}
      {confirmation && <ConfirmDemoAction action={confirmation} cancel={() => setConfirmation(null)}
        confirm={() => void apply(confirmation)} />}
    </div>
  )
}

function DemoStatistics({ incidents }: { incidents: DemoIncident[] }) {
  const counts: Record<DemoStatus, number> = { received: 0, acknowledged: 0, resolved: 0 }
  for (const incident of incidents) counts[incident.status]++
  return (
    <dl className="summary demo-summary" aria-label="Simulation statistics">
      {(Object.keys(statusNames) as DemoStatus[]).map((status) => (
        <div key={status}><dt>{statusNames[status]}</dt><dd>{counts[status]}</dd></div>
      ))}
    </dl>
  )
}

function DemoIncidentReport({ incident, device, busy, onClose, onStatus }: {
  incident: DemoIncident; device?: string; busy: boolean; onClose: () => void; onStatus?: (status: DemoStatusUpdate) => void
}) {
  const action = incident.status === 'received' ? 'acknowledged' : incident.status === 'acknowledged' ? 'resolved' : null
  return (
    <section className="surface detail demo-incident-detail" id="demo-incident-detail" aria-labelledby="demo-detail-heading">
      <header className="detail-header">
        <h2 id="demo-detail-heading">{label(incident.category)} SOS details</h2>
        <span className="status">{statusNames[incident.status]}</span>
      </header>
      <div className="status-actions">
        {onStatus && action && (
          <button className="primary" type="button" disabled={busy} onClick={() => onStatus(action)}>
            {action === 'acknowledged' ? 'Acknowledge SOS' : 'Resolve SOS'}
          </button>
        )}
        <button className="back" type="button" onClick={onClose}>Close details</button>
      </div>
      <dl className="facts">
        <div><dt>Priority</dt><dd>{label(incident.priority)}</dd></div>
        <div><dt>Received</dt><dd><DemoTime value={incident.receivedAt} /></dd></div>
        <div><dt>Origin device</dt><dd>{device ?? incident.originDeviceId}</dd></div>
        <div><dt>Acknowledged at</dt><dd>{incident.acknowledgedAt ? <DemoTime value={incident.acknowledgedAt} /> : '—'}</dd></div>
        <div><dt>Resolved at</dt><dd>{incident.resolvedAt ? <DemoTime value={incident.resolvedAt} /> : '—'}</dd></div>
        <div><dt>Incident ID</dt><dd><code>{incident.id}</code></dd></div>
      </dl>
      <section className="detail-section">
        <h2>Sender note</h2><p>{incident.note || 'No note attached.'}</p>
      </section>
      <section className="detail-section">
        <h2>Activity timeline</h2>
        {incident.history?.length ? (
          <ol>{incident.history.map((event, index) => (
            <li key={event.version}>
              {index === 0 ? 'Initial state: ' + statusNames[event.status] + ' · Received ' : statusNames[event.status] + ' · '}
              <DemoTime value={event.changedAt} />
            </li>
          ))}</ol>
        ) : <p>No activity history is available.</p>}
      </section>
    </section>
  )
}

function DemoProjections({ incidents, devices, selectedId, onOpen }: DemoData & {
  selectedId: string | null; onOpen: (id: string) => void
}) {
  const deviceLabels = new Map(devices.map((device) => [device.id, device.label]))
  return (
    <>
      <section className="surface" aria-labelledby="demo-incidents-heading">
        <header className="queue-header"><h2 id="demo-incidents-heading">Synthetic SOS incidents</h2></header>
        {incidents.length === 0 ? <p>No demo incidents are available.</p> : (
          <div className="table-scroll" tabIndex={0} role="region" aria-labelledby="demo-incidents-heading">
            <table aria-labelledby="demo-incidents-heading">
              <thead><tr>
                <th scope="col">Incident</th><th scope="col">Priority</th><th scope="col">Status</th>
                <th scope="col">Received</th><th scope="col">Origin device</th>
              </tr></thead>
              <tbody>{incidents.map((incident) => (
                <tr key={incident.id}>
                  <td>
                    <button className="incident-link" type="button" onClick={() => onOpen(incident.id)}
                      aria-expanded={selectedId === incident.id} aria-controls={selectedId === incident.id ? 'demo-incident-detail' : undefined}>
                      {label(incident.category)} SOS
                    </button>
                  </td>
                  <td><span className={'priority ' + incident.priority.toLowerCase()}>{label(incident.priority)}</span></td>
                  <td><span className="status">{statusNames[incident.status]}</span></td>
                  <td><DemoTime value={incident.receivedAt} /></td>
                  <td>{deviceLabels.get(incident.originDeviceId) ?? incident.originDeviceId}</td>
                </tr>
              ))}</tbody>
            </table>
          </div>
        )}
      </section>
      <section className="surface" aria-labelledby="demo-devices-heading">
        <header className="queue-header"><h2 id="demo-devices-heading">Synthetic devices</h2></header>
        {devices.length === 0 ? <p>No demo devices are available.</p> : (
          <div className="table-scroll" tabIndex={0} role="region" aria-labelledby="demo-devices-heading">
            <table aria-labelledby="demo-devices-heading">
              <thead><tr><th scope="col">Device</th><th scope="col">Device ID</th><th scope="col">Status</th></tr></thead>
              <tbody>{devices.map((device) => (
                <tr key={device.id}><td>{device.label}</td><td>{device.id}</td><td>{label(device.status)}</td></tr>
              ))}</tbody>
            </table>
          </div>
        )}
      </section>
    </>
  )
}
