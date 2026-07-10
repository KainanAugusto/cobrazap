package br.com.cobrazap.pix;

import br.com.cobrazap.billingengine.Charge;
import br.com.cobrazap.billingengine.ChargeEvent;
import br.com.cobrazap.shared.CryptoService;
import br.com.cobrazap.tenancy.Tenant;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.time.ZoneId;
import java.util.UUID;

/**
 * QR dinâmico via PSP (US-4.1): emitido no 1º uso, reemitido quando o valor do dia muda
 * (RN-012 — atraso atualiza multa/juros). Sem PSP conectado devolve null e o chamador
 * cai no BR Code estático (RN-039).
 */
@ApplicationScoped
public class QrService {

    @Inject
    Instance<PixProvider> providers;

    @Inject
    CryptoService crypto;

    @Inject
    ObjectMapper json;

    /** @return copia-e-cola do QR dinâmico, ou null se o tenant não tem PSP ativo. */
    @Transactional
    public String dynamicCopyPaste(Tenant tenant, Charge charge, BigDecimal amountToday, String payerName) {
        PspConnection conn = PspConnection.activeOf(tenant.id);
        if (conn == null) {
            return null;
        }
        PixDocument current = PixDocument.activeOf(charge.id);
        if (current != null && current.amount.compareTo(amountToday) == 0) {
            return current.copyPaste;
        }

        PixProvider provider = providers.stream()
                .filter(p -> p.providerId().equals(conn.provider))
                .findFirst().orElseThrow();
        PixProvider.PspCredentials credentials = readCredentials(conn);

        var expires = charge.dueDate.plusMonths(1).atStartOfDay(ZoneId.of(tenant.timezone)).toInstant();
        PixProvider.QrResult qr = provider.createDynamicQr(credentials, charge.id, amountToday,
                payerName, expires);

        if (current != null) {
            current.status = "superseded"; // reemissão com valor atualizado (RN-012)
        }
        PixDocument doc = new PixDocument();
        doc.id = UUID.randomUUID();
        doc.tenantId = tenant.id;
        doc.chargeId = charge.id;
        doc.txid = qr.txid();
        doc.amount = amountToday;
        doc.copyPaste = qr.copyPaste();
        doc.expiresAt = qr.expiresAt();
        doc.attemptNo = (short) (current == null ? 1 : current.attemptNo + 1);
        doc.persist();
        ChargeEvent.record(charge, current == null ? "qr_issued" : "qr_reissued", "system");
        return doc.copyPaste;
    }

    public PixProvider.PspCredentials readCredentials(PspConnection conn) {
        try {
            return json.readValue(crypto.decrypt(conn.credentialsEnc), PixProvider.PspCredentials.class);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
