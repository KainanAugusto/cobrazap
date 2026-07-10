package br.com.cobrazap.billingengine;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** Trilha completa de cada cobrança (RN-014): toda transição registrada com origem. */
@Entity
@Table(name = "charge_event")
public class ChargeEvent extends PanacheEntityBase {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @Column(name = "tenant_id")
    public UUID tenantId;

    @Column(name = "charge_id")
    public UUID chargeId;

    public String event;

    public String actor = "system";

    @Column(name = "created_at")
    public Instant createdAt = Instant.now();

    public static void record(Charge charge, String event, String actor) {
        ChargeEvent e = new ChargeEvent();
        e.tenantId = charge.tenantId;
        e.chargeId = charge.id;
        e.event = event;
        e.actor = actor;
        e.persist();
    }
}
