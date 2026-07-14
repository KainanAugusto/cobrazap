package br.com.cobrazap.messaging;

/**
 * SPI de e-mail transacional (doc 07 §3). Usos no MVP: convite de equipe (US-1.2), relatório
 * mensal do tenant e alertas de sistema (PSP desconectado, número restrito). O fallback de
 * régua para opt-out de WhatsApp (RN-033) é v1.1.
 */
public interface EmailSender {

    /** Envia um e-mail transacional simples. Implementações não devem lançar por bounce. */
    void send(String toEmail, String subject, String bodyText);
}
