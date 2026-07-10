package br.com.cobrazap.dunning;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.List;
import java.util.UUID;

/** Passo da régua (RN-030): offset em dias do vencimento (negativo = antes). */
@Entity
@Table(name = "dunning_step")
public class DunningStep extends PanacheEntityBase {

    @Id
    public UUID id;

    @Column(name = "policy_id")
    public UUID policyId;

    @Column(name = "offset_days")
    public int offsetDays;

    @Column(name = "template_key")
    public String templateKey;

    public boolean enabled = true;

    public static List<DunningStep> enabledOf(UUID policyId) {
        return list("policyId = ?1 and enabled = true order by offsetDays", policyId);
    }
}
