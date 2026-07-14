package br.com.cobrazap.pix;

import br.com.cobrazap.catalog.Payer;
import br.com.cobrazap.shared.ProblemException;
import br.com.cobrazap.tenancy.Tenant;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import java.util.Map;

/**
 * Página pública de adesão ao Pix Automático (doc 06 §4, RN-026): dados mínimos + artefato
 * de adesão (QR/link do banco). Token não-enumerável (≥128 bits) é a única credencial.
 * Anti-phishing (doc 08 §5.6): em produção, servir sob domínio único (pay.cobrazap.com.br).
 *
 * TODO(sandbox-asaas): quando o adapter real existir, buscar o artefato de adesão
 *  (getJoinArtifact) e exibir o QR do banco; hoje devolve status "aguardando ativação".
 */
@Path("/join")
@Produces(MediaType.APPLICATION_JSON)
public class JoinResource {

    @GET
    @Path("/{token}")
    public Map<String, Object> join(@PathParam("token") String token) {
        PixAuthorization auth = PixAuthorization.byJoinToken(token);
        if (auth == null) {
            throw new ProblemException(404, "join-not-found", "Adesão não encontrada",
                    "Link inválido ou expirado. Peça um novo convite ao seu fornecedor.");
        }
        Tenant tenant = Tenant.findById(auth.tenantId);
        Payer payer = Payer.findById(auth.payerId);

        // Dados MÍNIMOS (RN-026/doc 08): primeiro nome, valor, negócio — nada além do necessário
        var json = new java.util.LinkedHashMap<String, Object>();
        json.put("business", tenant.name);
        json.put("payer_first_name", PixAuthorizationResource.firstName(payer.name));
        json.put("amount", auth.amount.toPlainString());
        json.put("billing_term", tenant.billingTerm);
        json.put("status", auth.status);
        json.put("join_artifact", null); // TODO(sandbox-asaas): QR/link do banco via getJoinArtifact
        json.put("hint", "invited".equals(auth.status)
                ? "A ativação do débito automático estará disponível em breve — seu fornecedor será avisado."
                : "Autorize no app do seu banco e confira o nome do recebedor: " + tenant.name);
        return json;
    }
}
