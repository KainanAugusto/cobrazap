import { useCallback, useEffect, useState } from 'react'
import {
  ApiError, connectPsp, connectWhatsapp, getPspStatus, getWhatsappStatus, setSendChannel,
  testPsp, type PspStatus, type TenantStatus, type WhatsappStatus,
} from '../api'

const inputCls =
  'w-full rounded-lg border border-gray-300 px-3 py-2 text-sm focus:outline-none focus:ring-2 focus:ring-brand-500'

/**
 * Conexão Pix self-service (US-1.1, doc 07 §1.1). Asaas é o padrão: cola 1 API key, ~2 min,
 * sem certificado. Efí fica atrás do disclosure "avançado" (mTLS). No piso Grátis o backend
 * bloqueia (402 trial-expired) — a UI mostra o CTA de assinatura.
 */
export default function ConnectionsPage({ tenantStatus, sendChannel, onChannelChanged }: {
  tenantStatus: TenantStatus
  sendChannel: 'assisted' | 'automatic'
  onChannelChanged?: () => void
}) {
  const [status, setStatus] = useState<PspStatus | null>(null)
  const [loading, setLoading] = useState(true)

  const load = useCallback(() => {
    setLoading(true)
    getPspStatus()
      .then(setStatus)
      .catch(() => setStatus({ connected: false }))
      .finally(() => setLoading(false))
  }, [])

  useEffect(load, [load])

  return (
    <div className="max-w-2xl space-y-10">
      <section>
        <h2 className="text-lg font-semibold text-gray-800">Conexão Pix</h2>
        <p className="mt-1 text-sm text-gray-500">
          Opcional. Sem conectar, suas cobranças saem com <strong>Pix estático</strong> e você dá baixa
          na mão. Conectando sua conta, o <strong>QR dinâmico</strong> e a <strong>baixa automática</strong>{' '}
          assumem — sem mudar seu jeito de trabalhar. O dinheiro cai direto na sua conta.
        </p>
        {loading ? (
          <p className="mt-6 text-sm text-gray-400">Carregando…</p>
        ) : (
          <>
            {status?.connected && <ConnectedCard status={status} onChanged={load} />}
            {!status?.connected && <AsaasWizard onConnected={load} lastError={status?.last_error ?? null} />}
          </>
        )}
      </section>

      <WhatsappSection tenantStatus={tenantStatus} sendChannel={sendChannel}
        onChannelChanged={onChannelChanged} />
    </div>
  )
}

/** Envio automático via Cloud API (RN-037/038) — power-up opcional; piso Grátis segue assistido. */
function WhatsappSection({ tenantStatus, sendChannel, onChannelChanged }: {
  tenantStatus: TenantStatus
  sendChannel: 'assisted' | 'automatic'
  onChannelChanged?: () => void
}) {
  const [wa, setWa] = useState<WhatsappStatus | null>(null)
  const [form, setForm] = useState({ phoneE164: '', wabaId: '', phoneNumberId: '', accessToken: '' })
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const [channel, setChannel] = useState(sendChannel)

  const load = useCallback(() => {
    getWhatsappStatus().then(setWa).catch(() => setWa({ connected: false }))
  }, [])
  useEffect(load, [load])

  async function connect(e: React.FormEvent) {
    e.preventDefault()
    setBusy(true)
    setError('')
    try {
      const res = await connectWhatsapp(form)
      if (res.connected) load()
      else setError('A Meta recusou o número/token. Confira os dados e tente de novo.')
    } catch (err) {
      if (err instanceof ApiError && err.type.includes('trial-expired')) {
        setError('O envio automático exige um plano pago. No piso Grátis a régua é assistida.')
      } else {
        setError(err instanceof ApiError ? err.message : 'Falha ao conectar.')
      }
    } finally {
      setBusy(false)
    }
  }

  async function toggle(next: 'assisted' | 'automatic') {
    setError('')
    try {
      const res = await setSendChannel(next)
      setChannel(res.send_channel as 'assisted' | 'automatic')
      onChannelChanged?.()
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Não foi possível trocar o canal.')
    }
  }

  return (
    <section>
      <h2 className="text-lg font-semibold text-gray-800">Envio automático (WhatsApp)</h2>
      <p className="mt-1 text-sm text-gray-500">
        Opcional. Por padrão você envia em 2 cliques (assistido). Conectando a Cloud API oficial, a
        régua envia sozinha e para na hora que o pagamento cai — sem travar na verificação da Meta.
      </p>

      {wa?.connected ? (
        <div className="mt-4 rounded-xl border border-brand-200 bg-brand-50 p-5">
          <p className="font-medium text-brand-800">✓ WhatsApp conectado — {wa.phone_e164}</p>
          <div className="mt-3 flex items-center gap-3">
            <span className="text-sm text-gray-600">Canal da régua:</span>
            <button onClick={() => toggle('assisted')}
              className={`rounded-lg px-3 py-1.5 text-xs font-semibold ${channel === 'assisted'
                ? 'bg-brand-600 text-white' : 'border border-gray-300 text-gray-600'}`}>
              Assistido
            </button>
            <button onClick={() => toggle('automatic')}
              className={`rounded-lg px-3 py-1.5 text-xs font-semibold ${channel === 'automatic'
                ? 'bg-brand-600 text-white' : 'border border-gray-300 text-gray-600'}`}>
              Automático
            </button>
          </div>
        </div>
      ) : tenantStatus === 'free' ? (
        <div className="mt-4 rounded-xl bg-amber-50 border border-amber-200 p-4 text-sm text-amber-900">
          O envio automático faz parte dos planos pagos. No piso Grátis a régua é assistida — assine
          para conectar a Cloud API.
        </div>
      ) : (
        <form onSubmit={connect} className="mt-4 rounded-xl border border-gray-200 bg-white p-5 space-y-3">
          <p className="text-sm text-gray-600">
            Cole os dados da sua conta WhatsApp Business (WABA + token de sistema). Enquanto o Embedded
            Signup não está liberado, a conexão é guiada.
          </p>
          <input className={inputCls} placeholder="Número (+55DDDNÚMERO)" value={form.phoneE164}
            onChange={(e) => setForm({ ...form, phoneE164: e.target.value })} required />
          <input className={inputCls} placeholder="WABA ID" value={form.wabaId}
            onChange={(e) => setForm({ ...form, wabaId: e.target.value })} required />
          <input className={inputCls} placeholder="Phone Number ID" value={form.phoneNumberId}
            onChange={(e) => setForm({ ...form, phoneNumberId: e.target.value })} required />
          <input className={inputCls} placeholder="Token de acesso" value={form.accessToken}
            onChange={(e) => setForm({ ...form, accessToken: e.target.value })} required />
          <button disabled={busy}
            className="rounded-lg bg-brand-600 text-white px-5 py-2 text-sm font-semibold hover:bg-brand-700 disabled:opacity-50">
            {busy ? 'Conectando…' : 'Conectar WhatsApp'}
          </button>
        </form>
      )}
      {error && <p className="mt-3 text-sm text-red-600">{error}</p>}
    </section>
  )
}

function ConnectedCard({ status, onChanged }: { status: PspStatus; onChanged: () => void }) {
  const [busy, setBusy] = useState(false)
  async function revalidate() {
    setBusy(true)
    await testPsp().catch(() => undefined)
    setBusy(false)
    onChanged()
  }
  return (
    <div className="mt-6 rounded-xl border border-brand-200 bg-brand-50 p-5">
      <p className="font-medium text-brand-800">
        ✓ Conectado via {status.provider === 'efi' ? 'Efí' : 'Asaas'}
      </p>
      <p className="mt-1 text-sm text-brand-700">Chave Pix recebedora: {status.pix_key || '—'}</p>
      {status.status !== 'ok' && (
        <p className="mt-1 text-sm text-red-600">Atenção: {status.last_error || 'conexão com erro'}</p>
      )}
      <button onClick={revalidate} disabled={busy}
        className="mt-3 rounded-lg bg-brand-600 text-white px-4 py-2 text-sm font-semibold hover:bg-brand-700 disabled:opacity-50">
        {busy ? 'Testando…' : 'Testar conexão'}
      </button>
    </div>
  )
}

function AsaasWizard({ onConnected, lastError }: { onConnected: () => void; lastError: string | null }) {
  const [apiKey, setApiKey] = useState('')
  const [pixKey, setPixKey] = useState('')
  const [error, setError] = useState(lastError)
  const [busy, setBusy] = useState(false)
  const [advanced, setAdvanced] = useState(false)

  async function submit(e: React.FormEvent) {
    e.preventDefault()
    setBusy(true)
    setError(null)
    try {
      const res = await connectPsp({ provider: 'asaas', api_key: apiKey.trim(), pix_key: pixKey.trim() })
      if (res.connected) {
        onConnected()
      } else {
        setError(res.last_error || 'O Asaas recusou a API key. Confira e tente de novo.')
      }
    } catch (err) {
      if (err instanceof ApiError && err.type.includes('trial-expired')) {
        setError('Conectar uma conta Pix exige um plano pago. No piso Grátis o Pix é estático local.')
      } else {
        setError(err instanceof ApiError ? err.message : 'Falha ao conectar.')
      }
    } finally {
      setBusy(false)
    }
  }

  return (
    <form onSubmit={submit} className="mt-6 rounded-xl border border-gray-200 bg-white p-5">
      <p className="font-medium text-gray-800">Conectar Asaas (recomendado, ~2 min)</p>
      <ol className="mt-2 text-sm text-gray-600 list-decimal list-inside space-y-1">
        <li>No painel Asaas: <strong>Configurações → Integrações → API</strong>.</li>
        <li>Gere/copie sua <strong>chave de API</strong> e cole abaixo. Só isso — sem certificado.</li>
      </ol>
      <div className="mt-4 space-y-3">
        <div>
          <label className="text-xs text-gray-500">Chave de API do Asaas</label>
          <input className={inputCls} value={apiKey} onChange={(e) => setApiKey(e.target.value)}
            placeholder="$aact_..." required />
        </div>
        <div>
          <label className="text-xs text-gray-500">Sua chave Pix recebedora</label>
          <input className={inputCls} value={pixKey} onChange={(e) => setPixKey(e.target.value)}
            placeholder="CPF/CNPJ, e-mail, +55… ou aleatória" required />
        </div>
      </div>
      {error && <p className="mt-3 text-sm text-red-600">{error}</p>}
      <button disabled={busy}
        className="mt-4 rounded-lg bg-brand-600 text-white px-5 py-2 text-sm font-semibold hover:bg-brand-700 disabled:opacity-50">
        {busy ? 'Conectando…' : 'Conectar e testar'}
      </button>

      <div className="mt-5 border-t pt-4">
        <button type="button" onClick={() => setAdvanced((v) => !v)}
          className="text-xs text-gray-500 hover:text-gray-700">
          {advanced ? '▾' : '▸'} Já uso a Efí? Conectar via certificado (avançado)
        </button>
        {advanced && <EfiFields onConnected={onConnected} />}
      </div>
    </form>
  )
}

function EfiFields({ onConnected }: { onConnected: () => void }) {
  const [form, setForm] = useState({ client_id: '', client_secret: '', cert_p12_base64: '', pix_key: '' })
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)

  async function submitEfi() {
    setBusy(true)
    setError(null)
    try {
      const res = await connectPsp({ provider: 'efi', ...form })
      if (res.connected) onConnected()
      else setError(res.last_error || 'A Efí recusou as credenciais.')
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Falha ao conectar.')
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="mt-3 space-y-2">
      <input className={inputCls} placeholder="client_id" value={form.client_id}
        onChange={(e) => setForm({ ...form, client_id: e.target.value })} />
      <input className={inputCls} placeholder="client_secret" value={form.client_secret}
        onChange={(e) => setForm({ ...form, client_secret: e.target.value })} />
      <textarea className={inputCls} placeholder="Certificado P12 em base64" rows={2}
        value={form.cert_p12_base64} onChange={(e) => setForm({ ...form, cert_p12_base64: e.target.value })} />
      <input className={inputCls} placeholder="Chave Pix recebedora" value={form.pix_key}
        onChange={(e) => setForm({ ...form, pix_key: e.target.value })} />
      {error && <p className="text-sm text-red-600">{error}</p>}
      <button type="button" onClick={submitEfi} disabled={busy}
        className="rounded-lg border border-gray-300 px-4 py-2 text-sm font-medium hover:bg-gray-50 disabled:opacity-50">
        {busy ? 'Conectando…' : 'Conectar Efí'}
      </button>
    </div>
  )
}
