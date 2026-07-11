package br.com.cobrazap.messaging;

import java.util.List;

/**
 * SPI de envio automático de WhatsApp (doc 07 §2). No MVP a única implementação é a
 * Meta Cloud API oficial ({@link MetaCloudSender}); Evolution fica para dev. Toda mensagem
 * de cobrança é iniciada pela empresa → exige template aprovado (categoria utility).
 */
public interface WhatsappSender {

    /** Identificador do provider ('meta_cloud'). */
    String providerId();

    /** Testa as credenciais (consulta o número no Graph) — usado no connect e no health. */
    void healthCheck(WhatsappCredentials credentials);

    /** Envia um template aprovado com os parâmetros do corpo ({{1}},{{2}},…) na ordem. */
    SendResult sendTemplate(WhatsappCredentials credentials, String toE164,
                            String templateName, List<String> bodyParams);

    /** Credenciais da conexão do tenant (cifradas em repouso, doc 08 §3). */
    record WhatsappCredentials(String accessToken, String wabaId, String phoneNumberId) {
    }

    /** {@code waMessageId} = id da mensagem no WhatsApp (casa com os webhooks de status). */
    record SendResult(String waMessageId) {
    }
}
