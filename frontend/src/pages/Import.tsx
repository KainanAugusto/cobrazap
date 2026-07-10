import { useState } from 'react'
import { ApiError, getTokens } from '../api'

type ImportStatus = {
  import_id: string
  status: string
  filename: string
  total_rows: number
  valid_rows: number
  errors: { line: number; field: string; message: string }[]
  simulation: {
    payers_to_create: number
    contracts_to_create: number
    preview: { nome: string; whatsapp: string; valor: number; diaVencimento: number }[]
  }
}

export default function ImportPage({ onDone }: { onDone: () => void }) {
  const [result, setResult] = useState<ImportStatus | null>(null)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const [confirmed, setConfirmed] = useState<{ payers: number; contracts: number } | null>(null)

  async function upload(file: File) {
    setBusy(true)
    setError('')
    setConfirmed(null)
    try {
      const form = new FormData()
      form.append('file', file)
      const tokens = getTokens()
      const res = await fetch('/api/v1/payers/import', {
        method: 'POST',
        headers: tokens ? { Authorization: `Bearer ${tokens.access_token}` } : {},
        body: form,
      })
      if (!res.ok) {
        const body = await res.json().catch(() => ({}))
        throw new ApiError(res.status, body.detail || body.title || `Erro ${res.status}`)
      }
      setResult((await res.json()) as ImportStatus)
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Falha no upload. Tente novamente.')
    } finally {
      setBusy(false)
    }
  }

  async function confirm() {
    if (!result) return
    setBusy(true)
    setError('')
    try {
      const tokens = getTokens()
      const res = await fetch(`/api/v1/imports/${result.import_id}/confirm`, {
        method: 'POST',
        headers: tokens ? { Authorization: `Bearer ${tokens.access_token}` } : {},
      })
      const body = await res.json().catch(() => ({}))
      if (!res.ok) throw new ApiError(res.status, body.detail || body.title || `Erro ${res.status}`)
      setConfirmed({ payers: body.payers_created, contracts: body.contracts_created })
      setResult(null)
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Falha ao confirmar.')
    } finally {
      setBusy(false)
    }
  }

  return (
    <div>
      <h2 className="text-lg font-semibold text-gray-800">Importar planilha</h2>
      <p className="mt-1 text-sm text-gray-500">
        CSV ou XLSX com as colunas: <code>nome, whatsapp, valor, dia_vencimento</code> (obrigatórias) e{' '}
        <code>plano, cpf, email, inicio, observacoes</code> (opcionais). Nada é criado antes de você
        confirmar a simulação — e dá para desfazer em até 24h.
      </p>

      <div className="mt-4 bg-white rounded-xl shadow-sm p-6">
        <input type="file" accept=".csv,.xlsx" disabled={busy}
          onChange={(e) => e.target.files?.[0] && upload(e.target.files[0])}
          className="text-sm text-gray-600 file:mr-3 file:rounded-lg file:border-0 file:bg-brand-600 file:px-4 file:py-2 file:text-white file:text-sm file:font-semibold hover:file:bg-brand-700" />
        {busy && <p className="mt-3 text-sm text-gray-500">Processando…</p>}
        {error && <p className="mt-3 text-sm text-red-600">{error}</p>}
        {confirmed && (
          <div className="mt-3 rounded-lg bg-brand-50 p-4 text-sm text-brand-700">
            Importação concluída: {confirmed.payers} pagadores e {confirmed.contracts} contratos criados.{' '}
            <button className="font-semibold underline" onClick={onDone}>Ver pagadores</button>
          </div>
        )}
      </div>

      {result && (
        <div className="mt-4 bg-white rounded-xl shadow-sm p-6">
          <div className="flex items-center justify-between">
            <div className="text-sm text-gray-700">
              <strong>{result.filename}</strong>: {result.total_rows} linhas ·{' '}
              <span className="text-brand-700 font-medium">{result.valid_rows} válidas</span>
              {result.errors.length > 0 && (
                <span className="text-red-600"> · {result.errors.length} erros</span>
              )}
            </div>
            <button onClick={confirm} disabled={busy || result.valid_rows === 0}
              className="rounded-lg bg-brand-600 text-white px-4 py-2 text-sm font-semibold hover:bg-brand-700 disabled:opacity-50">
              Confirmar: criar {result.simulation.payers_to_create} pagadores e{' '}
              {result.simulation.contracts_to_create} contratos
            </button>
          </div>

          {result.errors.length > 0 && (
            <div className="mt-4">
              <h3 className="text-sm font-medium text-red-700">Linhas com erro (não serão importadas)</h3>
              <ul className="mt-1 text-sm text-gray-600 space-y-0.5 max-h-40 overflow-auto">
                {result.errors.map((e, i) => (
                  <li key={i}>Linha {e.line} · {e.field}: {e.message}</li>
                ))}
              </ul>
            </div>
          )}

          {result.simulation.preview.length > 0 && (
            <div className="mt-4">
              <h3 className="text-sm font-medium text-gray-700">Prévia (até 10)</h3>
              <table className="mt-1 w-full text-sm">
                <thead className="text-left text-gray-500">
                  <tr>
                    <th className="py-1 font-medium">Nome</th>
                    <th className="py-1 font-medium">WhatsApp</th>
                    <th className="py-1 font-medium">Valor</th>
                    <th className="py-1 font-medium">Vencimento</th>
                  </tr>
                </thead>
                <tbody>
                  {result.simulation.preview.map((r, i) => (
                    <tr key={i} className="border-t">
                      <td className="py-1">{r.nome}</td>
                      <td className="py-1 text-gray-600">{r.whatsapp}</td>
                      <td className="py-1">R$ {Number(r.valor).toFixed(2).replace('.', ',')}</td>
                      <td className="py-1">dia {r.diaVencimento}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </div>
      )}
    </div>
  )
}
