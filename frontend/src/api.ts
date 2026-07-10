// Cliente da API /api/v1 com access token (15 min) + refresh rotativo (doc 06).

const API = '/api/v1'

type Tokens = { access_token: string; refresh_token: string }

export function getTokens(): Tokens | null {
  const raw = localStorage.getItem('cobrazap.tokens')
  return raw ? (JSON.parse(raw) as Tokens) : null
}

export function setTokens(t: Tokens | null) {
  if (t) localStorage.setItem('cobrazap.tokens', JSON.stringify(t))
  else localStorage.removeItem('cobrazap.tokens')
}

export class ApiError extends Error {
  status: number
  constructor(status: number, message: string) {
    super(message)
    this.status = status
  }
}

async function parseProblem(res: Response): Promise<never> {
  let detail = `Erro ${res.status}`
  try {
    const body = await res.json()
    detail = body.detail || body.title || detail
  } catch {
    /* corpo não-JSON */
  }
  throw new ApiError(res.status, detail)
}

async function tryRefresh(): Promise<boolean> {
  const tokens = getTokens()
  if (!tokens) return false
  const res = await fetch(`${API}/auth/refresh`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ refreshToken: tokens.refresh_token }),
  })
  if (!res.ok) {
    setTokens(null)
    return false
  }
  const body = await res.json()
  setTokens({ access_token: body.access_token, refresh_token: body.refresh_token })
  return true
}

/** Chamada autenticada; em 401 tenta 1 refresh e repete. */
export async function api<T>(path: string, init: RequestInit = {}, retried = false): Promise<T> {
  const tokens = getTokens()
  const res = await fetch(`${API}${path}`, {
    ...init,
    headers: {
      'Content-Type': 'application/json',
      ...(tokens ? { Authorization: `Bearer ${tokens.access_token}` } : {}),
      ...init.headers,
    },
  })
  if (res.status === 401 && !retried && (await tryRefresh())) {
    return api<T>(path, init, true)
  }
  if (!res.ok) await parseProblem(res)
  return res.json() as Promise<T>
}

export async function login(email: string, password: string) {
  const res = await fetch(`${API}/auth/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ email, password }),
  })
  if (!res.ok) await parseProblem(res)
  const body = await res.json()
  setTokens({ access_token: body.access_token, refresh_token: body.refresh_token })
  return body
}

export async function register(input: {
  tenantName: string
  segment: string
  name: string
  email: string
  password: string
}) {
  const res = await fetch(`${API}/auth/register`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(input),
  })
  if (!res.ok) await parseProblem(res)
  const body = await res.json()
  setTokens({ access_token: body.access_token, refresh_token: body.refresh_token })
  return body
}

export function logout() {
  setTokens(null)
}

export type Me = {
  user: { id: string; name: string; email: string; role: string }
  tenant: {
    id: string
    name: string
    segment: string
    status: string
    send_channel: string
    timezone: string
  }
}
