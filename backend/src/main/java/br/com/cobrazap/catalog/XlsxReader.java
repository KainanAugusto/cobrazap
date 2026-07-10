package br.com.cobrazap.catalog;

import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.IOException;
import java.io.InputStream;

/**
 * Converte a 1ª aba de um XLSX para o texto CSV (com aspas) que o
 * CsvImportService já valida — um caminho único de validação para os dois formatos (doc 07 §4).
 */
public final class XlsxReader {

    private XlsxReader() {
    }

    public static String toCsv(InputStream input) throws IOException {
        DataFormatter formatter = new DataFormatter();
        StringBuilder csv = new StringBuilder();
        try (XSSFWorkbook workbook = new XSSFWorkbook(input)) {
            Sheet sheet = workbook.getSheetAt(0);
            for (Row row : sheet) {
                if (row.getRowNum() > 0) {
                    csv.append('\n');
                }
                short last = row.getLastCellNum();
                for (int c = 0; c < last; c++) {
                    if (c > 0) {
                        csv.append(';');
                    }
                    var cell = row.getCell(c);
                    String value = cell == null ? "" : formatter.formatCellValue(cell);
                    csv.append('"').append(value.replace("\"", "")).append('"');
                }
            }
        }
        return csv.toString();
    }
}
