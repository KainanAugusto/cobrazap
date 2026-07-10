import { useEffect, useState } from 'react'
import { api, ApiError, getTokens, login, logout, register, type Me } from './api'
import PayersPage from './pages/Payers'
import PlansPage from './pages/Plans'

type View = 'login' | 'register' | 'app'

export default function App() {
  const [view, setView] = useState<View>(getTokens() ? 'app' : 'login')
  const [me, setMe] = useState<Me | null>(null)

  useEffect(() => {
    if (view === 'app') {
      api<Me>('/me')
        .then(setMe)
        .catch(() => {
          logout()
          setView('login')
        })
    }
  }, [view])

  if (view === 'app' && me) return <Shell me={me} onLogout={() => { logout(); setMe(null); setView('login') }} />
  if (view === 'app') return <Centered><p className="text-gray-500">Carregando…</p></Centered>
  if (view === 'register') return <RegisterPage onDone={() => setView('app')} onLogin={() => setView('login')} />
  return <LoginPage onDone={() => setView('app')} onRegister={() => setView('register')} />
}

function Centered({ children }: { children: React.ReactNode }) {
  return <div className="min-h-screen flex items-center justify-center bg-gray-50">{children}</div>
}

function Card({ title, children }: { title: string; children: React.ReactNode }) {
  return (
    <div className="w-full max-w-md bg-white rounded-xl shadow p-8">
      <div className="mb-6 text-center">
        <span className="text-2xl font-bold text-brand-600">Cobra</span>
        <span className="text-2xl font-bold text-gray-800">Zap</span>
        <h1 className="mt-2 text-lg font-medium text-gray-700">{title}</h1>
      </div>
      {children}
    </div>
  )
}

const inputCls =
  'w-full rounded-lg border border-gray-300 px-3 py-2 text-sm focus:outline-none focus:ring-2 focus:ring-brand-500'
const buttonCls =
  'w-full rounded-lg bg-brand-600 text-white py-2 text-sm font-semibold hover:bg-brand-700 disabled:opacity-50'

function LoginPage({ onDone, onRegister }: { onDone: () => void; onRegister: () => void }) {
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)

  async function submit(e: React.FormEvent) {
    e.preventDefault()
    setBusy(true)
    setError('')
    try {
      await login(email, password)
      onDone()
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Falha ao entrar. Tente novamente.')
    } finally {
      setBusy(false)
    }
  }

  return (
    <Centered>
      <Card title="Entrar na sua conta">
        <form onSubmit={submit} className="space-y-4">
          <input className={inputCls} type="email" placeholder="E-mail" value={email}
            onChange={(e) => setEmail(e.target.value)} required />
          <input className={inputCls} type="password" placeholder="Senha" value={password}
            onChange={(e) => setPassword(e.target.value)} required />
          {error && <p className="text-sm text-red-600">{error}</p>}
          <button className={buttonCls} disabled={busy}>{busy ? 'Entrando…' : 'Entrar'}</button>
        </form>
        <p className="mt-4 text-center text-sm text-gray-500">
          Ainda não tem conta?{' '}
          <button className="text-brand-600 font-medium" onClick={onRegister}>Comece grátis</button>
        </p>
      </Card>
    </Centered>
  )
}

function RegisterPage({ onDone, onLogin }: { onDone: () => void; onLogin: () => void }) {
  const [form, setForm] = useState({ tenantName: '', segment: 'academia', name: '', email: '', password: '' })
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)

  function set<K extends keyof typeof form>(key: K, value: string) {
    setForm((f) => ({ ...f, [key]: value }))
  }

  async function submit(e: React.FormEvent) {
    e.preventDefault()
    setBusy(true)
    setError('')
    try {
      await register(form)
      onDone()
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Falha ao criar conta. Tente novamente.')
    } finally {
      setBusy(false)
    }
  }

  return (
    <Centered>
      <Card title="Crie sua conta grátis">
        <form onSubmit={submit} className="space-y-4">
          <input className={inputCls} placeholder="Nome do seu negócio" value={form.tenantName}
            onChange={(e) => set('tenantName', e.target.value)} required />
          <select className={inputCls} value={form.segment} onChange={(e) => set('segment', e.target.value)}>
            <option value="academia">Academia</option>
            <option value="escolinha">Escolinha</option>
            <option value="curso">Curso</option>
            <option value="clinica">Clínica / Studio</option>
            <option value="outro">Outro</option>
          </select>
          <input className={inputCls} placeholder="Seu nome" value={form.name}
            onChange={(e) => set('name', e.target.value)} required />
          <input className={inputCls} type="email" placeholder="E-mail" value={form.email}
            onChange={(e) => set('email', e.target.value)} required />
          <input className={inputCls} type="password" placeholder="Senha (mín. 8 caracteres)" value={form.password}
            onChange={(e) => set('password', e.target.value)} minLength={8} required />
          {error && <p className="text-sm text-red-600">{error}</p>}
          <button className={buttonCls} disabled={busy}>{busy ? 'Criando…' : 'Criar conta grátis'}</button>
        </form>
        <p className="mt-4 text-center text-sm text-gray-500">
          Já tem conta?{' '}
          <button className="text-brand-600 font-medium" onClick={onLogin}>Entrar</button>
        </p>
        <p className="mt-2 text-center text-xs text-gray-400">
          Plano Grátis: até 30 pagadores e 50 cobranças/mês, sem cartão.
        </p>
      </Card>
    </Centered>
  )
}

type Tab = 'hoje' | 'pagadores' | 'planos'

function Shell({ me, onLogout }: { me: Me; onLogout: () => void }) {
  const [tab, setTab] = useState<Tab>('hoje')

  const tabs: { key: Tab; label: string }[] = [
    { key: 'hoje', label: 'Hoje' },
    { key: 'pagadores', label: 'Pagadores' },
    { key: 'planos', label: 'Planos' },
  ]

  return (
    <div className="min-h-screen bg-gray-50">
      <header className="bg-white border-b">
        <div className="max-w-5xl mx-auto px-4 py-3 flex items-center justify-between">
          <div className="flex items-center gap-6">
            <div>
              <span className="text-xl font-bold text-brand-600">Cobra</span>
              <span className="text-xl font-bold text-gray-800">Zap</span>
              <span className="ml-3 text-sm text-gray-500">{me.tenant.name}</span>
            </div>
            <nav className="flex gap-1">
              {tabs.map((t) => (
                <button key={t.key} onClick={() => setTab(t.key)}
                  className={`px-3 py-1.5 rounded-lg text-sm font-medium ${
                    tab === t.key ? 'bg-brand-50 text-brand-700' : 'text-gray-500 hover:text-gray-800'
                  }`}>
                  {t.label}
                </button>
              ))}
            </nav>
          </div>
          <div className="flex items-center gap-4 text-sm">
            <span className="rounded-full bg-brand-50 text-brand-700 px-3 py-1 font-medium">
              {me.tenant.send_channel === 'assisted' ? 'Plano Grátis · envio assistido' : 'Envio automático'}
            </span>
            <span className="text-gray-600">{me.user.name}</span>
            <button className="text-gray-400 hover:text-gray-600" onClick={onLogout}>Sair</button>
          </div>
        </div>
      </header>
      <main className="max-w-5xl mx-auto px-4 py-8">
        {tab === 'hoje' && <TodayPlaceholder />}
        {tab === 'pagadores' && <PayersPage />}
        {tab === 'planos' && <PlansPage role={me.user.role} />}
      </main>
    </div>
  )
}

function TodayPlaceholder() {
  return (
    <div>
      <h2 className="text-lg font-semibold text-gray-800">Painel "hoje"</h2>
      <p className="mt-2 text-sm text-gray-500">
        Cadastre seus pagadores e planos nas abas acima. A lista do dia — com as mensagens prontas e envio
        em 2 cliques — chega na Fase 2 (doc 03 · E0).
      </p>
      <div className="mt-6 grid grid-cols-1 sm:grid-cols-3 gap-4">
        {['Vencem hoje', 'Atrasados', 'Pagos hoje'].map((label) => (
          <div key={label} className="bg-white rounded-xl shadow-sm p-5">
            <p className="text-sm text-gray-500">{label}</p>
            <p className="mt-1 text-2xl font-bold text-gray-800">—</p>
          </div>
        ))}
      </div>
    </div>
  )
}
