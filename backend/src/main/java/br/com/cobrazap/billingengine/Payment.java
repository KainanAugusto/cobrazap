package br.com.cobrazap.billingengine;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Pagamento registrado (doc 05). Fase 2: apenas baixa manual (RN-015); webhooks PSP na Fase 3. */
@Entity
@Table(name = "payment")
public class Payment extends PanacheEntityBase {

    @Id
    public UUID id;

    @Column(name = "tenant_id")
    public UUID tenantId;

    @Column(name = "charge_id")
    public UUID chargeId;

    public BigDecimal amount;

    public String method;

    /** endToEndId Pix — idempotência de liquidação (RN-040, chave única parcial no banco). */
    public String e2eid;

    @Column(name = "received_at")
    public Instant receivedAt = Instant.now();

    @Column(name = "registered_by")
    public UUID registeredBy;

    @Column(name = "created_at")
    public Instant createdAt = Instant.now();
}
