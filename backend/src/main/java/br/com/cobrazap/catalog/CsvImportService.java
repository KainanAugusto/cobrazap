package br.com.cobrazap.catalog;

import jakarta.enterprise.context.ApplicationScoped;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Parser/validador da planilha de pagadores (doc 07 §4).
 * Colunas do template: nome*, whatsapp*, valor*, dia_vencimento*, plano, cpf, email, inicio, observacoes.
 * Aceita CSV com ',' ou ';', com ou sem BOM. XLSX entra na sequência da Fase 1 (Apache POI).
 */
@ApplicationScoped
public class CsvImportService {

    public record Row(int line, String nome, String whatsapp, BigDecimal valor, int diaVencimento,
                      String plano, String cpf, String email, LocalDate inicio, String observacoes) {
    }

    public record RowError(int line, String field, String message) {
    }

    public record ParseResult(List<Row> rows, List<RowError> errors, int totalRows) {
    }

    private static final Map<String, String> HEADER_ALIASES = Map.ofEntries(
            Map.entry("nome", "nome"), Map.entry("name", "nome"), Map.entry("aluno", "nome"),
            Map.entry("whatsapp", "whatsapp"), Map.entry("telefone", "whatsapp"),
            Map.entry("celular", "whatsapp"), Map.entry("fone", "whatsapp"),
            Map.entry("valor", "valor"), Map.entry("mensalidade", "valor"),
            Map.entry("dia_vencimento", "dia_vencimento"), Map.entry("vencimento", "dia_vencimento"),
            Map.entry("dia", "dia_vencimento"),
            Map.entry("plano", "plano"),
            Map.entry("cpf", "cpf"), Map.entry("documento", "cpf"),
            Map.entry("email", "email"), Map.entry("e-mail", "email"),
            Map.entry("inicio", "inicio"), Map.entry("início", "inicio"), Map.entry("data_inicio", "inicio"),
            Map.entry("observacoes", "observacoes"), Map.entry("observações", "observacoes"),
            Map.entry("obs", "observacoes"));

    private static final DateTimeFormatter BR_DATE = DateTimeFormatter.ofPattern("dd/MM/uuuu");

    public ParseResult parse(String content, UUID tenantId) {
        List<Row> rows = new ArrayList<>();
        List<RowError> errors = new ArrayList<>();
        Set<String> phonesInFile = new HashSet<>();

        String[] lines = content.replace("﻿", "").split("\r?\n");
        if (lines.length < 2) {
            errors.add(new RowError(1, "arquivo", "Arquivo vazio ou sem linhas de dados."));
            return new ParseResult(rows, errors, 0);
        }

        char delimiter = lines[0].chars().filter(c -> c == ';').count()
                >= lines[0].chars().filter(c -> c == ',').count() ? ';' : ',';
        Map<String, Integer> cols = mapHeader(split(lines[0], delimiter));

        for (String required : List.of("nome", "whatsapp", "valor", "dia_vencimento")) {
            if (!cols.containsKey(required)) {
                errors.add(new RowError(1, required,
                        "Coluna obrigatória ausente no cabeçalho: " + required));
            }
        }
        if (!errors.isEmpty()) {
            return new ParseResult(rows, errors, lines.length - 1);
        }

        int total = 0;
        for (int i = 1; i < lines.length; i++) {
            if (lines[i].isBlank()) {
                continue;
            }
            total++;
            int line = i + 1;
            List<String> values = split(lines[i], delimiter);
            String nome = get(values, cols, "nome");
            String fone = get(values, cols, "whatsapp");
            String valorRaw = get(values, cols, "valor");
            String diaRaw = get(values, cols, "dia_vencimento");

            boolean ok = true;
            if (nome == null || nome.isBlank()) {
                errors.add(new RowError(line, "nome", "Nome é obrigatório."));
                ok = false;
            }
            String phoneE164 = null;
            try {
                phoneE164 = Phones.toE164Br(fone);
            } catch (Exception e) {
                errors.add(new RowError(line, "whatsapp", "WhatsApp inválido: " + fone));
                ok = false;
            }
            if (phoneE164 != null) {
                if (!phonesInFile.add(phoneE164)) {
                    errors.add(new RowError(line, "whatsapp", "WhatsApp repetido na planilha."));
                    ok = false;
                } else if (Payer.findByPhone(tenantId, phoneE164) != null) {
                    errors.add(new RowError(line, "whatsapp", "Pagador já cadastrado com este WhatsApp."));
                    ok = false;
                }
            }
            BigDecimal valor = parseMoney(valorRaw);
            if (valor == null || valor.signum() <= 0) {
                errors.add(new RowError(line, "valor", "Valor inválido: " + valorRaw));
                ok = false;
            }
            Integer dia = parseInt(diaRaw);
            if (dia == null || dia < 1 || dia > 28) {
                errors.add(new RowError(line, "dia_vencimento", "Dia de vencimento deve ser 1–28 (RN-002)."));
                ok = false;
            }
            LocalDate inicio = null;
            String inicioRaw = get(values, cols, "inicio");
            if (inicioRaw != null && !inicioRaw.isBlank()) {
                inicio = parseDate(inicioRaw);
                if (inicio == null) {
                    errors.add(new RowError(line, "inicio", "Data de início inválida (use DD/MM/AAAA)."));
                    ok = false;
                }
            }
            if (ok) {
                rows.add(new Row(line, nome.trim(), phoneE164, valor, dia,
                        blankToNull(get(values, cols, "plano")),
                        digitsOrNull(get(values, cols, "cpf")),
                        blankToNull(get(values, cols, "email")),
                        inicio,
                        blankToNull(get(values, cols, "observacoes"))));
            }
        }
        return new ParseResult(rows, errors, total);
    }

    private Map<String, Integer> mapHeader(List<String> header) {
        Map<String, Integer> cols = new HashMap<>();
        for (int i = 0; i < header.size(); i++) {
            String key = header.get(i).trim().toLowerCase(Locale.ROOT).replace(" ", "_");
            String canonical = HEADER_ALIASES.get(key);
            if (canonical != null) {
                cols.putIfAbsent(canonical, i);
            }
        }
        return cols;
    }

    /** Split com suporte a aspas ("a;b" não separa dentro de aspas). */
    private static List<String> split(String linha, char delimiter) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean quoted = false;
        for (char c : linha.toCharArray()) {
            if (c == '"') {
                quoted = !quoted;
            } else if (c == delimiter && !quoted) {
                out.add(cur.toString());
                cur.setLength(0);
            } else {
                cur.append(c);
            }
        }
        out.add(cur.toString());
        return out;
    }

    private static String get(List<String> values, Map<String, Integer> cols, String key) {
        Integer idx = cols.get(key);
        return idx == null || idx >= values.size() ? null : values.get(idx).trim();
    }

    static BigDecimal parseMoney(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            String s = raw.replace("R$", "").replace(" ", "");
            if (s.contains(",")) {
                s = s.replace(".", "").replace(",", ".");
            }
            return new BigDecimal(s).setScale(2, java.math.RoundingMode.HALF_EVEN);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Integer parseInt(String raw) {
        try {
            return raw == null ? null : Integer.valueOf(raw.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static LocalDate parseDate(String raw) {
        String s = raw.trim();
        try {
            return LocalDate.parse(s, BR_DATE);
        } catch (Exception e) {
            try {
                return LocalDate.parse(s);
            } catch (Exception e2) {
                return null;
            }
        }
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static String digitsOrNull(String s) {
        if (s == null || s.isBlank()) {
            return null;
        }
        String digits = s.replaceAll("\\D", "");
        return digits.isEmpty() ? null : digits;
    }
}
