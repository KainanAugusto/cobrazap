import { useCallback, useEffect, useState } from 'react'
import { api, ApiError } from '../api'

type Charge = {
  id: string
  payer_id: string
  kind: string
  competence: string | null
  description: string | null
  amounts: { base: string; paid: string; total_due_today: string }
  due_date: string
  status: string
  via: string | null
}

type Payer = { id: string; name: string }

const STATUS_LABEL: Record<string, string> = {
  scheduled: 'Agendada',
  issued: 'Emitida',
  overdue: 'Em atraso',
  paid: 'Paga',
  paid_late: 'Paga c/ atraso',
  canceled: 'Cancelada',
  written_off: 'Baixada (perda)',
}

const STATUS_CLS: Record<string, string> = {
  overdue: 'bg-red-50 text-red-700',
  paid: 'bg-brand-50 text-brand-700',
  paid_late: 'bg-brand-50 text-brand-700',
  canceled: 'bg-gray-100 text-gray-500',
  written_off: 'bg-gray-100 text-gray-500',
}

export default function ChargesPage() {
  const [charges, setCharges] = useState<Charge[]>([])
  const [payers, setPayers] = useState<Record<string, string>>({})
  const [status, setStatus] = useState('')
  const [error, setError] = useState('')

  const load = useCallback(() => {
    api<Charge[]>(`/charges${status ? `?status=${status}` : ''}`).then(setCharges).catch(() => setCharges([]))
    api<Payer[]>('/payers?limit=200')
      .then((list) => setPayers(Object.fromEntries(list.map((p) => [p.id, p.name]))))
      .catch(() => setPayers({}))
  }, [status])

  useEffect(load, [load])

  async function settle(id: string) {
    try {
      await api(`/charges/${id}/settle-manual`, {
        method: 'POST',
        headers: { 'Idempotency-Key': crypto.randomUUID() },
        body: JSON.stringify({ method: 'pix' }),
      })
      load()
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Erro na baixa.')
    }
  }

  return (
    <div>
      <div className="flex items-center justify-between">
        <h2 className="text-lg font-semibold text-gray-800">Cobranças</h2>
        <select value={status} onChange={(e) => setStatus(e.target.value)}
          className="rounded-lg border border-gray-300 px-3 py-2 text-sm">
          <option value="">Todas</option>
          <option value="scheduled">Agendadas</option>
          <option value="issued">Emitidas</option>
          <option value="overdue">Em atraso</option>
          <option value="paid">Pagas</option>
        </select>
      </div>
      {error && <p className="mt-3 text-sm text-red-600">{error}</p>}

      <div className="mt-4 bg-white rounded-xl shadow-sm overflow-hidden">
        <table className="w-full text-sm">
          <thead className="bg-gray-50 text-left text-gray-500">
            <tr>
              <th className="px-4 py-2 font-medium">Pagador</th>
              <th className="px-4 py-2 font-medium">Descrição</th>
              <th className="px-4 py-2 font-medium">Vencimento</th>
              <th className="px-4 py-2 font-medium">Devido hoje</th>
              <th className="px-4 py-2 font-medium">Status</th>
              <th className="px-4 py-2"></th>
            </tr>
          </thead>
          <tbody>
            {charges.map((c) => {
              const open = ['scheduled', 'issued', 'overdue'].includes(c.status)
              return (
                <tr key={c.id} className="border-t">
                  <td className="px-4 py-2">{payers[c.payer_id] ?? '…'}</td>
                  <td className="px-4 py-2 text-gray-600">{c.description ?? '—'}</td>
                  <td className="px-4 py-2 text-gray-600">
                    {c.due_date.split('-').reverse().join('/')}
                  </td>
                  <td className="px-4 py-2 font-medium">
                    R$ {c.amounts.total_due_today.replace('.', ',')}
                  </td>
                  <td className="px-4 py-2">
                    <span className={`rounded-full px-2 py-0.5 text-xs font-medium ${STATUS_CLS[c.status] ?? 'bg-gray-50 text-gray-600'}`}>
                      {STATUS_LABEL[c.status] ?? c.status}
                    </span>
                  </td>
                  <td className="px-4 py-2 text-right">
                    {open && (
                      <button onClick={() => settle(c.id)}
                        className="text-xs text-brand-600 font-semibold hover:underline">
                        dar baixa
                      </button>
                    )}
                  </td>
                </tr>
              )
            })}
            {charges.length === 0 && (
              <tr>
                <td colSpan={6} className="px-4 py-8 text-center text-gray-400">
                  Nenhuma cobrança{status ? ' com este filtro' : ' ainda — elas são geradas automaticamente a partir dos contratos ativos'}.
                </td>
              </tr>
            )}
          </tbody>
        </table>
      </div>
    </div>
  )
}
