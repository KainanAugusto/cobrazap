package br.com.cobrazap.catalog;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/** Lote de importação de planilha (US-2.2): simulated → confirmed | rolled_back. */
@Entity
@Table(name = "import_batch")
public class ImportBatch extends PanacheEntityBase {

    @Id
    public UUID id;

    @Column(name = "tenant_id")
    public UUID tenantId;

    public String filename;

    public String status = "simulated";

    @Column(name = "total_rows")
    public int totalRows;

    @Column(name = "valid_rows")
    public int validRows;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "error_report")
    public String errorReport = "[]";

    @JdbcTypeCode(SqlTypes.JSON)
    public String simulation = "{}";

    @Column(name = "created_by")
    public UUID createdBy;

    @Column(name = "created_at")
    public Instant createdAt = Instant.now();

    @Column(name = "confirmed_at")
    public Instant confirmedAt;

    @Column(name = "rolled_back_at")
    public Instant rolledBackAt;

    public static ImportBatch findByTenant(UUID tenantId, UUID id) {
        return find("tenantId = ?1 and id = ?2", tenantId, id).firstResult();
    }
}
