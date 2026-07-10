package br.com.cobrazap.tenancy;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** O negócio cliente do CobraZap (academia, escolinha etc.) — doc 05. */
@Entity
@Table(name = "tenant")
public class Tenant extends PanacheEntityBase {

    @Id
    public UUID id;

    public String name;

    @Column(name = "legal_name")
    public String legalName;

    public String document;

    public String segment;

    public String timezone = "America/Sao_Paulo";

    public String status = "trial";

    /** RN-037: assisted (plano Grátis) | automatic (pagos). */
    @Column(name = "send_channel")
    public String sendChannel = "assisted";

    /** RN-039: chave Pix p/ BR Code estático no plano Grátis. */
    @Column(name = "pix_static_key")
    public String pixStaticKey;

    @Column(name = "trial_ends_at")
    public Instant trialEndsAt;

    @Column(name = "created_at")
    public Instant createdAt = Instant.now();

    @Column(name = "updated_at")
    public Instant updatedAt = Instant.now();
}
