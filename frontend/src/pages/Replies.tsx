import { useCallback, useEffect, useState } from 'react'
import { ApiError, getReplies, handleReply, type Reply } from '../api'

/**
 * Fila de respostas dos pagadores (US-5.4, RN-034/035). O atendente marca cada uma:
 * "já pagou" (leva à baixa), "promessa" (data — silencia a régua) ou "outro". MVP sem IA.
 */
export default function RepliesPage() {
  const [replies, setReplies] = useState<Reply[]>([])
  const [error, setError] = useState('')

  const load = useCallback(() => {
    getReplies().then(setReplies).catch(() => setReplies([]))
  }, [])
  useEffect(load, [load])

  async function resolve(id: string, resolution: 'paid' | 'promise' | 'other') {
    setError('')
    let promiseDate: string | undefined
    if (resolution === 'promise') {
      const input = window.prompt('Data prometida (AAAA-MM-DD):')
      if (!input) return
      promiseDate = input
    }
    try {
      await handleReply(id, resolution, promiseDate)
      load()
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Não foi possível registrar.')
    }
  }

  return (
    <div className="max-w-2xl">
      <h2 className="text-lg font-semibold text-gray-800">Respostas dos pagadores</h2>
      <p className="mt-1 text-sm text-gray-500">
        Quem respondeu na conversa de cobrança aparece aqui. Marque o desfecho — "promessa" silencia
        a régua daquele pagador até a data combinada (RN-035).
      </p>
      {error && <p className="mt-3 text-sm text-red-600">{error}</p>}

      {replies.length === 0 && (
        <p className="mt-6 text-sm text-gray-500">Nenhuma resposta pendente.</p>
      )}
      <div className="mt-4 space-y-3">
        {replies.map((r) => (
          <div key={r.id} className="bg-white rounded-xl shadow-sm p-4">
            <p className="font-medium text-gray-800">
              {r.payer?.name ?? 'Pagador'}{' '}
              <span className="text-gray-400 text-sm">{r.payer?.phone_e164}</span>
            </p>
            <p className="mt-1 text-sm text-gray-700 bg-gray-50 rounded p-2">"{r.body}"</p>
            <div className="mt-3 flex gap-2">
              <button onClick={() => resolve(r.id, 'paid')}
                className="rounded-lg bg-brand-600 text-white px-3 py-1.5 text-xs font-semibold hover:bg-brand-700">
                Já pagou
              </button>
              <button onClick={() => resolve(r.id, 'promise')}
                className="rounded-lg border border-gray-300 px-3 py-1.5 text-xs font-medium hover:bg-gray-50">
                Promessa (data)
              </button>
              <button onClick={() => resolve(r.id, 'other')}
                className="rounded-lg border border-gray-300 px-3 py-1.5 text-xs font-medium hover:bg-gray-50">
                Outro
              </button>
            </div>
          </div>
        ))}
      </div>
    </div>
  )
}
