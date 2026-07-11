package br.com.cobrazap.tenancy;

import java.util.Set;

/**
 * Segmentos atendidos e o termo de cobrança default de cada um (posicionamento horizontal — doc 01):
 * o produto serve qualquer negócio com recebimento recorrente; só a PALAVRA da cobrança muda.
 * Todos os termos são femininos para concordar com "sua {{cobranca}}".
 */
public final class Segments {

    private Segments() {
    }

    /** Lista canônica (dirige o onboarding e o termo default). "outro" cobre o resto. */
    public static final Set<String> KNOWN = Set.of(
            "academia", "escola", "escolinha", "curso", "idiomas", "musica", "clinica",
            "estetica", "odontologia", "veterinaria", "pilates", "crossfit", "personal",
            "nutricionista", "psicologo", "coworking", "creche", "software", "provedor",
            "condominio", "associacao", "sindicato", "clube", "igreja", "outro");

    /** Termo default da cobrança recorrente para o segmento (editável depois nas configurações). */
    public static String defaultTerm(String segment) {
        if (segment == null) {
            return "mensalidade";
        }
        return switch (segment) {
            case "condominio" -> "taxa";
            case "igreja", "associacao", "sindicato", "clube" -> "contribuição";
            default -> "mensalidade";
        };
    }
}
