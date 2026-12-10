import { useEffect, useState, type FormEvent } from 'react'
import {
  ApiError, demoDevices, demoIncidents, label, registerDemoReviewer, signInDemo, type DemoDevice, type DemoIncident,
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
type DemoState = { status: 'loading' | 'failed' } | { status: 'ready'; data: DemoData }

export function DemoWorkspace({ expire }: { expire: () => void }) {
  const [state, setState] = useState<DemoState>({ status: 'loading' })
  const [attempt, setAttempt] = useState(0)

  useEffect(() => {
    const abort = new AbortController()

    async function load() {
      try {
        const [incidents, devices] = await Promise.all([demoIncidents(abort.signal), demoDevices(abort.signal)])
        if (!abort.signal.aborted) {
          setState({ status: 'ready', data: { incidents: incidents.items, devices: devices.items } })
        }
      } catch (failure) {
        if (abort.signal.aborted) return
        abort.abort()
        if (failure instanceof ApiError && failure.status === 401) expire()
        else setState({ status: 'failed' })
      }
    }

    void load()
    return () => abort.abort()
  }, [attempt, expire])

  return (
    <div className="demo-workspace">
      <header className="page-heading">
        <h1>RescueMesh Demo</h1>
        <p className="muted">Read-only workspace with synthetic SOS incidents and devices.</p>
      </header>
      {state.status === 'loading' && <p role="status">Loading demo incidents and devices…</p>}
      {state.status === 'failed' && (
        <>
          <p role="alert">Could not load the demo incidents and devices.</p>
          <button className="primary" type="button" onClick={() => {
            setState({ status: 'loading' })
            setAttempt((value) => value + 1)
          }}>Try again</button>
        </>
      )}
      {state.status === 'ready' && <DemoProjections {...state.data} />}
    </div>
  )
}

function DemoProjections({ incidents, devices }: DemoData) {
  const deviceLabels = new Map(devices.map((device) => [device.id, device.label]))

  return (
    <>
      <section className="surface" aria-labelledby="demo-incidents-heading">
        <header className="queue-header"><h2 id="demo-incidents-heading">Synthetic SOS incidents</h2></header>
        {incidents.length === 0 ? <p>No demo incidents are available.</p> : (
          <div className="table-scroll" tabIndex={0} role="region" aria-labelledby="demo-incidents-heading">
            <table aria-labelledby="demo-incidents-heading">
              <thead><tr>
                <th scope="col">Incident ID</th><th scope="col">Category</th><th scope="col">Priority</th>
                <th scope="col">Status</th><th scope="col">Received</th><th scope="col">Origin device</th>
                <th scope="col">Note</th>
              </tr></thead>
              <tbody>{incidents.map((incident) => (
                <tr key={incident.id}>
                  <td>{incident.id}</td><td>{label(incident.category)}</td><td>{label(incident.priority)}</td>
                  <td><span className="status">{label(incident.status)}</span></td>
                  <td><time dateTime={incident.receivedAt}>{new Date(incident.receivedAt).toLocaleString()}</time></td>
                  <td>{deviceLabels.get(incident.originDeviceId) ?? incident.originDeviceId}</td>
                  <td>{incident.note || '—'}</td>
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
