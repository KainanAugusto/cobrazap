/** Landing pública (doc 11 §7): promessa + como funciona + preços + CTA "comece grátis". */
export default function LandingPage({ onStart, onLogin }: { onStart: () => void; onLogin: () => void }) {
  return (
    <div className="min-h-screen bg-white">
      <header className="border-b">
        <div className="max-w-5xl mx-auto px-4 py-4 flex items-center justify-between">
          <div>
            <span className="text-2xl font-bold text-brand-600">Cobra</span>
            <span className="text-2xl font-bold text-gray-800">Zap</span>
          </div>
          <div className="flex items-center gap-3">
            <button onClick={onLogin} className="text-sm font-medium text-gray-600 hover:text-gray-900">
              Entrar
            </button>
            <button onClick={onStart}
              className="rounded-lg bg-brand-600 text-white px-4 py-2 text-sm font-semibold hover:bg-brand-700">
              Comece grátis
            </button>
          </div>
        </div>
      </header>

      {/* Hero */}
      <section className="max-w-5xl mx-auto px-4 pt-16 pb-12 text-center">
        <h1 className="text-4xl sm:text-5xl font-extrabold text-gray-900 leading-tight">
          Pare de correr atrás<br className="hidden sm:block" />
          <span className="text-brand-600">de quem deve.</span>
        </h1>
        <p className="mt-5 text-lg text-gray-600 max-w-2xl mx-auto">
          Para todo negócio que recebe <strong>mensalidade, parcela ou contribuição</strong> — academia,
          escola, clínica, curso, estúdio, condomínio e muito mais. Importe sua planilha e cada cobrança
          sai pelo WhatsApp em <strong>2 cliques</strong>: mensagem educada, valor atualizado e Pix
          copia-e-cola prontos. Você para de lembrar, para de constranger e recebe mais.
          <strong> 14 dias com tudo liberado</strong>, sem cartão — e um piso grátis permanente depois.
        </p>
        <button onClick={onStart}
          className="mt-8 rounded-xl bg-brand-600 text-white px-8 py-4 text-lg font-bold hover:bg-brand-700 shadow-lg">
          Começar grátis em 10 minutos
        </button>
        <p className="mt-3 text-xs text-gray-400">
          14 dias com tudo liberado, sem cartão. Depois, piso Grátis permanente (até 10 pagadores,
          envio assistido) — você nunca perde seus dados.
        </p>
      </section>

      {/* Como funciona */}
      <section className="bg-gray-50 py-14">
        <div className="max-w-5xl mx-auto px-4">
          <h2 className="text-2xl font-bold text-gray-900 text-center">Como funciona</h2>
          <div className="mt-8 grid grid-cols-1 sm:grid-cols-3 gap-6">
            {[
              ['1. Importe sua planilha', 'Clientes, valores e vencimentos entram em minutos — com simulação antes de confirmar e desfazer em até 24h.'],
              ['2. Abra a lista do dia', 'Todo dia o CobraZap prepara quem precisa de lembrete, cobrança ou insistência educada — com a mensagem pronta e o Pix no valor exato (multa e juros calculados).'],
              ['3. Envie em 2 cliques', 'O botão abre o SEU WhatsApp com tudo preenchido. Pagou? Baixa em 1 clique e as próximas mensagens daquele cliente somem sozinhas.'],
            ].map(([title, body]) => (
              <div key={title} className="bg-white rounded-xl shadow-sm p-6">
                <h3 className="font-semibold text-gray-800">{title}</h3>
                <p className="mt-2 text-sm text-gray-600">{body}</p>
              </div>
            ))}
          </div>
        </div>
      </section>

      {/* Preços (doc 10 §2) */}
      <section className="py-14">
        <div className="max-w-5xl mx-auto px-4">
          <h2 className="text-2xl font-bold text-gray-900 text-center">Preço fixo. Sem % do que você recebe.</h2>
          <p className="mt-2 text-center text-sm text-gray-500">
            Todo cadastro começa no <strong>trial de 14 dias com tudo liberado</strong>, sem cartão.
          </p>
          <div className="mt-6 grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
            <PriceCard name="Piso Grátis" price="R$ 0" highlight={false} onStart={onStart}
              features={['Até 10 pagadores ativos', 'Até 50 cobranças/mês', 'Envio assistido (2 cliques)', 'Pix estático (baixa manual)', 'Painel "hoje"']} cta="Começar agora" />
            <PriceCard name="Essencial" price="R$ 97" highlight={false} onStart={onStart}
              features={['150 cobranças/mês', 'Pagadores ilimitados', 'Assistido + automático opcional', 'Pix Asaas: QR dinâmico + baixa auto', '2 usuários']} cta="Em breve" soon />
            <PriceCard name="Profissional" price="R$ 197" highlight onStart={onStart}
              features={['400 cobranças/mês', 'Tudo do Essencial', 'Régua personalizável', 'Relatórios completos', '5 usuários']} cta="Em breve" soon />
            <PriceCard name="Business" price="R$ 397" highlight={false} onStart={onStart}
              features={['1.200 cobranças/mês', 'Tudo do Profissional', 'Multiunidade', 'SLA de suporte', 'Usuários ilimitados']} cta="Em breve" soon />
          </div>
          <p className="mt-4 text-center text-xs text-gray-400">
            Envio automático e Pix (Asaas) são opcionais mesmo nos planos pagos — conecte em ~2 min
            com 1 API key quando quiser. Planos pagos em lançamento; quem está no trial/piso é avisado primeiro (e com desconto).
          </p>
        </div>
      </section>

      {/* Prova/dor */}
      <section className="bg-brand-600 py-12">
        <div className="max-w-3xl mx-auto px-4 text-center text-white">
          <p className="text-xl font-semibold">
            Um negócio com 300 clientes e 20% de atraso deixa parados R$ 7.000+ todo mês —
            e horas da semana perseguindo cada um.
          </p>
          <p className="mt-2 text-brand-50">
            Cobrar com método — lembrete antes, cobrança no dia, insistência educada depois — recupera
            boa parte disso já no primeiro ciclo e devolve seu tempo. Sem constrangimento e sem virar cobrador.
          </p>
          <button onClick={onStart}
            className="mt-6 rounded-xl bg-white text-brand-700 px-8 py-3 font-bold hover:bg-brand-50">
            Testar de graça
          </button>
        </div>
      </section>

      <footer className="py-8 text-center text-xs text-gray-400">
        CobraZap — automação de cobrança recorrente no WhatsApp · O dinheiro cai direto na SUA conta; nunca tocamos nele.
      </footer>
    </div>
  )
}

function PriceCard({ name, price, features, highlight, cta, soon, onStart }: {
  name: string
  price: string
  features: string[]
  highlight: boolean
  cta: string
  soon?: boolean
  onStart: () => void
}) {
  return (
    <div className={`rounded-xl p-6 flex flex-col ${highlight ? 'border-2 border-brand-600 shadow-lg' : 'border border-gray-200'}`}>
      <h3 className="font-semibold text-gray-800">{name} {highlight && <span className="text-brand-600">⭐</span>}</h3>
      <p className="mt-2 text-3xl font-extrabold text-gray-900">{price}<span className="text-sm font-normal text-gray-400">/mês</span></p>
      <ul className="mt-4 space-y-2 text-sm text-gray-600 flex-1">
        {features.map((f) => <li key={f}>✓ {f}</li>)}
      </ul>
      <button onClick={soon ? undefined : onStart} disabled={soon}
        className={`mt-5 rounded-lg py-2 text-sm font-semibold ${soon
          ? 'bg-gray-100 text-gray-400 cursor-default'
          : 'bg-brand-600 text-white hover:bg-brand-700'}`}>
        {cta}
      </button>
    </div>
  )
}
