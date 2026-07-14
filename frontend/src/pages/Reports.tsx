import { useCallback, useEffect, useState } from 'react'
import { ApiError, downloadCsv, getMonthlyDashboard, type MonthlyDashboard } from '../api'

/**
 * Relatórios (E7, doc 06 §6): previsto × recebido × em atraso da competência, evolução 6 meses e
 * "recuperado pela régua" (US-7.3 — a prova de valor). No piso Grátis a visão mensal é bloqueada
 * pelo backend (402, doc 10 §2) — a UI mostra o CTA; os CSVs seguem livres (portabilidade RN-053).
 */
export default function ReportsPage({ onGoToBilling }: { onGoToBilling?: () => void }) {
  const [data, setData] = useState<MonthlyDashboard | null>(null)
  const [month, setMonth] = useState('') // '' = mês corrente
  const [gated, setGated] = useState(false)
  const [error, setError] = useState('')

  const load = useCallback(() => {
    setError('')
    getMonthlyDashboard(month || undefined)
      .then((d) => { setData(d); setGated(false) })
      .catch((err) => {
        setData(null)
        if (err instanceof ApiError && err.status === 402) setGated(true)
        else setError(err instanceof ApiError ? err.message : 'Falha ao carregar.')
      })
  }, [month])
  useEffect(load, [load])

  function shiftMonth(delta: number) {
    const base = month ? new Date(month + '-15') : new Date()
    base.setMonth(base.getMonth() + delta)
    setMonth(base.toISOString().substring(0, 7))
  }

  return (
    <div className="max-w-3xl">
      <div className="flex items-center justify-between">
        <h2 className="text-lg font-semibold text-gray-800">Relatórios</h2>
        <div className="flex items-center gap-2 text-sm">
          <button onClick={() => shiftMonth(-1)} className="rounded-lg border px-2 py-1 hover:bg-gray-50">←</button>
          <span className="font-medium text-gray-700 min-w-[5.5rem] text-center">
            {data?.month ?? month ?? ''}
          </span>
          <button onClick={() => shiftMonth(1)} className="rounded-lg border px-2 py-1 hover:bg-gray-50">→</button>
        </div>
      </div>

      {gated && (
        <div className="mt-4 rounded-xl bg-amber-50 border border-amber-200 p-4">
          <p className="text-sm text-amber-900">
            A visão mensal faz parte do trial e dos planos pagos. No piso Grátis você tem o painel
            "hoje" — assine para acompanhar previsto × recebido, evolução e o quanto a régua recuperou.
          </p>
          {onGoToBilling && (
            <button onClick={onGoToBilling}
              className="mt-2 rounded-lg bg-amber-600 text-white px-3 py-1.5 text-xs font-semibold hover:bg-amber-700">
              Ver planos
            </button>
          )}
        </div>
      )}
      {error && <p className="mt-4 text-sm text-red-600">{error}</p>}

      {data && (
        <>
          <div className="mt-4 grid grid-cols-2 sm:grid-cols-4 gap-4">
            <Money label="Previsto no mês" value={data.summary.expected} />
            <Money label="Recebido" value={data.summary.received} accent="green" />
            <Money label="Em atraso" value={data.summary.overdue} accent={data.summary.overdue !== '0.00' ? 'red' : undefined} />
            <Money label="Recuperado pela régua" value={data.summary.recovered_by_dunning} accent="brand" />
          </div>

          <h3 className="mt-8 text-base font-semibold text-gray-800">Evolução (6 meses)</h3>
          <EvolutionChart evolution={data.evolution} />
        </>
      )}

      <h3 className="mt-8 text-base font-semibold text-gray-800">Exportações</h3>
      <p className="mt-1 text-sm text-gray-500">
        Seus dados são seus (LGPD/portabilidade): baixe cobranças e pagamentos em CSV a qualquer momento.
      </p>
      <div className="mt-2 flex gap-3">
        <button onClick={() => downloadCsv('/reports/charges.csv', 'cobrancas.csv').catch(() => undefined)}
          className="rounded-lg border border-gray-300 px-4 py-2 text-sm font-medium hover:bg-gray-50">
          ⬇ Cobranças (CSV)
        </button>
        <button onClick={() => downloadCsv('/reports/payments.csv', 'pagamentos.csv').catch(() => undefined)}
          className="rounded-lg border border-gray-300 px-4 py-2 text-sm font-medium hover:bg-gray-50">
          ⬇ Pagamentos (CSV)
        </button>
      </div>
    </div>
  )
}

function Money({ label, value, accent }: { label: string; value: string; accent?: string }) {
  const color = accent === 'red' ? 'text-red-600' : accent === 'green' ? 'text-brand-600'
    : accent === 'brand' ? 'text-brand-700' : 'text-gray-800'
  return (
    <div className="bg-white rounded-xl shadow-sm p-5">
      <p className="text-sm text-gray-500">{label}</p>
      <p className={`mt-1 text-xl font-bold ${color}`}>R$ {value.replace('.', ',')}</p>
    </div>
  )
}

/** Barras simples previsto × recebido por mês — sem lib de gráfico (bundle enxuto). */
function EvolutionChart({ evolution }: { evolution: ({ month: string; expected: string; received: string })[] }) {
  const max = Math.max(1, ...evolution.map((e) => parseFloat(e.expected)))
  return (
    <div className="mt-3 bg-white rounded-xl shadow-sm p-5">
      <div className="flex items-end gap-3 h-36">
        {evolution.map((e) => {
          const expectedPct = (parseFloat(e.expected) / max) * 100
          const receivedPct = (parseFloat(e.received) / max) * 100
          return (
            <div key={e.month} className="flex-1 flex flex-col items-center gap-1">
              <div className="w-full flex items-end justify-center gap-1 h-28">
                <div className="w-3 bg-gray-200 rounded-t" style={{ height: `${expectedPct}%` }}
                  title={`Previsto: R$ ${e.expected}`} />
                <div className="w-3 bg-brand-500 rounded-t" style={{ height: `${receivedPct}%` }}
                  title={`Recebido: R$ ${e.received}`} />
              </div>
              <span className="text-[10px] text-gray-400">{e.month.substring(5)}</span>
            </div>
          )
        })}
      </div>
      <div className="mt-2 flex gap-4 text-xs text-gray-500">
        <span><span className="inline-block w-3 h-2 bg-gray-200 rounded-sm" /> Previsto</span>
        <span><span className="inline-block w-3 h-2 bg-brand-500 rounded-sm" /> Recebido</span>
      </div>
    </div>
  )
}
