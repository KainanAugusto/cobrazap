import { useCallback, useEffect, useState } from 'react'
import { api, ApiError } from '../api'

type Plan = {
  id: string
  name: string
  amount: number
  fine_pct: number | null
  interest_pct_month: number | null
  is_active: boolean
}

const inputCls =
  'rounded-lg border border-gray-300 px-3 py-2 text-sm focus:outline-none focus:ring-2 focus:ring-brand-500'

export default function PlansPage({ role }: { role: string }) {
  const [plans, setPlans] = useState<Plan[]>([])
  const [form, setForm] = useState({ name: '', amount: '', finePct: '2.00', interestPctMonth: '1.00' })
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const canWrite = role === 'owner' || role === 'manager'

  const load = useCallback(() => {
    api<Plan[]>('/plans').then(setPlans).catch(() => setPlans([]))
  }, [])

  useEffect(load, [load])

  async function create(e: React.FormEvent) {
    e.preventDefault()
    setBusy(true)
    setError('')
    try {
      await api('/plans', {
        method: 'POST',
        body: JSON.stringify({
          name: form.name,
          amount: form.amount.replace(',', '.'),
          finePct: form.finePct || null,
          interestPctMonth: form.interestPctMonth || null,
        }),
      })
      setForm({ name: '', amount: '', finePct: '2.00', interestPctMonth: '1.00' })
      load()
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Erro ao salvar.')
    } finally {
      setBusy(false)
    }
  }

  return (
    <div>
      <h2 className="text-lg font-semibold text-gray-800">Planos</h2>

      {canWrite && (
        <form onSubmit={create} className="mt-4 bg-white rounded-xl shadow-sm p-4 flex flex-wrap gap-3 items-end">
          <div className="flex flex-col gap-1">
            <label className="text-xs text-gray-500">Nome*</label>
            <input className={inputCls} value={form.name} required
              onChange={(e) => setForm({ ...form, name: e.target.value })} />
          </div>
          <div className="flex flex-col gap-1">
            <label className="text-xs text-gray-500">Valor mensal (R$)*</label>
            <input className={inputCls} value={form.amount} required placeholder="119,90"
              onChange={(e) => setForm({ ...form, amount: e.target.value })} />
          </div>
          <div className="flex flex-col gap-1">
            <label className="text-xs text-gray-500">Multa % (máx. 2)</label>
            <input className={inputCls} value={form.finePct}
              onChange={(e) => setForm({ ...form, finePct: e.target.value })} />
          </div>
          <div className="flex flex-col gap-1">
            <label className="text-xs text-gray-500">Juros % a.m. (máx. 1)</label>
            <input className={inputCls} value={form.interestPctMonth}
              onChange={(e) => setForm({ ...form, interestPctMonth: e.target.value })} />
          </div>
          <button disabled={busy}
            className="rounded-lg bg-brand-600 text-white px-4 py-2 text-sm font-semibold hover:bg-brand-700 disabled:opacity-50">
            {busy ? 'Salvando…' : 'Criar plano'}
          </button>
          {error && <p className="text-sm text-red-600 w-full">{error}</p>}
        </form>
      )}

      <div className="mt-4 bg-white rounded-xl shadow-sm overflow-hidden">
        <table className="w-full text-sm">
          <thead className="bg-gray-50 text-left text-gray-500">
            <tr>
              <th className="px-4 py-2 font-medium">Plano</th>
              <th className="px-4 py-2 font-medium">Valor</th>
              <th className="px-4 py-2 font-medium">Multa / Juros</th>
              <th className="px-4 py-2 font-medium">Status</th>
            </tr>
          </thead>
          <tbody>
            {plans.map((p) => (
              <tr key={p.id} className="border-t">
                <td className="px-4 py-2">{p.name}</td>
                <td className="px-4 py-2">R$ {Number(p.amount).toFixed(2).replace('.', ',')}</td>
                <td className="px-4 py-2 text-gray-600">
                  {p.fine_pct ?? '—'}% / {p.interest_pct_month ?? '—'}% a.m.
                </td>
                <td className="px-4 py-2">{p.is_active ? 'Ativo' : 'Inativo'}</td>
              </tr>
            ))}
            {plans.length === 0 && (
              <tr>
                <td colSpan={4} className="px-4 py-8 text-center text-gray-400">
                  Nenhum plano ainda{canWrite ? ' — crie o primeiro acima.' : '.'}
                </td>
              </tr>
            )}
          </tbody>
        </table>
      </div>
    </div>
  )
}
