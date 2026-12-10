import { useEffect, useState, type FormEvent } from 'react'
import { ApiError, demoDevices, demoIncidents, label, signInDemo, type DemoDevice, type DemoIncident } from './api'

export function DemoSignIn({ onSignedIn }: { onSignedIn: () => void }) {
  const [pending, setPending] = useState(false)
  const [error, setError] = useState('')

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = event.currentTarget
    const fields = new FormData(form)
    setPending(true)
    setError('')
    try {
      await signInDemo(String(fields.get('email')), String(fields.get('password')))
      form.reset()
      onSignedIn()
    } catch (failure) {
      const status = failure instanceof ApiError ? failure.status : 0
      if (status === 401) setError('The demo credentials are invalid or demo sign-in is unavailable.')
      else if (status === 429) setError('Too many sign-in attempts. Try again shortly.')
      else if (status === 422) setError('Check your demo username and password and try again.')
      else setError('Demo sign-in failed. Try again.')
    } finally {
      setPending(false)
    }
  }

  return (
    <form className="operator-login" onSubmit={(event) => void submit(event)}>
      <label>Demo email or username
        <input name="email" autoComplete="username" autoCapitalize="none" spellCheck={false} maxLength={254} required />
      </label>
      <label>Demo password
        <input name="password" type="password" autoComplete="current-password" maxLength={256} required />
      </label>
      {error && <p role="alert">{error}</p>}
      <button type="submit" className="primary" disabled={pending}>
        {pending ? 'Signing in…' : 'Sign in to demo'}
      </button>
    </form>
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
