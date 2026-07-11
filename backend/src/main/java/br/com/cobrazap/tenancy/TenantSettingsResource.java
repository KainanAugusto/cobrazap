package br.com.cobrazap.tenancy;

import br.com.cobrazap.pix.StaticBrCode;
import br.com.cobrazap.shared.AuditLog;
import br.com.cobrazap.shared.ProblemException;
import br.com.cobrazap.shared.TenantContext;
import io.quarkus.security.Authenticated;
import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.validation.Valid;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import java.math.BigDecimal;
import java.util.Map;
import java.util.regex.Pattern;

/** Configurações do tenant (doc 06 §1) — inclui a chave Pix do plano Grátis (RN-039, doc 08 §5.3). */
@Path("/api/v1/tenant/settings")
@Authenticated
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class TenantSettingsResource {

    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
    private static final Pattern PHONE = Pattern.compile("^\\+[1-9]\\d{9,14}$");
    private static final Pattern EVP = Pattern.compile(
            "^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$");

    @Inject
    TenantContext ctx;

    public record SettingsRequest(String name, String segment, String timezone, String pixStaticKey,
                                  String sendChannel, String billingTerm) {
    }

    @GET
    public Map<String, Object> get() {
        Tenant tenant = Tenant.findById(ctx.tenantId());
        return toJson(tenant);
    }

    @PUT
    @RolesAllowed({"owner", "manager"})
    @Transactional
    public Map<String, Object> update(@Valid SettingsRequest req) {
        Tenant tenant = Tenant.findById(ctx.tenantId());
        if (req.name() != null && !req.name().isBlank()) {
            tenant.name = req.name().trim();
        }
        if (req.segment() != null && !req.segment().isBlank()) {
            tenant.segment = req.segment();
        }
        if (req.timezone() != null && !req.timezone().isBlank()) {
            try {
                java.time.ZoneId.of(req.timezone());
            } catch (Exception e) {
                throw new ProblemException(422, "invalid-timezone", "Timezone inválido", req.timezone());
            }
            tenant.timezone = req.timezone();
        }
        if (req.pixStaticKey() != null) {
            String key = normalizePixKey(req.pixStaticKey());
            if (!key.equals(tenant.pixStaticKey)) {
                tenant.pixStaticKey = key;
                // Chave errada = dinheiro indo para terceiro → sempre auditado (doc 08 §5.3)
                AuditLog.record(ctx.tenantId(), ctx.userId(), "tenant.pix_key_change", "tenant", tenant.id);
            }
        }
        if (req.billingTerm() != null && !req.billingTerm().isBlank()) {
            String term = req.billingTerm().trim().toLowerCase();
            if (term.length() > 20) {
                throw new ProblemException(422, "invalid-billing-term", "Termo inválido",
                        "O termo da cobrança deve ser curto (ex.: mensalidade, contribuição, taxa).");
            }
            tenant.billingTerm = term;
        }
        if (req.sendChannel() != null && !req.sendChannel().isBlank()) {
            applyChannel(tenant, req.sendChannel().trim());
        }
        return toJson(tenant);
    }

    /** RN-037/038: opt-in do envio automático — exige Cloud API conectada e plano pago (nunca no piso). */
    private void applyChannel(Tenant tenant, String channel) {
        if (!channel.equals("assisted") && !channel.equals("automatic")) {
            throw new ProblemException(422, "invalid-channel", "Canal inválido",
                    "Use 'assisted' ou 'automatic'.");
        }
        if (channel.equals(tenant.sendChannel)) {
            return;
        }
        if (channel.equals("automatic")) {
            if (tenant.isFreeFloor()) {
                throw new ProblemException(402, "trial-expired", "Recurso do plano pago",
                        "O envio automático exige um plano pago; no piso Grátis a régua é assistida (RN-054).");
            }
            var conn = br.com.cobrazap.messaging.WhatsappConnection.connectedOf(ctx.tenantId());
            if (conn == null) {
                throw new ProblemException(409, "whatsapp-not-connected", "WhatsApp não conectado",
                        "Conecte a Cloud API antes de ligar o envio automático (doc 07 §2).");
            }
        }
        tenant.sendChannel = channel; // RN-038: histórico e régua preservados na migração de canal
        AuditLog.record(ctx.tenantId(), ctx.userId(), "tenant.channel_change", "tenant", tenant.id);
    }

    /** RN-039: validação de formato (CPF/CNPJ/e-mail/telefone/EVP) antes de aceitar a chave. */
    static String normalizePixKey(String raw) {
        String key = raw.trim();
        if (key.isEmpty()) {
            throw new ProblemException(422, "invalid-pix-key", "Chave Pix inválida", "Chave vazia.");
        }
        String digits = key.replaceAll("\\D", "");
        if (EMAIL.matcher(key).matches() || EVP.matcher(key.toLowerCase()).matches()
                || PHONE.matcher(key).matches()) {
            return key;
        }
        if (digits.length() == 11 || digits.length() == 14) {
            return digits; // CPF/CNPJ
        }
        if (digits.length() == 13 && key.startsWith("+") == false) {
            return "+" + digits; // celular sem '+'
        }
        throw new ProblemException(422, "invalid-pix-key", "Chave Pix inválida",
                "Use CPF/CNPJ (só dígitos), e-mail, telefone (+55…) ou chave aleatória (EVP).");
    }

    /** Prévia do BR Code p/ conferência no onboarding (doc 06 §5.1 + doc 08 §5.3). */
    @GET
    @Path("/pix-preview")
    public Map<String, Object> pixPreview(@QueryParam("amount") String amount) {
        Tenant tenant = Tenant.findById(ctx.tenantId());
        if (tenant.pixStaticKey == null || tenant.pixStaticKey.isBlank()) {
            throw new ProblemException(409, "pix-key-missing", "Chave Pix não configurada", "");
        }
        BigDecimal value = amount == null || amount.isBlank()
                ? new BigDecimal("0.01") : new BigDecimal(amount.replace(",", "."));
        String brcode = StaticBrCode.generate(tenant.pixStaticKey, value, tenant.name, "BRASIL", null);
        return Map.of("copy_paste", brcode, "amount", value.toPlainString(),
                "hint", "Pague R$ 0,01 para você mesmo e confira o nome do recebedor no app do banco.");
    }

    private Map<String, Object> toJson(Tenant tenant) {
        var json = new java.util.LinkedHashMap<String, Object>();
        json.put("name", tenant.name);
        json.put("segment", tenant.segment);
        json.put("billing_term", tenant.billingTerm);
        json.put("timezone", tenant.timezone);
        json.put("send_channel", tenant.sendChannel);
        json.put("pix_static_key", tenant.pixStaticKey);
        return json;
    }
}
