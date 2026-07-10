package br.com.cobrazap.shared;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** Trilha de ações sensíveis de usuário (doc 08 §4). */
@Entity
@Table(name = "audit_log")
public class AuditLog extends PanacheEntityBase {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @Column(name = "tenant_id")
    public UUID tenantId;

    @Column(name = "user_id")
    public UUID userId;

    public String action;

    public String entity;

    @Column(name = "entity_id")
    public UUID entityId;

    @Column(name = "created_at")
    public Instant createdAt = Instant.now();

    public static void record(UUID tenantId, UUID userId, String action, String entity, UUID entityId) {
        AuditLog log = new AuditLog();
        log.tenantId = tenantId;
        log.userId = userId;
        log.action = action;
        log.entity = entity;
        log.entityId = entityId;
        log.persist();
    }
}
