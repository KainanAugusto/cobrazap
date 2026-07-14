import { useCallback, useEffect, useState } from 'react'
import { ApiError, getBillingPlans, getBillingUsage, subscribe, type BillingUsage, type PlanOption } from '../api'

const PLAN_LABEL: Record<string, string> = {
  gratis: 'Piso Grátis',
  essencial: 'Essencial',
  profissional: 'Profissional ⭐',
  business: 'Business',
}

/**
 * Assinatura do SaaS (doc 10, RN-050/052). Owner-only (RN-060). Mostra plano/consumo do mês
 * (excedente da RN-050 nunca bloqueia; aviso a 80%) e permite assinar/trocar/baixar de plano.
 * A cobrança financeira em si é externa/manual no beta (doc 10 §6).
 */
export default function BillingPage({ onChanged }: { onChanged?: () => void }) {
  const [usage, setUsage] = useState<BillingUsage | null>(null)
  const [plans, setPlans] = useState<PlanOption[]>([])
  const [busy, setBusy] = useState('')
  const [error, setError] = useState('')

  const load = useCallback(() => {
    getBillingUsage().then(setUsage).catch(() => setUsage(null))
    getBillingPlans().then(setPlans).catch(() => setPlans([]))
  }, [])
  useEffect(load, [load])

  async function choose(plan: string) {
    setBusy(plan)
    setError('')
    try {
      await subscribe(plan)
      load()
      onChanged?.()
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Não foi possível trocar o plano.')
    } finally {
      setBusy('')
    }
  }

  if (!usage) return <p className="text-sm text-gray-400">Carregando…</p>

  const current = usage.plan
  const pct = usage.charge_quota > 0 ? Math.min(100, Math.round((usage.charges_used / usage.charge_quota) * 100)) : 0

  return (
    <div className="max-w-3xl">
      <h2 className="text-lg font-semibold text-gray-800">Assinatura</h2>
      <p className="mt-1 text-sm text-gray-500">
        Seu plano no CobraZap e o consumo do mês. Excedente nunca bloqueia suas cobranças — é faturado
        no mês seguinte (RN-050).
      </p>

      {/* Estado atual */}
      <div className="mt-4 rounded-xl border border-gray-200 bg-white p-5">
        <div className="flex items-center justify-between">
          <div>
            <p className="text-sm text-gray-500">Plano atual</p>
            <p className="text-xl font-bold text-gray-900">{PLAN_LABEL[current] ?? current}</p>
          </div>
          <div className="text-right">
            <p className="text-sm text-gray-500">Status</p>
            <p className="font-medium text-gray-800">
              {usage.status === 'trial' ? `Trial · ${usage.trial_days_left} dias` : usage.status}
            </p>
          </div>
        </div>

        {usage.charge_quota > 0 ? (
          <div className="mt-4">
            <div className="flex justify-between text-xs text-gray-500">
              <span>Cobranças emitidas este mês</span>
              <span>{usage.charges_used} / {usage.charge_quota}</span>
            </div>
            <div className="mt-1 h-2 rounded-full bg-gray-100 overflow-hidden">
              <div className={`h-full ${usage.near_limit ? 'bg-amber-500' : 'bg-brand-500'}`}
                style={{ width: `${pct}%` }} />
            </div>
            {usage.near_limit && usage.overage === 0 && (
              <p className="mt-2 text-sm text-amber-700">
                Você já usou {pct}% da franquia do mês. Ao passar, o excedente é cobrado por cobrança
                (sem parar de emitir).
              </p>
            )}
            {usage.overage > 0 && (
              <p className="mt-2 text-sm text-amber-700">
                Excedente: <strong>{usage.overage}</strong> cobranças além da franquia ·
                <strong> R$ {usage.overage_cost.replace('.', ',')}</strong> (faturado no mês seguinte).
              </p>
            )}
          </div>
        ) : (
          <p className="mt-4 text-sm text-gray-500">
            {usage.status === 'trial'
              ? 'Trial com tudo liberado. Assine um plano para continuar após o período.'
              : 'Piso Grátis: até 10 pagadores e envio assistido. Assine para crescer.'}
          </p>
        )}
      </div>

      {error && <p className="mt-3 text-sm text-red-600">{error}</p>}

      {/* Planos */}
      <div className="mt-6 grid grid-cols-1 sm:grid-cols-3 gap-4">
        {plans.map((p) => {
          const isCurrent = p.plan === current
          return (
            <div key={p.plan} className={`rounded-xl p-5 flex flex-col border ${
              isCurrent ? 'border-2 border-brand-600' : 'border-gray-200'}`}>
              <h3 className="font-semibold text-gray-800">{PLAN_LABEL[p.plan] ?? p.plan}</h3>
              <p className="mt-1 text-2xl font-extrabold text-gray-900">
                R$ {p.monthly_price.replace('.', ',')}
                <span className="text-sm font-normal text-gray-400">/mês</span>
              </p>
              <ul className="mt-3 space-y-1 text-sm text-gray-600 flex-1">
                <li>✓ {p.charge_quota} cobranças/mês</li>
                <li>✓ Pagadores ilimitados</li>
                <li>✓ Assistido + automático opcional</li>
                <li>✓ Excedente R$ {p.overage_price.replace('.', ',')}/cobrança</li>
              </ul>
              <button onClick={() => choose(p.plan)} disabled={isCurrent || busy !== ''}
                className={`mt-4 rounded-lg py-2 text-sm font-semibold ${isCurrent
                  ? 'bg-gray-100 text-gray-400 cursor-default'
                  : 'bg-brand-600 text-white hover:bg-brand-700 disabled:opacity-50'}`}>
                {isCurrent ? 'Plano atual' : busy === p.plan ? 'Ativando…' : 'Assinar'}
              </button>
            </div>
          )
        })}
      </div>

      {current !== 'gratis' && (
        <p className="mt-4 text-xs text-gray-400">
          Precisa reduzir?{' '}
          <button onClick={() => choose('gratis')} disabled={busy !== ''}
            className="underline hover:text-gray-600">
            Voltar ao Piso Grátis
          </button>{' '}
          (até 10 pagadores, envio assistido).
        </p>
      )}
      <p className="mt-4 text-xs text-gray-400">
        No período beta, a cobrança da assinatura é combinada direto com você (Pix) — a ativação
        acima registra seu plano.
      </p>
    </div>
  )
}
