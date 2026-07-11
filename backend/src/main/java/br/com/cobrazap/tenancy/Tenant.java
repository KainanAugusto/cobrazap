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

    /**
     * Termo da cobrança recorrente deste tenant (mensalidade/contribuição/taxa/parcela) — alimenta
     * os templates via {@code {{cobranca}}}. Produto é horizontal; só a palavra muda por segmento.
     */
    @Column(name = "billing_term")
    public String billingTerm = "mensalidade";

    public String timezone = "America/Sao_Paulo";

    /** 'trial' até expirar (RN-052); 'free' = piso Grátis permanente pós-trial (RN-054). */
    public String status = "trial";

    /** RN-037: assisted (default universal) | automatic (opt-in via Cloud API). */
    @Column(name = "send_channel")
    public String sendChannel = "assisted";

    /** RN-039: chave Pix p/ BR Code estático (trial/piso Grátis). */
    @Column(name = "pix_static_key")
    public String pixStaticKey;

    /** RN-052: preenchido no cadastro = now() + 14 dias. */
    @Column(name = "trial_ends_at")
    public Instant trialEndsAt;

    /** 1ª assinatura paga (conversão trial→pago; NULL enquanto trial/piso). */
    @Column(name = "first_paid_at")
    public Instant firstPaidAt;

    @Column(name = "created_at")
    public Instant createdAt = Instant.now();

    @Column(name = "updated_at")
    public Instant updatedAt = Instant.now();

    public boolean isTrial() {
        return "trial".equals(status);
    }

    /** Piso Grátis permanente (RN-054). */
    public boolean isFreeFloor() {
        return "free".equals(status);
    }

    /**
     * Dias restantes do trial (0 se expirado/ausente) — exposto no /me (doc 06 §1).
     * Arredonda o dia parcial para CIMA: logo após o cadastro mostra 14 (não 13), e o
     * último dia ainda ativo mostra 1 (não 0) — a contagem regressiva é humana.
     */
    public long trialDaysLeft() {
        if (!isTrial() || trialEndsAt == null) {
            return 0;
        }
        long seconds = java.time.Duration.between(Instant.now(), trialEndsAt).getSeconds();
        if (seconds <= 0) {
            return 0;
        }
        return (seconds + 86_399) / 86_400; // ceil para dias
    }
}
