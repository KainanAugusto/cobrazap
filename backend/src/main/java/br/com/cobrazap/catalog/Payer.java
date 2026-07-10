package br.com.cobrazap.catalog;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import io.quarkus.panache.common.Page;
import io.quarkus.panache.common.Sort;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Aluno/cliente final do tenant (doc 05). Exclusão é soft (deleted_at). */
@Entity
@Table(name = "payer")
public class Payer extends PanacheEntityBase {

    @Id
    public UUID id;

    @Column(name = "tenant_id")
    public UUID tenantId;

    public String name;

    @Column(name = "phone_e164")
    public String phoneE164;

    public String email;

    public String document;

    public String notes;

    @Column(name = "wa_opt_out")
    public boolean waOptOut;

    @Column(name = "wa_opt_out_at")
    public Instant waOptOutAt;

    @Column(name = "wa_invalid")
    public boolean waInvalid;

    @Column(name = "credit_balance")
    public BigDecimal creditBalance = BigDecimal.ZERO;

    @Column(name = "import_batch_id")
    public UUID importBatchId;

    @Column(name = "created_at")
    public Instant createdAt = Instant.now();

    @Column(name = "deleted_at")
    public Instant deletedAt;

    public static Payer findActive(UUID tenantId, UUID id) {
        return find("tenantId = ?1 and id = ?2 and deletedAt is null", tenantId, id).firstResult();
    }

    public static Payer findByPhone(UUID tenantId, String phoneE164) {
        return find("tenantId = ?1 and phoneE164 = ?2 and deletedAt is null", tenantId, phoneE164).firstResult();
    }

    public static long countActive(UUID tenantId) {
        return count("tenantId = ?1 and deletedAt is null", tenantId);
    }

    public static List<Payer> search(UUID tenantId, String q, int pageIndex, int limit) {
        var sort = Sort.by("name");
        if (q == null || q.isBlank()) {
            return find("tenantId = ?1 and deletedAt is null", sort, tenantId)
                    .page(Page.of(pageIndex, limit)).list();
        }
        return find("tenantId = ?1 and deletedAt is null and (lower(name) like ?2 or phoneE164 like ?3)",
                sort, tenantId, "%" + q.toLowerCase() + "%", "%" + q.replaceAll("\\D", "") + "%")
                .page(Page.of(pageIndex, limit)).list();
    }
}
