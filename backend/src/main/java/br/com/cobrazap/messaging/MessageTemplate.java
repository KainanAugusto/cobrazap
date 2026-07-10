package br.com.cobrazap.messaging;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

/** Texto de mensagem por chave (doc 05). No canal assistido não há aprovação Meta — status 'approved'. */
@Entity
@Table(name = "message_template")
public class MessageTemplate extends PanacheEntityBase {

    @Id
    public UUID id;

    @Column(name = "tenant_id")
    public UUID tenantId;

    @Column(name = "key")
    public String key;

    public String channel = "whatsapp";

    public String body;

    public String status = "approved";

    public static MessageTemplate of(UUID tenantId, String key) {
        return find("tenantId = ?1 and key = ?2 and channel = 'whatsapp'", tenantId, key).firstResult();
    }
}
