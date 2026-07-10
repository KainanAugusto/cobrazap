package br.com.cobrazap.catalog;

import br.com.cobrazap.saasbilling.PlanLimits;
import br.com.cobrazap.saasbilling.TenantSubscription;
import br.com.cobrazap.shared.AuditLog;
import br.com.cobrazap.shared.ProblemException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Importação de planilha (US-2.2, doc 07 §4): validação linha a linha →
 * simulação → confirmação → rollback em até 24h (se nada foi cobrado).
 */
@ApplicationScoped
public class ImportService {

    static final Duration ROLLBACK_WINDOW = Duration.ofHours(24);

    @Inject
    CsvImportService parser;

    @Inject
    PlanLimits limits;

    @Inject
    ObjectMapper json;

    @Transactional
    public ImportBatch simulate(UUID tenantId, UUID userId, String filename, String content) {
        var result = parser.parse(content, tenantId);
        try {
            ImportBatch batch = new ImportBatch();
            batch.id = UUID.randomUUID();
            batch.tenantId = tenantId;
            batch.filename = filename;
            batch.totalRows = result.totalRows();
            batch.validRows = result.rows().size();
            batch.errorReport = json.writeValueAsString(result.errors());
            batch.simulation = json.writeValueAsString(result.rows());
            batch.createdBy = userId;
            batch.persist();
            return batch;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Transactional
    public Map<String, Object> confirm(UUID tenantId, UUID userId, UUID batchId) {
        ImportBatch batch = required(tenantId, batchId);
        if (!batch.status.equals("simulated")) {
            throw ProblemException.conflict("import-not-confirmable", "Importação não confirmável",
                    "Este lote já foi " + ("confirmed".equals(batch.status) ? "confirmado" : "desfeito") + ".");
        }
        List<CsvImportService.Row> rows = readRows(batch);
        if (rows.isEmpty()) {
            throw ProblemException.conflict("import-empty", "Nada a importar",
                    "Nenhuma linha válida neste lote — corrija a planilha e envie de novo.");
        }

        // RN-054: limite do Grátis vale para o lote inteiro
        TenantSubscription sub = limits.subscriptionOf(tenantId);
        if (sub != null && "gratis".equals(sub.plan)
                && Payer.countActive(tenantId) + rows.size() > PlanLimits.FREE_MAX_ACTIVE_PAYERS) {
            throw new ProblemException(402, "free-plan-limit", "Limite do plano Grátis",
                    "Este lote ultrapassaria os " + PlanLimits.FREE_MAX_ACTIVE_PAYERS
                            + " pagadores do plano Grátis. Faça upgrade ou importe menos linhas.");
        }

        Map<String, Plan> planCache = new HashMap<>();
        int contracts = 0;
        for (var row : rows) {
            Payer payer = new Payer();
            payer.id = UUID.randomUUID();
            payer.tenantId = tenantId;
            payer.name = row.nome();
            payer.phoneE164 = row.whatsapp();
            payer.email = row.email();
            payer.document = row.cpf();
            payer.notes = row.observacoes();
            payer.importBatchId = batch.id;
            payer.persist();

            Plan plan = resolvePlan(tenantId, planCache, row.plano(), row.valor());

            Contract contract = new Contract();
            contract.id = UUID.randomUUID();
            contract.tenantId = tenantId;
            contract.payerId = payer.id;
            contract.planId = plan.id;
            contract.amount = row.valor();
            contract.dueDay = (short) row.diaVencimento();
            contract.startDate = row.inicio() != null ? row.inicio() : LocalDate.now();
            contract.importBatchId = batch.id;
            contract.persist();
            contracts++;
        }

        batch.status = "confirmed";
        batch.confirmedAt = Instant.now();
        AuditLog.record(tenantId, userId, "import.confirm", "import_batch", batch.id);
        return Map.of("status", "confirmed", "payers_created", rows.size(), "contracts_created", contracts);
    }

    /** Rollback ≤24h, apenas se nada do lote foi cobrado ainda (US-2.2). */
    @Transactional
    public Map<String, Object> rollback(UUID tenantId, UUID userId, UUID batchId) {
        ImportBatch batch = required(tenantId, batchId);
        if (!batch.status.equals("confirmed")) {
            throw ProblemException.conflict("import-not-rollbackable", "Rollback indisponível",
                    "Só é possível desfazer um lote confirmado.");
        }
        if (batch.confirmedAt.plus(ROLLBACK_WINDOW).isBefore(Instant.now())) {
            throw ProblemException.conflict("rollback-window-expired", "Prazo de rollback expirado",
                    "O desfazer da importação está disponível por 24h após a confirmação.");
        }
        Number charged = (Number) Contract.getEntityManager()
                .createNativeQuery("select count(*) from charge where contract_id in "
                        + "(select id from contract where import_batch_id = :batch)")
                .setParameter("batch", batch.id)
                .getSingleResult();
        if (charged.longValue() > 0) {
            throw ProblemException.conflict("import-already-charged", "Lote já gerou cobranças",
                    "Cobranças já foram geradas para este lote — cancele os contratos individualmente.");
        }

        long deletedContracts = Contract.delete("importBatchId = ?1 and tenantId = ?2", batch.id, tenantId);
        long deletedPayers = Payer.delete("importBatchId = ?1 and tenantId = ?2", batch.id, tenantId);
        batch.status = "rolled_back";
        batch.rolledBackAt = Instant.now();
        AuditLog.record(tenantId, userId, "import.rollback", "import_batch", batch.id);
        return Map.of("status", "rolled_back",
                "payers_removed", deletedPayers, "contracts_removed", deletedContracts);
    }

    public ImportBatch required(UUID tenantId, UUID batchId) {
        ImportBatch batch = ImportBatch.findByTenant(tenantId, batchId);
        if (batch == null) {
            throw new ProblemException(404, "import-not-found", "Importação não encontrada", "");
        }
        return batch;
    }

    public Map<String, Object> statusOf(ImportBatch batch) {
        List<CsvImportService.Row> rows = readRows(batch);
        var response = new java.util.LinkedHashMap<String, Object>();
        response.put("import_id", batch.id);
        response.put("status", batch.status);
        response.put("filename", batch.filename);
        response.put("total_rows", batch.totalRows);
        response.put("valid_rows", batch.validRows);
        try {
            response.put("errors", json.readValue(batch.errorReport,
                    new TypeReference<List<Map<String, Object>>>() {
                    }));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        response.put("simulation", Map.of(
                "payers_to_create", rows.size(),
                "contracts_to_create", rows.size(),
                "preview", rows.stream().limit(10).toList()));
        return response;
    }

    private List<CsvImportService.Row> readRows(ImportBatch batch) {
        try {
            return json.readValue(batch.simulation, new TypeReference<>() {
            });
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private Plan resolvePlan(UUID tenantId, Map<String, Plan> cache, String planoNome, BigDecimal valor) {
        String key = planoNome != null ? planoNome
                : "Mensalidade R$ " + valor.toPlainString().replace(".", ",");
        return cache.computeIfAbsent(key, name -> {
            Plan existing = Plan.find("tenantId = ?1 and name = ?2", tenantId, name).firstResult();
            if (existing != null) {
                return existing;
            }
            Plan plan = new Plan();
            plan.id = UUID.randomUUID();
            plan.tenantId = tenantId;
            plan.name = name;
            plan.amount = valor;
            plan.persist();
            return plan;
        });
    }
}
