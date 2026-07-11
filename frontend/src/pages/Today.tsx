import { useCallback, useEffect, useState } from 'react'
import { api, ApiError, type Me } from '../api'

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

/** Eventos de CTA já contabilizados como exibidos nesta sessão (dedupe de telemetria). */
const shownCtaEvents = new Set<string>()

export default function TodayPage({ me, onGoToConnections }: { me: Me; onGoToConnections: () => void }) {
  const [dash, setDash] = useState<Dashboard | null>(null)
  const [tasks, setTasks] = useState<SendTask[]>([])
  const [settings, setSettings] = useState<Settings | null>(null)
  const [sentNow, setSentNow] = useState<Record<string, boolean>>({})
  const [error, setError] = useState('')
  const [settledOnce, setSettledOnce] = useState(false)
  const [upgradeAck, setUpgradeAck] = useState(false)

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
      setSettledOnce(true)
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

      {settings && !settings.pix_static_key && (
        <PixKeySetup onSaved={load} showAsaasHint={me.tenant.status !== 'free'} onConnect={onGoToConnections} />
      )}
      {error && <p className="mt-4 text-sm text-red-600">{error}</p>}

      {/* US-0.4: CTA por gatilho de TEMPO — contagem regressiva do trial */}
      {me.tenant.status === 'trial' && (
        <UpgradeBanner event="upgrade_cta.trial_countdown" dismissable={false}
          text={`Seu trial termina em ${me.tenant.trial_days_left ?? 0} ${
            me.tenant.trial_days_left === 1 ? 'dia' : 'dias'
          }. Tudo está liberado — conecte sua conta Pix (Asaas, ~2 min) e o WhatsApp automático enquanto testa.`}
          actionLabel="Conectar agora" onAction={onGoToConnections} />
      )}
      {/* US-0.4: CTA por gatilho de TEMPO — piso Grátis (pós-trial) */}
      {me.tenant.status === 'free' && (
        <UpgradeBanner event="upgrade_cta.free_floor" dismissable={false}
          text="Você está no piso Grátis (até 10 pagadores, envio assistido). Seus dados continuam aqui — assine para voltar a crescer e ligar o QR dinâmico e o envio automático." />
      )}

      {/* US-0.4: CTA por gatilho de uso — volume de tarefas */}
      {!upgradeAck && tasks.length >= 10 && (
        <UpgradeBanner event="upgrade_cta.tasks_volume" onDismiss={() => setUpgradeAck(true)}
          text={`Suas ${tasks.length} mensagens de hoje poderiam sair sozinhas. Com o WhatsApp automático conectado, a régua envia tudo — e para na hora que o pagamento cai.`} />
      )}
      {/* US-0.4: CTA por gatilho de uso — conciliação manual. Trial e pago PODEM conectar (leva ao
          wizard); só o piso 'free' não pode (o banner de piso acima já chama para assinar). */}
      {!upgradeAck && settledOnce && tasks.length < 10 && me.tenant.status !== 'free' && (
        <UpgradeBanner event="upgrade_cta.manual_settle" onDismiss={() => setUpgradeAck(true)}
          text="Conecte sua conta Pix Asaas (leva ~2 min, 1 API key) e a baixa passa a ser automática — o recibo sai na hora, sem conferir comprovante."
          actionLabel="Conectar minha conta Pix" onAction={onGoToConnections} />
      )}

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

/**
 * US-0.4: CTA contextual de upgrade — nunca bloqueia a operação; exibição e clique são rastreados.
 * Se `onAction` é passado, o clique leva à ação real (ex.: wizard de conexão) em vez de lista de espera.
 */
function UpgradeBanner({ text, event, onDismiss, actionLabel, onAction, dismissable = true }: {
  text: string
  event: string
  onDismiss?: () => void
  actionLabel?: string
  onAction?: () => void
  dismissable?: boolean
}) {
  const [clicked, setClicked] = useState(false)

  // Rastreia a EXIBIÇÃO do CTA uma vez por sessão (funil trial→pago). Sem o guard, trocar de aba
  // remonta o TodayPage e reenviaria `.shown`, inflando as impressões.
  useEffect(() => {
    if (shownCtaEvents.has(event)) {
      return
    }
    shownCtaEvents.add(event)
    api('/track', { method: 'POST', body: JSON.stringify({ event: event + '.shown' }) }).catch(() => undefined)
  }, [event])

  async function track() {
    await api('/track', { method: 'POST', body: JSON.stringify({ event }) }).catch(() => undefined)
  }

  async function interested() {
    setClicked(true)
    await track()
  }

  async function act() {
    await track()
    onAction?.()
  }

  return (
    <div className="mt-4 rounded-xl bg-amber-50 border border-amber-200 p-4 flex items-start justify-between gap-4">
      <p className="text-sm text-amber-900">{text}</p>
      <div className="shrink-0 flex items-center gap-3">
        {onAction ? (
          <button onClick={act}
            className="rounded-lg bg-amber-600 text-white px-3 py-1.5 text-xs font-semibold hover:bg-amber-700">
            {actionLabel ?? 'Conectar'}
          </button>
        ) : clicked ? (
          <span className="text-xs font-medium text-amber-700">
            Anotado! Você será avisado no lançamento (com desconto de early adopter).
          </span>
        ) : (
          <button onClick={interested}
            className="rounded-lg bg-amber-600 text-white px-3 py-1.5 text-xs font-semibold hover:bg-amber-700">
            Quero saber mais
          </button>
        )}
        {dismissable && onDismiss && (
          <button onClick={onDismiss} className="text-amber-400 hover:text-amber-600 text-sm">✕</button>
        )}
      </div>
    </div>
  )
}

/** RN-039 + doc 08 §5.3: configurar chave com QR de teste antes da 1ª cobrança. */
function PixKeySetup({ onSaved, showAsaasHint, onConnect }: {
  onSaved: () => void
  showAsaasHint: boolean
  onConnect: () => void
}) {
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
      {showAsaasHint && (
        <p className="mt-3 text-xs text-brand-700/80">
          Ou{' '}
          <button type="button" onClick={onConnect} className="font-semibold underline">
            conecte sua conta Asaas (1 API key, ~2 min)
          </button>{' '}
          para QR dinâmico e baixa automática.
        </p>
      )}
    </form>
  )
}
