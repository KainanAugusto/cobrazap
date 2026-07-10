import { useCallback, useEffect, useState } from 'react'
import { api, ApiError } from '../api'

type Dashboard = {
  date: string
  due_today: number
  overdue: number
  paid_today: number
  send_tasks_pending: number
}

type SendTask = {
  id: string
  payer: { id: string; name: string; phone_e164: string }
  charges: { charge_id: string; description: string; total_due: string; due_date: string; status: string }[]
  template_key: string
  message_text: string
  wa_link: string
}

type Settings = { pix_static_key: string | null }

const inputCls =
  'rounded-lg border border-gray-300 px-3 py-2 text-sm focus:outline-none focus:ring-2 focus:ring-brand-500'

export default function TodayPage() {
  const [dash, setDash] = useState<Dashboard | null>(null)
  const [tasks, setTasks] = useState<SendTask[]>([])
  const [settings, setSettings] = useState<Settings | null>(null)
  const [sentNow, setSentNow] = useState<Record<string, boolean>>({})
  const [error, setError] = useState('')

  const load = useCallback(() => {
    api<Dashboard>('/dashboard/today').then(setDash).catch(() => setDash(null))
    api<Settings>('/tenant/settings').then(setSettings).catch(() => setSettings(null))
    api<SendTask[]>('/send-tasks')
      .then((t) => {
        setTasks(t)
        setError('')
      })
      .catch((err) => {
        setTasks([])
        if (err instanceof ApiError && err.status === 409) setError(err.message)
      })
  }, [])

  useEffect(load, [load])

  async function openWhatsApp(task: SendTask) {
    window.open(task.wa_link, '_blank')
    try {
      await api(`/send-tasks/${task.id}/mark-sent`, { method: 'POST' })
      setSentNow((s) => ({ ...s, [task.id]: true }))
      setTimeout(load, 400)
    } catch {
      /* tarefa pode já ter sido marcada */
    }
  }

  async function undo(taskId: string) {
    await api(`/send-tasks/${taskId}/unmark`, { method: 'POST' }).catch(() => undefined)
    setSentNow((s) => ({ ...s, [taskId]: false }))
    load()
  }

  async function settle(chargeId: string) {
    try {
      await api(`/charges/${chargeId}/settle-manual`, {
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
      <h2 className="text-lg font-semibold text-gray-800">Painel "hoje"</h2>

      <div className="mt-4 grid grid-cols-2 sm:grid-cols-4 gap-4">
        <Stat label="Vencem hoje" value={dash?.due_today} />
        <Stat label="Atrasados" value={dash?.overdue} accent={dash && dash.overdue > 0 ? 'red' : undefined} />
        <Stat label="Pagos hoje" value={dash?.paid_today} accent="green" />
        <Stat label="Mensagens p/ enviar" value={dash?.send_tasks_pending} accent="brand" />
      </div>

      {settings && !settings.pix_static_key && <PixKeySetup onSaved={load} />}
      {error && <p className="mt-4 text-sm text-red-600">{error}</p>}

      <h3 className="mt-8 text-base font-semibold text-gray-800">
        Lista do dia {tasks.length > 0 && <span className="text-gray-400 font-normal">— {tasks.length} mensagens em 2 cliques</span>}
      </h3>
      {tasks.length === 0 && (
        <p className="mt-2 text-sm text-gray-500">
          Nenhuma mensagem pendente. As tarefas aparecem aqui nos dias da régua (lembrete, vencimento e atrasos).
        </p>
      )}
      <div className="mt-3 space-y-3">
        {tasks.map((task) => (
          <div key={task.id} className="bg-white rounded-xl shadow-sm p-4">
            <div className="flex items-start justify-between gap-4">
              <div className="min-w-0">
                <p className="font-medium text-gray-800">
                  {task.payer.name} <span className="text-gray-400 text-sm">{task.payer.phone_e164}</span>
                </p>
                {task.charges.map((c) => (
                  <p key={c.charge_id} className="text-sm text-gray-600">
                    {c.description || 'Cobrança'} · <strong>R$ {c.total_due.replace('.', ',')}</strong> · vence{' '}
                    {c.due_date.split('-').reverse().slice(0, 2).join('/')}
                    {c.status === 'overdue' && <span className="text-red-600"> · em atraso</span>}
                    <button onClick={() => settle(c.charge_id)}
                      className="ml-3 text-xs text-brand-600 font-semibold hover:underline">
                      dar baixa
                    </button>
                  </p>
                ))}
                <details className="mt-1">
                  <summary className="text-xs text-gray-400 cursor-pointer">ver mensagem</summary>
                  <pre className="mt-1 text-xs text-gray-600 whitespace-pre-wrap font-sans bg-gray-50 rounded p-2">
                    {task.message_text}
                  </pre>
                </details>
              </div>
              <div className="shrink-0 text-right">
                {sentNow[task.id] ? (
                  <button onClick={() => undo(task.id)} className="text-xs text-gray-500 hover:underline">
                    Desfazer envio
                  </button>
                ) : (
                  <button onClick={() => openWhatsApp(task)}
                    className="rounded-lg bg-brand-600 text-white px-4 py-2 text-sm font-semibold hover:bg-brand-700">
                    Enviar no WhatsApp
                  </button>
                )}
              </div>
            </div>
          </div>
        ))}
      </div>
    </div>
  )
}

function Stat({ label, value, accent }: { label: string; value?: number; accent?: string }) {
  const color = accent === 'red' ? 'text-red-600' : accent === 'green' ? 'text-brand-600'
    : accent === 'brand' ? 'text-brand-700' : 'text-gray-800'
  return (
    <div className="bg-white rounded-xl shadow-sm p-5">
      <p className="text-sm text-gray-500">{label}</p>
      <p className={`mt-1 text-2xl font-bold ${color}`}>{value ?? '—'}</p>
    </div>
  )
}

/** RN-039 + doc 08 §5.3: configurar chave com QR de teste antes da 1ª cobrança. */
function PixKeySetup({ onSaved }: { onSaved: () => void }) {
  const [key, setKey] = useState('')
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)

  async function save(e: React.FormEvent) {
    e.preventDefault()
    setBusy(true)
    setError('')
    try {
      await api('/tenant/settings', { method: 'PUT', body: JSON.stringify({ pixStaticKey: key }) })
      onSaved()
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Chave inválida.')
    } finally {
      setBusy(false)
    }
  }

  return (
    <form onSubmit={save} className="mt-4 rounded-xl border-2 border-dashed border-brand-500 bg-brand-50 p-4">
      <p className="text-sm font-medium text-brand-700">
        Configure sua chave Pix para as mensagens saírem com o "copia e cola" no valor exato.
      </p>
      <p className="mt-1 text-xs text-brand-700/80">
        Dica de segurança: depois de salvar, pague R$ 0,01 para você mesmo e confira o nome do recebedor.
      </p>
      <div className="mt-2 flex gap-2">
        <input className={inputCls + ' flex-1'} placeholder="CPF/CNPJ, e-mail, +55… ou chave aleatória"
          value={key} onChange={(e) => setKey(e.target.value)} required />
        <button disabled={busy}
          className="rounded-lg bg-brand-600 text-white px-4 py-2 text-sm font-semibold hover:bg-brand-700 disabled:opacity-50">
          Salvar
        </button>
      </div>
      {error && <p className="mt-2 text-sm text-red-600">{error}</p>}
    </form>
  )
}
