package br.com.cobrazap.dunning;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

/** Régua de cobrança do tenant (RN-030). */
@Entity
@Table(name = "dunning_policy")
public class DunningPolicy extends PanacheEntityBase {

    @Id
    public UUID id;

    @Column(name = "tenant_id")
    public UUID tenantId;

    public String name = "Padrão";

    @Column(name = "is_default")
    public boolean isDefault = true;

    public static DunningPolicy defaultOf(UUID tenantId) {
        return find("tenantId = ?1 and isDefault = true", tenantId).firstResult();
    }
}
