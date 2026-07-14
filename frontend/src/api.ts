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
  /** sufixo do `type` RFC 7807 (ex.: 'free-plan-limit', 'trial-expired') — dirige CTAs contextuais. */
  type: string
  constructor(status: number, message: string, type = '') {
    super(message)
    this.status = status
    this.type = type
  }
}

async function parseProblem(res: Response): Promise<never> {
  let detail = `Erro ${res.status}`
  let type = ''
  try {
    const body = await res.json()
    detail = body.detail || body.title || detail
    type = typeof body.type === 'string' ? body.type : ''
  } catch {
    /* corpo não-JSON */
  }
  throw new ApiError(res.status, detail, type)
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

export type TenantStatus = 'trial' | 'free' | 'active' | 'past_due' | 'blocked' | 'suspended' | 'churned'

export type Me = {
  user: { id: string; name: string; email: string; role: string }
  tenant: {
    id: string
    name: string
    segment: string
    status: TenantStatus
    send_channel: 'assisted' | 'automatic'
    timezone: string
    trial_ends_at: string | null
    trial_days_left: number | null
  }
}

export type PspStatus = {
  connected: boolean
  provider?: string
  status?: string
  pix_key?: string | null
  last_check_at?: string | null
  last_error?: string | null
}

export type AsaasConnect = { provider: 'asaas'; api_key: string; pix_key: string }
export type EfiConnect = {
  provider: 'efi'
  client_id: string
  client_secret: string
  cert_p12_base64?: string
  pix_key: string
}

export function getPspStatus() {
  return api<PspStatus>('/connections/psp')
}

/** Conecta o PSP (Asaas = só API key; Efí = client_id/secret + P12). Faz health check no servidor. */
export function connectPsp(req: AsaasConnect | EfiConnect) {
  return api<PspStatus>('/connections/psp', { method: 'POST', body: JSON.stringify(req) })
}

export function testPsp() {
  return api<PspStatus>('/connections/psp/test', { method: 'POST' })
}

export type WhatsappStatus = {
  connected: boolean
  status?: string
  phone_e164?: string | null
  quality_rating?: string | null
}

export function getWhatsappStatus() {
  return api<WhatsappStatus>('/connections/whatsapp')
}

export function connectWhatsapp(req: {
  phoneE164: string
  wabaId: string
  phoneNumberId: string
  accessToken: string
}) {
  return api<WhatsappStatus>('/connections/whatsapp', { method: 'POST', body: JSON.stringify(req) })
}

/** RN-037/038: liga/desliga o envio automático (exige Cloud API conectada e plano pago). */
export function setSendChannel(sendChannel: 'assisted' | 'automatic') {
  return api<{ send_channel: string }>('/tenant/settings', {
    method: 'PUT',
    body: JSON.stringify({ sendChannel }),
  })
}

export type Reply = {
  id: string
  payer: { id: string; name: string; phone_e164: string } | null
  charge_id: string | null
  body: string
  status: string
  promise_date: string | null
  created_at: string
}

export function getReplies() {
  return api<Reply[]>('/replies')
}

export function handleReply(id: string, resolution: 'paid' | 'promise' | 'other', promiseDate?: string) {
  return api<Reply>(`/replies/${id}/handle`, {
    method: 'POST',
    body: JSON.stringify({ resolution, promiseDate }),
  })
}

// --- Billing do SaaS (doc 10, RN-050/052) ---
export type BillingUsage = {
  plan: string
  status: TenantStatus
  monthly_price: string
  charge_quota: number
  charges_used: number
  overage: number
  overage_cost: string
  near_limit: boolean
  trial_days_left: number
  first_paid_at: string | null
}

export type PlanOption = {
  plan: string
  monthly_price: string
  charge_quota: number
  msg_fair_use: number
  overage_price: string
}

export function getBillingUsage() {
  return api<BillingUsage>('/billing/usage')
}

export function getBillingPlans() {
  return api<PlanOption[]>('/billing/plans')
}

/** Ativa/troca o plano (pago → conversão; 'gratis' → downgrade ao piso). Owner (RN-060). */
export function subscribe(plan: string) {
  return api<BillingUsage>('/billing/subscribe', { method: 'POST', body: JSON.stringify({ plan }) })
}

// --- Relatórios E7 (doc 06 §6) ---
export type MonthSummary = {
  expected: string
  received: string
  overdue: string
  recovered_by_dunning: string
}

export type MonthlyDashboard = {
  month: string
  summary: MonthSummary
  evolution: ({ month: string } & MonthSummary)[]
}

export function getMonthlyDashboard(month?: string) {
  return api<MonthlyDashboard>(`/dashboard/monthly${month ? `?month=${month}` : ''}`)
}

/** Baixa um CSV autenticado (Authorization não passa por <a href>) e dispara o download. */
export async function downloadCsv(path: string, filename: string) {
  const tokens = getTokens()
  const res = await fetch(`${API}${path}`, {
    headers: tokens ? { Authorization: `Bearer ${tokens.access_token}` } : {},
  })
  if (!res.ok) await parseProblem(res)
  const blob = await res.blob()
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = filename
  a.click()
  URL.revokeObjectURL(url)
}

// --- Pix Automático (doc 06 §4, US-4.2) ---
export type PixAuthorization = {
  id: string
  contract_id: string
  payer: { id: string; name: string } | null
  amount: string
  status: 'invited' | 'pending' | 'active' | 'rejected' | 'revoked' | 'expired' | 'error'
  invited_at: string
  activated_at: string | null
  join_url: string | null
  wa_link: string | null
}

export function listPixAuthorizations(status?: string) {
  return api<PixAuthorization[]>(`/pix-authorizations${status ? `?status=${status}` : ''}`)
}

export type InviteResult = {
  invited: { authorization_id: string; contract_id: string; status: string; join_url: string; wa_link: string }[]
  errors: { contract_id: string; error: string; detail: string }[]
}

export function invitePixAuto(contractIds: string[]) {
  return api<InviteResult>('/pix-authorizations/invite', {
    method: 'POST',
    body: JSON.stringify({ contractIds }),
  })
}

export function resendPixAutoInvite(id: string) {
  return api<PixAuthorization>(`/pix-authorizations/${id}/resend-invite`, { method: 'POST' })
}

export function cancelPixAuto(id: string) {
  return api<PixAuthorization>(`/pix-authorizations/${id}/cancel`, { method: 'POST' })
}
