import { useCallback, useEffect, useState, type FormEvent, type ReactNode } from 'react'
import { createRoot } from 'react-dom/client'
import { ApiError, authStatus, label, operatorSession, signInLocal, signOut, type Session } from './api'
import { ProductionDashboard } from './production'
import { DemoSignIn, DemoWorkspace } from './demo'
import './styles.css'

function Brand() {
  return <span className="brand"><span className="mark" aria-hidden="true">◎</span>RescueMesh</span>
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
      {session.identity === 'demo' ? (
        <DemoWorkspace key={session.csrfToken} reviewer={session.verified === false}
          csrfToken={session.csrfToken} expire={expire} />
      ) : session.role === 'admin' ? (
        <ProductionDashboard key={session.csrfToken} session={session} expire={expire} />
      ) : <p role="status">Administrator access is required to view production data.</p>}
    </Workspace>
  )
}

createRoot(document.getElementById('root')!).render(<LiveApp />)
