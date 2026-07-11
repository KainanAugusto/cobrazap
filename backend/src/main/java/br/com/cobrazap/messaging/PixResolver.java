package br.com.cobrazap.messaging;

import br.com.cobrazap.billingengine.Charge;
import br.com.cobrazap.catalog.Payer;
import br.com.cobrazap.pix.PixProvider;
import br.com.cobrazap.pix.QrService;
import br.com.cobrazap.pix.StaticBrCode;
import br.com.cobrazap.shared.ProblemException;
import br.com.cobrazap.tenancy.Tenant;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.math.BigDecimal;

/**
 * Copia-e-cola Pix da cobrança (RN-039), compartilhado pelo canal assistido ({@link SendTaskResource})
 * e pelo automático ({@link MessageSenderJob}): QR dinâmico via PSP quando conectado; senão BR Code
 * estático da chave do tenant. Sem PSP e sem chave → {@code pix-key-missing}.
 */
@ApplicationScoped
public class PixResolver {

    @Inject
    QrService qrService;

    public String copyPaste(Tenant tenant, Charge charge, BigDecimal amount, Payer payer) {
        var payerRef = new PixProvider.PayerRef(payer.id.toString(), payer.name, payer.document);
        String dynamic = qrService.dynamicCopyPaste(tenant, charge, amount, payerRef);
        if (dynamic != null) {
            return dynamic;
        }
        if (tenant.pixStaticKey == null || tenant.pixStaticKey.isBlank()) {
            throw new ProblemException(409, "pix-key-missing", "Chave Pix não configurada",
                    "Configure sua chave Pix em Configurações para gerar o copia e cola (RN-039).");
        }
        return StaticBrCode.generate(tenant.pixStaticKey, amount, tenant.name,
                "BRASIL", "CZP" + payer.id.toString().replace("-", "").substring(0, 20));
    }
}
