import { useCallback, useEffect, useMemo, useState } from 'react'
import {
  ApiError, api, cancelPixAuto, invitePixAuto, listPixAuthorizations, resendPixAutoInvite,
  type PixAuthorization,
} from '../api'

type Contract = { id: string; payer_id: string; status: string; amount: number; due_day: number }
type Payer = { id: string; name: string; phone_e164: string }

const STATUS_LABEL: Record<string, string> = {
  invited: 'Convidado',
  pending: 'Aguardando aceite',
  active: 'Ativo (débito automático)',
  rejected: 'Recusado',
  revoked: 'Cancelado',
  expired: 'Expirado',
  error: 'Erro',
}

/**
 * Funil de adesões ao Pix Automático (US-4.2, RN-020..026): convida contratos ativos, acompanha
 * o status e reenvia/cancela. O convite abre o wa.me com a mensagem pronta (mesmo padrão do
 * envio assistido). Enquanto o adapter do PSP não existe, a adesão fica "Convidado" (doc 06 §4).
 */
export default function PixAutoPage() {
  const [auths, setAuths] = useState<PixAuthorization[]>([])
  const [contracts, setContracts] = useState<Contract[]>([])
  const [payers, setPayers] = useState<Payer[]>([])
  const [selected, setSelected] = useState<Record<string, boolean>>({})
  const [filter, setFilter] = useState('')
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)

  const load = useCallback(() => {
    listPixAuthorizations().then(setAuths).catch(() => setAuths([]))
    api<Contract[]>('/contracts?status=active').then(setContracts).catch(() => setContracts([]))
    api<Payer[]>('/payers?limit=200').then(setPayers).catch(() => setPayers([]))
  }, [])
  useEffect(load, [load])

  const payerName = useCallback(
    (id: string) => payers.find((p) => p.id === id)?.name ?? '—', [payers])

  // Contratos ativos ainda sem adesão viva → candidatos a convite
  const invitable = useMemo(() => {
    const alive = new Set(auths.filter((a) => ['invited', 'pending', 'active'].includes(a.status))
      .map((a) => a.contract_id))
    return contracts.filter((c) => !alive.has(c.id))
  }, [auths, contracts])

  const funnel = useMemo(() => filter ? auths.filter((a) => a.status === filter) : auths, [auths, filter])

  async function sendInvites() {
    const ids = Object.keys(selected).filter((id) => selected[id])
    if (ids.length === 0) return
    setBusy(true)
    setError('')
    try {
      const res = await invitePixAuto(ids)
      // Abre o WhatsApp do primeiro convite (os demais ficam no funil com o link pronto)
      if (res.invited.length > 0) window.open(res.invited[0].wa_link, '_blank')
      if (res.errors.length > 0) setError(res.errors.map((e) => e.detail).join(' · '))
      setSelected({})
      load()
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Falha ao convidar.')
    } finally {
      setBusy(false)
    }
  }

  async function resend(auth: PixAuthorization) {
    setError('')
    try {
      const updated = await resendPixAutoInvite(auth.id)
      if (updated.wa_link) window.open(updated.wa_link, '_blank')
      load()
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Falha ao reenviar.')
    }
  }

  async function cancel(auth: PixAuthorization) {
    setError('')
    try {
      await cancelPixAuto(auth.id)
      load()
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Não foi possível cancelar.')
    }
  }

  return (
    <div className="max-w-3xl">
      <h2 className="text-lg font-semibold text-gray-800">Pix Automático</h2>
      <p className="mt-1 text-sm text-gray-500">
        O pagador autoriza uma vez no app do banco e a cobrança passa a cair sozinha. Convide por
        WhatsApp — quem não aderir continua na régua normal, sem mudança.
      </p>
      {error && <p className="mt-3 text-sm text-red-600">{error}</p>}

      {/* Convidar */}
      {invitable.length > 0 && (
        <div className="mt-4 rounded-xl border border-gray-200 bg-white p-5">
          <p className="font-medium text-gray-800">Convidar para débito automático</p>
          <div className="mt-2 max-h-48 overflow-y-auto space-y-1">
            {invitable.map((c) => (
              <label key={c.id} className="flex items-center gap-2 text-sm text-gray-700">
                <input type="checkbox" checked={!!selected[c.id]}
                  onChange={(e) => setSelected({ ...selected, [c.id]: e.target.checked })} />
                {payerName(c.payer_id)} · R$ {String(c.amount).replace('.', ',')} · dia {c.due_day}
              </label>
            ))}
          </div>
          <button onClick={sendInvites} disabled={busy}
            className="mt-3 rounded-lg bg-brand-600 text-white px-4 py-2 text-sm font-semibold hover:bg-brand-700 disabled:opacity-50">
            {busy ? 'Enviando…' : 'Enviar convites no WhatsApp'}
          </button>
        </div>
      )}

      {/* Funil */}
      <div className="mt-6 flex items-center justify-between">
        <h3 className="text-base font-semibold text-gray-800">Funil de adesões</h3>
        <select className="rounded-lg border border-gray-300 px-2 py-1 text-sm"
          value={filter} onChange={(e) => setFilter(e.target.value)}>
          <option value="">Todos</option>
          {Object.entries(STATUS_LABEL).map(([k, v]) => <option key={k} value={k}>{v}</option>)}
        </select>
      </div>
      {funnel.length === 0 && (
        <p className="mt-2 text-sm text-gray-500">Nenhuma adesão ainda — convide seus contratos acima.</p>
      )}
      <div className="mt-3 space-y-2">
        {funnel.map((a) => (
          <div key={a.id} className="bg-white rounded-xl shadow-sm p-4 flex items-center justify-between gap-4">
            <div>
              <p className="font-medium text-gray-800">{a.payer?.name ?? '—'}
                <span className="ml-2 text-sm text-gray-400">R$ {a.amount.replace('.', ',')}</span>
              </p>
              <p className="text-xs text-gray-500">{STATUS_LABEL[a.status] ?? a.status}</p>
            </div>
            <div className="shrink-0 flex gap-2">
              {a.wa_link && (
                <button onClick={() => resend(a)}
                  className="rounded-lg border border-gray-300 px-3 py-1.5 text-xs font-medium hover:bg-gray-50">
                  Reenviar convite
                </button>
              )}
              {['invited', 'pending', 'active'].includes(a.status) && (
                <button onClick={() => cancel(a)}
                  className="rounded-lg border border-red-200 text-red-600 px-3 py-1.5 text-xs font-medium hover:bg-red-50">
                  Cancelar
                </button>
              )}
            </div>
          </div>
        ))}
      </div>
    </div>
  )
}
