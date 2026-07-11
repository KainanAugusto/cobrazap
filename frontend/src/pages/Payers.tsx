import { useCallback, useEffect, useState } from 'react'
import { api, ApiError, type TenantStatus } from '../api'

type Payer = {
  id: string
  name: string
  phone_e164: string
  email: string | null
  notes: string | null
}

type Plan = { id: string; name: string; amount: number; is_active: boolean }
type Contract = { id: string; payer_id: string; status: string; amount: number; due_day: number }

const inputCls =
  'rounded-lg border border-gray-300 px-3 py-2 text-sm focus:outline-none focus:ring-2 focus:ring-brand-500'

export default function PayersPage({ tenantStatus }: { tenantStatus: TenantStatus }) {
  const [payers, setPayers] = useState<Payer[]>([])
  const [plans, setPlans] = useState<Plan[]>([])
  const [contracts, setContracts] = useState<Contract[]>([])
  const [q, setQ] = useState('')
  const [form, setForm] = useState({ name: '', phone: '', email: '' })
  const [contractFor, setContractFor] = useState<string | null>(null)
  const [error, setError] = useState('')
  const [limitHit, setLimitHit] = useState(false)
  const [busy, setBusy] = useState(false)

  const load = useCallback(() => {
    api<Payer[]>(`/payers?q=${encodeURIComponent(q)}`).then(setPayers).catch(() => setPayers([]))
    api<Plan[]>('/plans').then(setPlans).catch(() => setPlans([]))
    api<Contract[]>('/contracts?status=active').then(setContracts).catch(() => setContracts([]))
  }, [q])

  useEffect(load, [load])

  async function create(e: React.FormEvent) {
    e.preventDefault()
    setBusy(true)
    setError('')
    try {
      await api('/payers', { method: 'POST', body: JSON.stringify({ ...form, email: form.email || null }) })
      setForm({ name: '', phone: '', email: '' })
      setLimitHit(false)
      load()
    } catch (err) {
      // RN-054: piso Grátis devolve 402 free-plan-limit — CTA contextual, nunca bloqueio silencioso
      if (err instanceof ApiError && err.status === 402) {
        setLimitHit(true)
        api('/track', { method: 'POST', body: JSON.stringify({ event: 'upgrade_cta.payer_limit' }) })
          .catch(() => undefined)
      } else {
        setLimitHit(false)
        setError(err instanceof ApiError ? err.message : 'Erro ao salvar.')
      }
    } finally {
      setBusy(false)
    }
  }

  return (
    <div>
      <div className="flex items-center justify-between">
        <h2 className="text-lg font-semibold text-gray-800">Pagadores</h2>
        <input className={inputCls} placeholder="Buscar por nome ou telefone…" value={q}
          onChange={(e) => setQ(e.target.value)} />
      </div>

      <form onSubmit={create} className="mt-4 bg-white rounded-xl shadow-sm p-4 flex flex-wrap gap-3 items-end">
        <div className="flex flex-col gap-1">
          <label className="text-xs text-gray-500">Nome*</label>
          <input className={inputCls} value={form.name} required
            onChange={(e) => setForm({ ...form, name: e.target.value })} />
        </div>
        <div className="flex flex-col gap-1">
          <label className="text-xs text-gray-500">WhatsApp* (DDD + número)</label>
          <input className={inputCls} value={form.phone} required placeholder="44 99999-8888"
            onChange={(e) => setForm({ ...form, phone: e.target.value })} />
        </div>
        <div className="flex flex-col gap-1">
          <label className="text-xs text-gray-500">E-mail</label>
          <input className={inputCls} type="email" value={form.email}
            onChange={(e) => setForm({ ...form, email: e.target.value })} />
        </div>
        <button disabled={busy}
          className="rounded-lg bg-brand-600 text-white px-4 py-2 text-sm font-semibold hover:bg-brand-700 disabled:opacity-50">
          {busy ? 'Salvando…' : 'Adicionar'}
        </button>
        {error && <p className="text-sm text-red-600 w-full">{error}</p>}
      </form>

      {limitHit && (
        <div className="mt-4 rounded-xl bg-amber-50 border border-amber-200 p-4">
          <p className="text-sm text-amber-900">
            {tenantStatus === 'free'
              ? 'Você chegou ao limite de 10 pagadores do piso Grátis. Seus pagadores atuais continuam funcionando — assine um plano para cadastrar mais.'
              : 'Você atingiu o limite de pagadores. Assine um plano para continuar cadastrando.'}
          </p>
        </div>
      )}

      <div className="mt-4 bg-white rounded-xl shadow-sm overflow-hidden">
        <table className="w-full text-sm">
          <thead className="bg-gray-50 text-left text-gray-500">
            <tr>
              <th className="px-4 py-2 font-medium">Nome</th>
              <th className="px-4 py-2 font-medium">WhatsApp</th>
              <th className="px-4 py-2 font-medium">Mensalidade</th>
              <th className="px-4 py-2"></th>
            </tr>
          </thead>
          <tbody>
            {payers.map((p) => {
              const contract = contracts.find((c) => c.payer_id === p.id)
              return (
                <tr key={p.id} className="border-t align-top">
                  <td className="px-4 py-2">{p.name}</td>
                  <td className="px-4 py-2 text-gray-600">{p.phone_e164}</td>
                  <td className="px-4 py-2 text-gray-600">
                    {contract
                      ? `R$ ${Number(contract.amount).toFixed(2).replace('.', ',')} · dia ${contract.due_day}`
                      : '—'}
                  </td>
                  <td className="px-4 py-2 text-right">
                    {!contract && (
                      contractFor === p.id
                        ? <ContractForm payerId={p.id} plans={plans}
                            onDone={() => { setContractFor(null); load() }}
                            onCancel={() => setContractFor(null)} />
                        : <button onClick={() => setContractFor(p.id)}
                            className="text-xs text-brand-600 font-semibold hover:underline">
                            + cobrança recorrente
                          </button>
                    )}
                  </td>
                </tr>
              )
            })}
            {payers.length === 0 && (
              <tr>
                <td colSpan={4} className="px-4 py-8 text-center text-gray-400">
                  Nenhum pagador ainda — adicione acima ou use a aba Importar.
                </td>
              </tr>
            )}
          </tbody>
        </table>
      </div>
    </div>
  )
}

function ContractForm({ payerId, plans, onDone, onCancel }: {
  payerId: string
  plans: Plan[]
  onDone: () => void
  onCancel: () => void
}) {
  const [planId, setPlanId] = useState(plans[0]?.id ?? '')
  const [dueDay, setDueDay] = useState('10')
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)

  async function submit(e: React.FormEvent) {
    e.preventDefault()
    setBusy(true)
    setError('')
    try {
      await api('/contracts', {
        method: 'POST',
        body: JSON.stringify({ payerId, planId, dueDay: Number(dueDay) }),
      })
      onDone()
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Erro ao criar contrato.')
    } finally {
      setBusy(false)
    }
  }

  if (plans.length === 0) {
    return <span className="text-xs text-gray-400">Crie um plano primeiro (aba Planos)</span>
  }

  return (
    <form onSubmit={submit} className="flex items-center gap-2 justify-end">
      <select className={inputCls + ' text-xs'} value={planId} onChange={(e) => setPlanId(e.target.value)}>
        {plans.filter((p) => p.is_active).map((p) => (
          <option key={p.id} value={p.id}>{p.name}</option>
        ))}
      </select>
      <input className={inputCls + ' w-16 text-xs'} type="number" min={1} max={28} value={dueDay}
        onChange={(e) => setDueDay(e.target.value)} title="Dia de vencimento (1–28)" />
      <button disabled={busy}
        className="rounded-lg bg-brand-600 text-white px-3 py-1.5 text-xs font-semibold hover:bg-brand-700 disabled:opacity-50">
        Criar
      </button>
      <button type="button" onClick={onCancel} className="text-xs text-gray-400 hover:text-gray-600">✕</button>
      {error && <span className="text-xs text-red-600">{error}</span>}
    </form>
  )
}
