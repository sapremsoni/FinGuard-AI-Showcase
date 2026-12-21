import { Activity, Database, Cpu, RefreshCw, ShieldCheck, Menu, X, LayoutDashboard, Wallet, List, Tags, Upload, Files, PieChart, Target, Repeat, FlaskConical, ShieldAlert, TrendingUp, MessageSquare, Bell, User, Lock, Settings, LogOut } from 'lucide-react'
import { lazy, Suspense, useEffect, useRef, useState } from 'react'
import { createRoot } from 'react-dom/client'
import { BrowserRouter, Link, NavLink, Navigate, Outlet, Route, Routes, useLocation, useNavigate } from 'react-router-dom'
import { ProfilePage, SecurityPage } from './auth/account'
import { identityApi } from './auth/api'
import { AuthPage, ResetPage, useAction } from './auth/forms'
import { RequireSession, SessionProvider, useSession } from './auth/session'
import { fetchReadiness, type Readiness } from './health'
import { AccountsPage, CategoriesPage } from './finance/accounts'
import { TransactionsPage } from './finance/transactions'
import { ImportsPage } from './documents/imports'
import { DocumentsPage } from './documents/library'
import { BudgetsPage, GoalsPage, SubscriptionsPage } from './planning/pages'
import { FraudPage } from './fraud/page'
import { ForecastPage } from './forecast/page'
import { AssistantPage } from './assistant/page'
import { AdminPage } from './admin/page'
import { NotificationsPage } from './notification/page'
import { SimulatorPage } from './simulator/page'
import './styles.css'
import './finance/styles.css'
import './documents/styles.css'

const DashboardPage = lazy(() => import('./analytics/dashboard'))

type Check =
  | { state: 'loading' }
  | { state: 'error' }
  | { state: 'complete'; readiness: Readiness; checkedAt: Date }

function StatusPage() {
  const [request, setRequest] = useState(0)
  const [check, setCheck] = useState<Check>({ state: 'loading' })

  useEffect(() => {
    const controller = new AbortController()
    fetchReadiness(controller.signal)
      .then(readiness => {
        if (!controller.signal.aborted) {
          setCheck({ state: 'complete', readiness, checkedAt: new Date() })
        }
      })
      .catch(() => {
        if (!controller.signal.aborted) setCheck({ state: 'error' })
      })
    return () => controller.abort()
  }, [request])

  const result = check.state === 'complete' ? check.readiness : undefined
  const operational = result?.status === 'ready' && result.ml === 'ready'
  const headline = {
    loading: 'Checking services',
    error: 'Could not reach the API',
    complete: operational ? 'All services operational'
      : result?.status === 'ready' ? 'Operating with limited availability'
        : 'Platform unavailable',
  }[check.state]

  const services = [
    { name: 'Application API', details: 'Spring Boot', icon: Activity,
      status: result ? 'Connected' : check.state === 'error' ? 'Unavailable' : undefined },
    { name: 'Database', details: 'PostgreSQL', icon: Database,
      status: result && (result.database === 'ready' ? 'Ready' : 'Unavailable') },
    { name: 'ML service', details: 'FastAPI · internal', icon: Cpu,
      status: result && (result.ml === 'ready' ? 'Ready' : 'Unavailable') },
  ]

  return (
    <main className="shell" id="main-content" tabIndex={-1}>
        <div className="page-heading">
          <div>
            <h1>System status</h1>
            <p>Live connectivity checks for the FinGuard AI platform.</p>
          </div>
          <button disabled={check.state === 'loading'} onClick={() => {
            setCheck({ state: 'loading' })
            setRequest(previous => previous + 1)
          }}><RefreshCw size={16} aria-hidden="true" /> Run check</button>
        </div>
        <section className="panel status-panel" aria-label="Service health" aria-busy={check.state === 'loading'}>
          <div className="summary" role="status">
            <span className={operational ? 'indicator online' : 'indicator'} />
            <strong>{headline}</strong>
          </div>
          <ul>
            {services.map(({ name, details, icon: Icon, status }) => (
              <li key={name}>
                <span className="service-icon"><Icon size={20} aria-hidden="true" /></span>
                <span className="service-name"><strong>{name}</strong><small>{details}</small></span>
                <span className={status === 'Ready' || status === 'Connected' ? 'badge ready' : 'badge'}>
                  {status ?? (check.state === 'loading' ? 'Checking' : 'Unknown')}
                </span>
              </li>
            ))}
          </ul>
        </section>
        {check.state === 'complete' && <p className="timestamp">Last checked <time dateTime={check.checkedAt.toISOString()}>{check.checkedAt.toLocaleTimeString()}</time></p>}
        {check.state === 'error' && <p className="timestamp">Run the check again to retry.</p>}
    </main>
  )
}

const navigation = [
  { title: 'Workspace', links: [
    ['/dashboard', 'Overview', LayoutDashboard], ['/accounts', 'Accounts', Wallet],
    ['/transactions', 'Transactions', List], ['/categories', 'Categories', Tags],
    ['/imports', 'Imports', Upload], ['/documents', 'Documents', Files],
  ] },
  { title: 'Planning & insights', links: [
    ['/budgets', 'Budgets', PieChart], ['/savings-goals', 'Savings', Target],
    ['/subscriptions', 'Recurring', Repeat], ['/forecasts', 'Forecasts', TrendingUp],
    ['/assistant', 'Assistant', MessageSquare], ['/simulator', 'Simulator', FlaskConical],
  ] },
  { title: 'Monitoring & settings', links: [
    ['/fraud', 'Fraud monitoring', ShieldAlert], ['/notifications', 'Notifications', Bell],
    ['/profile', 'Profile', User], ['/security', 'Security', Lock],
    ['/admin', 'Administration', Settings],
  ] },
] as const

type Theme = 'system' | 'light' | 'dark'

function ThemeControl() {
  const [theme, setTheme] = useState<Theme>(() => {
    try {
      const saved = localStorage.getItem('finguard-theme')
      if (saved === 'light' || saved === 'dark') return saved
    } catch { /* The theme still works for this visit. */ }
    return 'system'
  })

  useEffect(() => {
    document.documentElement.dataset.theme = theme
    try { localStorage.setItem('finguard-theme', theme) } catch { /* Storage is optional. */ }
  }, [theme])

  return <label className="theme-control">
    Theme
    <select value={theme} onChange={event => setTheme(event.target.value as Theme)}>
      <option value="system">System</option>
      <option value="light">Light</option>
      <option value="dark">Dark</option>
    </select>
  </label>
}

function App() {
  const { session, setProfile } = useSession()
  const profile = session.state === 'ready' ? session.profile : null
  const navigate = useNavigate()
  const { pathname } = useLocation()
  const { pending, error, run } = useAction()
  const [openMenuPath, setOpenMenuPath] = useState<string | null>(null)
  const menuOpen = openMenuPath === pathname

  const previousPath = useRef(pathname)
  const routeTitle = navigation.flatMap(group => [...group.links])
    .find(([path]) => pathname === path || pathname.startsWith(`${path}/`))?.[1]
  const title = routeTitle ?? ({
    '/login': 'Sign in', '/register': 'Create an account', '/reset-password': 'Reset password',
  } as Record<string, string>)[pathname] ?? 'System status'
  useEffect(() => { document.title = `${title} · FinGuard AI` }, [title])
  useEffect(() => {
    if (previousPath.current !== pathname) {
      document.getElementById('main-content')?.focus()
      previousPath.current = pathname
    }
  }, [pathname])

  return <div className={profile ? 'app-layout signed-in' : 'app-layout'}>
    <a className="skip-link" href="#main-content">Skip to content</a>
    <header className="app-header" onKeyDown={event => {
      if (event.key === 'Escape' && menuOpen && document.getElementById('navigation-toggle')?.getClientRects().length) {
        setOpenMenuPath(null)
        document.getElementById('navigation-toggle')?.focus()
      }
    }}>
      <div className="app-header-inner">
        <Link className="brand" to="/" aria-label="FinGuard AI system status" onClick={() => setOpenMenuPath(null)}>
          <span className="mark"><ShieldCheck size={21} aria-hidden="true" /></span>
          <span>FinGuard<span className="brand-ai"> AI</span></span>
        </Link>
        {profile && <button id="navigation-toggle" className="navigation-toggle" aria-controls="main-navigation"
          aria-expanded={menuOpen} onClick={() => setOpenMenuPath(menuOpen ? null : pathname)}>
          {menuOpen ? <X size={18} aria-hidden="true" /> : <Menu size={18} aria-hidden="true" />} Menu
        </button>}
        <div className={menuOpen ? 'navigation-content menu-open' : 'navigation-content'} id="main-navigation">
          <nav aria-label="Main navigation">
            {profile ? navigation.map(group => <div className="nav-group" key={group.title}>
              <p>{group.title}</p>
              {group.links.filter(([path]) => path !== '/admin' || profile.roles.includes('ADMIN')).map(([path, label, Icon]) =>
                <NavLink to={path} key={path} onClick={() => {
                  setOpenMenuPath(null)
                  if (pathname === path) document.getElementById('main-content')?.focus()
                }}>
                  <Icon size={17} aria-hidden="true" />{label}
                </NavLink>)}
            </div>) : <NavLink to="/login">Sign in</NavLink>}
          </nav>
          <div className="navigation-settings">
            <ThemeControl />
            {profile && <button disabled={pending} onClick={() => void run(async () => {
              await identityApi.logout()
              setProfile(null)
              setOpenMenuPath(null)
              navigate('/login', { replace: true })
            })}><LogOut size={17} aria-hidden="true" /> Sign out</button>}
          </div>
        </div>
      </div>
    </header>
    <div className="app-content">
      {error && <p className="shell form-message error" role="alert">{error}</p>}
      <Routes>
        <Route path="/" element={<StatusPage />} />
        <Route element={<main className="shell identity-main" id="main-content" tabIndex={-1}><Outlet /></main>}>
          <Route path="/login" element={<AuthPage key="login" mode="login" />} />
          <Route path="/register" element={<AuthPage key="register" mode="register" />} />
          <Route path="/reset-password" element={<ResetPage />} />
          <Route path="/profile" element={<RequireSession>{profile && <ProfilePage profile={profile} />}</RequireSession>} />
          <Route path="/security" element={<RequireSession><SecurityPage /></RequireSession>} />
        </Route>
        <Route element={<main className="shell ledger-main" id="main-content" tabIndex={-1}><Outlet /></main>}>
          <Route path="/dashboard" element={<RequireSession><Suspense fallback={<p className="load-state" role="status">Loading dashboard…</p>}>
            <DashboardPage />
          </Suspense></RequireSession>} />
          <Route path="/analytics" element={<RequireSession><Navigate to="/dashboard" replace /></RequireSession>} />
          <Route path="/budgets" element={<RequireSession><BudgetsPage /></RequireSession>} />
          <Route path="/savings-goals" element={<RequireSession><GoalsPage /></RequireSession>} />
          <Route path="/subscriptions" element={<RequireSession><SubscriptionsPage /></RequireSession>} />
          <Route path="/fraud" element={<RequireSession><FraudPage /></RequireSession>} />
          <Route path="/forecasts" element={<RequireSession><ForecastPage /></RequireSession>} />
          <Route path="/admin" element={<RequireSession admin><AdminPage /></RequireSession>} />
          <Route path="/notifications" element={<RequireSession><NotificationsPage /></RequireSession>} />
          <Route path="/assistant" element={<RequireSession><AssistantPage /></RequireSession>} />
          <Route path="/simulator" element={<RequireSession><SimulatorPage /></RequireSession>} />
          <Route path="/accounts" element={<RequireSession><AccountsPage /></RequireSession>} />
          <Route path="/categories" element={<RequireSession><CategoriesPage /></RequireSession>} />
          <Route path="/transactions" element={<RequireSession><TransactionsPage /></RequireSession>} />
          <Route path="/imports/:id?" element={<RequireSession><ImportsPage /></RequireSession>} />
          <Route path="/documents/:id?" element={<RequireSession><DocumentsPage /></RequireSession>} />
        </Route>
        <Route path="*" element={<Navigate to="/" replace />} />
      </Routes>
    </div>
  </div>
}

createRoot(document.getElementById('root')!).render(
  <BrowserRouter><SessionProvider><App /></SessionProvider></BrowserRouter>,
)
