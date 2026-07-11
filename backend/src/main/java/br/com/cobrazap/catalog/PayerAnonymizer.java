package br.com.cobrazap.catalog;

import br.com.cobrazap.shared.ProblemException;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;

import java.time.Instant;
import java.util.UUID;

/**
 * Anonimização de pagador (LGPD — doc 08 §2, "payer-anonymize"). Exclusão com conflito de
 * retenção: o histórico financeiro é obrigação legal/contratual, então NÃO se apaga a cobrança/
 * pagamento — anonimiza-se o titular (nome → "Titular removido"; telefone/CPF/e-mail/observações
 * apagados; conteúdo das mensagens apagado), mantendo os fatos financeiros (valores/datas).
 */
@ApplicationScoped
public class PayerAnonymizer {

    static final String REMOVED_NAME = "Titular removido";
    static final String REMOVED_PHONE = "removido"; // phone_e164 é NOT NULL — placeholder não-PII

    @Transactional
    public void anonymize(UUID tenantId, UUID payerId) {
        Payer payer = Payer.find("tenantId = ?1 and id = ?2", tenantId, payerId).firstResult();
        if (payer == null) {
            throw new ProblemException(404, "payer-not-found", "Pagador não encontrado", "");
        }
        payer.name = REMOVED_NAME;
        payer.phoneE164 = REMOVED_PHONE;
        payer.document = null;
        payer.email = null;
        payer.notes = null;
        payer.waOptOut = true; // nunca mais mensagear um titular removido
        payer.waOptOutAt = Instant.now();
        if (payer.deletedAt == null) {
            payer.deletedAt = Instant.now();
        }

        EntityManager em = Payer.getEntityManager();
        // Apaga o CONTEÚDO das mensagens (mantém o fato de que houve contato, sem PII/texto)
        em.createNativeQuery("update message_log set body_preview = null "
                        + "where tenant_id = :t and payer_id = :p")
                .setParameter("t", tenantId).setParameter("p", payerId).executeUpdate();
        em.createNativeQuery("update message_outbox set payload = '{}'::jsonb "
                        + "where tenant_id = :t and payer_id = :p")
                .setParameter("t", tenantId).setParameter("p", payerId).executeUpdate();
        em.createNativeQuery("update payer_reply set body = '[removido]' "
                        + "where tenant_id = :t and payer_id = :p")
                .setParameter("t", tenantId).setParameter("p", payerId).executeUpdate();
        // Cobranças e pagamentos permanecem intactos (fatos financeiros — retenção legal ~5 anos).
    }
}
