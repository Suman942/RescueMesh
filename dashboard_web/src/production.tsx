import { useCallback, useEffect, useRef, useState } from 'react'
import {
  ApiError, deviceOverview, incidentDetail, incidentPage, incidentSummary, label, updateIncidentStatus, type Session,
} from './api'
import { actionLabels, incidentActions, incidentStatuses, type IncidentFilters, type StatusUpdate } from './incidents'
import { useLiveData } from './liveData'

const timestamp = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium', timeStyle: 'short' })
const time = (value: string | Date) => timestamp.format(new Date(value))
const timeOrUnavailable = (value: string | null) => value === null ? 'Unavailable' : time(value)
const defaultFilters: IncidentFilters = { category: '', priority: '', status: '' }
type Expire = { expire: () => void }

function Metrics({ values }: { values: [string, number][] }) {
  return <dl className="summary">{values.map(([name, count]) => (
    <div key={name}><dt>{name}</dt><dd>{count}</dd></div>
  ))}</dl>
}

function FeedControls({ updatedAt, failed, denied, refreshing, refresh }: {
  updatedAt: Date | null; failed: boolean; denied: boolean; refreshing: boolean; refresh: () => void
}) {
  return (
    <div className="feed-controls">
      {denied ? <p role="alert">The server denied access to this production view.</p> : (
        <>
          <button className="back" type="button" disabled={refreshing} onClick={refresh}>Refresh now</button>
          {updatedAt && <p className="muted">Last updated <time dateTime={updatedAt.toISOString()}>{time(updatedAt)}</time></p>}
          {failed && <p role="status">{updatedAt
            ? 'Refresh failed. Showing the last successful update.'
            : 'Could not load production data. Automatic retry is scheduled.'}</p>}
        </>
      )}
    </div>
  )
}

function DeviceInventory({ expire }: Expire) {
  const feed = useLiveData(deviceOverview, expire)
  const data = feed.snapshot
  return (
    <section aria-labelledby="devices-heading">
      <header className="page-heading">
        <h2 id="devices-heading">Realm devices</h2>
        <p className="muted">Enrollment status reflects credential validity. Device connectivity, sync and mesh activity are shown when available.</p>
      </header>
      <FeedControls {...feed} />
      {!data && !feed.denied && !feed.failed && <p role="status">Loading enrolled devices…</p>}
      {data && (
        <>
          <Metrics values={[['Total enrolled', data.total], ['Active enrollment', data.active], ['Inactive enrollment', data.inactive]]} />
          <section className="surface" aria-labelledby="enrollments">
            <header className="queue-header"><h2 id="enrollments">Device enrollments</h2></header>
            {data.total > data.items.length && <p className="queue-header muted">Showing {data.items.length} of {data.total} enrollments.</p>}
            {data.items.length === 0 ? <p className="queue-header muted">No devices are enrolled in this Realm.</p> : (
              <div className="table-scroll" tabIndex={0} role="region" aria-labelledby="enrollments">
                <table>
                  <thead><tr>
                    <th scope="col">Device ID</th><th scope="col">Enrollment</th><th scope="col">Enrolled</th>
                    <th scope="col">Certificate expires</th><th scope="col">Revoked</th><th scope="col">Last seen</th>
                    <th scope="col">Last sync</th><th scope="col">Reported relay hops</th>
                  </tr></thead>
                  <tbody>{data.items.map((device) => (
                    <tr key={device.id}>
                      <td><code>{device.id}</code></td><td>{label(device.enrollmentStatus)}</td>
                      <td>{time(device.enrolledAt)}</td><td>{time(device.certificateExpiresAt)}</td>
                      <td>{device.revokedAt ? time(device.revokedAt) : '—'}</td>
                      <td>{timeOrUnavailable(device.lastSeenAt)}</td><td>{timeOrUnavailable(device.lastSyncAt)}</td>
                      <td>{device.reportedHops ?? 'Unavailable'}</td>
                    </tr>
                  ))}</tbody>
                </table>
              </div>
            )}
          </section>
        </>
      )}
    </section>
  )
}

const filterOptions = {
  category: ['medical', 'evacuation', 'supplies', 'other'],
  priority: ['normal', 'urgent'],
  status: incidentStatuses,
}

function IncidentList({ filters, cursor, expire, onOpen, onNext }: Expire & {
  filters: IncidentFilters; cursor: string | null; onOpen: (id: string) => void; onNext: (cursor: string | null) => void
}) {
  const load = useCallback(async (signal: AbortSignal) => {
    const page = await incidentPage(filters, cursor, signal)
    const summary = await incidentSummary(signal)
    return { ...page, summary }
  }, [cursor, filters])
  const feed = useLiveData(load, expire)
  const data = feed.snapshot
  return (
    <>
      <FeedControls {...feed} />
      {!data && !feed.denied && !feed.failed && <p role="status">Loading SOS reports…</p>}
      {data && (
        <>
          <Metrics values={[
            ['Total SOS', data.summary.total], ['Pending acknowledgement', data.summary.received],
            ['Acknowledged', data.summary.acknowledged], ['In progress', data.summary.inProgress],
            ['Resolved', data.summary.resolved], ['Dismissed', data.summary.dismissed],
          ]} />
          <section className="surface" aria-labelledby="sos-reports">
            <header className="queue-header"><h2 id="sos-reports">Recent SOS reports</h2></header>
            {data.items.length === 0 ? <p className="queue-header muted">No SOS reports match this view.</p> : (
              <div className="table-scroll" role="region" aria-labelledby="sos-reports" tabIndex={0}>
                <table>
                  <thead><tr>
                    <th scope="col">Incident</th><th scope="col">Priority</th><th scope="col">Status</th>
                    <th scope="col">Received</th><th scope="col">Location</th>
                  </tr></thead>
                  <tbody>{data.items.map((incident) => (
                    <tr key={incident.id}>
                      <td>
                        <button className="incident-link" onClick={() => onOpen(incident.id)}>
                          {incident.category} SOS{incident.kind === 'drill' && ' · Drill'}
                        </button>
                      </td>
                      <td><span className={'priority ' + incident.priority.toLowerCase()}>{incident.priority}</span></td>
                      <td><span className="status">{label(incident.status)}</span></td><td>{time(incident.receivedAt)}</td>
                      <td>{incident.location ? 'Reported' : 'Unavailable'}</td>
                    </tr>
                  ))}</tbody>
                </table>
              </div>
            )}
            {(cursor || data.nextCursor) && (
              <footer className="queue-header">
                {cursor && <button className="back" onClick={() => onNext(null)}>Back to most recent</button>}
                {data.nextCursor && <button className="back" onClick={() => onNext(data.nextCursor)}>Next page →</button>}
              </footer>
            )}
          </section>
        </>
      )}
    </>
  )
}

function IncidentReport({ id, csrfToken, expire, back }: Expire & { id: string; csrfToken: string; back: () => void }) {
  const [saving, setSaving] = useState(false)
  const [feedback, setFeedback] = useState('')
  const [requireFreshVersion, setRequireFreshVersion] = useState(false)
  const mutation = useRef<AbortController | null>(null)
  const load = useCallback((signal: AbortSignal) => incidentDetail(id, signal), [id])
  const feed = useLiveData(load, expire, saving)
  const data = feed.snapshot
  const versionAtConflict = useRef<Date | null>(null)

  useEffect(() => () => mutation.current?.abort(), [])

  async function changeStatus(status: StatusUpdate) {
    if (!data || mutation.current) return
    const controller = new AbortController()
    mutation.current = controller
    const timeout = window.setTimeout(() => controller.abort(new DOMException('Request timed out', 'TimeoutError')), 15_000)
    feed.abortRead()
    setSaving(true)
    setFeedback('')
    try {
      const updated = await updateIncidentStatus(data.incident, status, csrfToken, controller.signal)
      if (controller.signal.aborted) return
      feed.updateSnapshot(updated)
      setRequireFreshVersion(false)
      setFeedback('Status updated to ' + label(updated.incident.status).toLowerCase() + '.')
    } catch (failure) {
      if (controller.signal.aborted && controller.signal.reason?.name !== 'TimeoutError') return
      if (failure instanceof ApiError && failure.status === 401) expire()
      else if (failure instanceof ApiError && [409, 422].includes(failure.status)) {
        versionAtConflict.current = feed.updatedAt
        setRequireFreshVersion(true)
        setFeedback('The incident changed. Review its latest status before taking action.')
      } else if (failure instanceof ApiError && failure.status === 403) {
        versionAtConflict.current = feed.updatedAt
        setRequireFreshVersion(true)
        setFeedback('The server denied this status change.')
      } else {
        versionAtConflict.current = feed.updatedAt
        setRequireFreshVersion(true)
        setFeedback('Could not confirm the status change. Review the incident before retrying.')
      }
    } finally {
      window.clearTimeout(timeout)
      mutation.current = null
      if (!controller.signal.aborted || controller.signal.reason?.name === 'TimeoutError') setSaving(false)
    }
  }

  return (
    <section className="surface detail" aria-label="Incident report">
      <button className="back" disabled={saving} onClick={back}>← Back to incident queue</button>
      <FeedControls {...feed} refreshing={feed.refreshing || saving} />
      {!data && !feed.denied && !feed.failed && <p role="status">Loading incident…</p>}
      {data && (
        <>
          <header className="detail-header">
            <h2>{data.incident.category} SOS{data.incident.kind === 'drill' && ' · Drill'}</h2>
            <span className="status">{label(data.incident.status)}</span>
          </header>
          {data.incident.kind === 'drill' && <p className="detail-section muted">This SOS was submitted as a drill.</p>}
          {incidentActions[data.incident.status].length > 0 && (
            <div className="status-actions">
              {incidentActions[data.incident.status].map((status) => (
                <button key={status} className={status === 'dismissed' ? 'back' : 'primary'} type="button"
                  disabled={saving || (requireFreshVersion && feed.updatedAt === versionAtConflict.current)}
                  onClick={() => void changeStatus(status)}>{actionLabels[status]}</button>
              ))}
            </div>
          )}
          {saving && <p role="status">Updating incident status…</p>}
          {feedback && <p className="detail-section" role="status">{feedback}</p>}
          <dl className="facts">
            <div><dt>Priority</dt><dd>{data.incident.priority}</dd></div>
            <div><dt>Created</dt><dd>{time(data.incident.createdAt)}</dd></div>
            <div><dt>Received</dt><dd>{time(data.incident.receivedAt)}</dd></div>
            <div><dt>Reported relay hops</dt><dd>{data.incident.reportedHops ?? 'Unavailable'}</dd></div>
            <div className="message-id"><dt>SOS message ID</dt><dd><code>{data.incident.messageId}</code></dd></div>
          </dl>
          <section className="detail-section">
            <h2>Reported location</h2>
            {data.incident.location ? (
              <>
                <p>{data.incident.location.latitude}, {data.incident.location.longitude} · ±{data.incident.location.accuracyM} m</p>
                <p className="muted">Captured {time(data.incident.location.capturedAt)}</p>
              </>
            ) : <p className="muted">No location attached.</p>}
          </section>
          <section className="detail-section"><h2>Sender note</h2><p>{data.incident.note || 'No note attached.'}</p></section>
          {data.history.length > 0 && (
            <section className="detail-section">
              <h2>Status history</h2>
              <ul>{data.history.map((event) => <li key={event.version}>{label(event.to)} · {time(event.changedAt)}</li>)}</ul>
            </section>
          )}
        </>
      )}
    </section>
  )
}

function IncidentWorkspace({ csrfToken, expire }: Expire & { csrfToken: string }) {
  const [filters, setFilters] = useState(defaultFilters)
  const [cursor, setCursor] = useState<string | null>(null)
  const [selected, setSelected] = useState<string | null>(null)
  if (selected) {
    return <IncidentReport key={selected} id={selected} csrfToken={csrfToken} expire={expire} back={() => setSelected(null)} />
  }
  return (
    <section aria-labelledby="incidents-heading">
      <header className="page-heading">
        <h2 id="incidents-heading">Incident queue</h2>
        <p className="muted">SOS reports appear here after they reach the backend.</p>
      </header>
      <div className="dashboard-filters" aria-label="Filter SOS reports">
        {(Object.keys(filterOptions) as (keyof IncidentFilters)[]).map((filter) => (
          <label key={filter}>{label(filter)}
            <select value={filters[filter]} onChange={(event) => {
              setFilters({ ...filters, [filter]: event.target.value })
              setCursor(null)
            }}>
              <option value="">All {filter === 'category' ? 'categories' : filter === 'status' ? 'statuses' : 'priorities'}</option>
              {filterOptions[filter].map((value) => <option key={value} value={value}>{label(value)}</option>)}
            </select>
          </label>
        ))}
      </div>
      <IncidentList key={JSON.stringify([filters, cursor])} filters={filters} cursor={cursor}
        onOpen={setSelected} onNext={setCursor} expire={expire} />
    </section>
  )
}

export function ProductionDashboard({ session, expire }: Expire & { session: Session }) {
  const [view, setView] = useState<'incidents' | 'devices'>('incidents')
  return (
    <>
      <header className="page-heading"><h1>Production dashboard</h1></header>
      <nav className="dashboard-nav" aria-label="Production dashboard sections">
        <button className="back" aria-current={view === 'incidents' ? 'page' : undefined} onClick={() => setView('incidents')}>Incidents</button>
        <button className="back" aria-current={view === 'devices' ? 'page' : undefined} onClick={() => setView('devices')}>Devices</button>
      </nav>
      {view === 'incidents'
        ? <IncidentWorkspace csrfToken={session.csrfToken} expire={expire} />
        : <DeviceInventory expire={expire} />}
    </>
  )
}
