package br.com.cobrazap.catalog;

import br.com.cobrazap.shared.ProblemException;

/** Normalização/validação de telefone brasileiro para E.164 (US-2.1). */
public final class Phones {

    private Phones() {
    }

    /**
     * Aceita formatos comuns ("(44) 99999-8888", "44999998888", "+5544999998888",
     * "5544999998888") e devolve E.164 +55DDDNÚMERO. Fixo (10 díg.) e celular (11 díg.).
     */
    public static String toE164Br(String raw) {
        if (raw == null || raw.isBlank()) {
            throw invalid(raw);
        }
        String digits = raw.replaceAll("\\D", "");
        if (digits.startsWith("55") && (digits.length() == 12 || digits.length() == 13)) {
            digits = digits.substring(2);
        }
        if (digits.length() != 10 && digits.length() != 11) {
            throw invalid(raw);
        }
        if (digits.charAt(0) == '0') {
            throw invalid(raw);
        }
        return "+55" + digits;
    }

    private static ProblemException invalid(String raw) {
        return new ProblemException(422, "invalid-phone", "Telefone inválido",
                "Número de WhatsApp inválido: informe DDD + número (ex.: 44 99999-8888).");
    }
}
