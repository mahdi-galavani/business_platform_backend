package com.weecan.platform.dao.importing;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** جدول CSV یا نخستین برگه Excel را به ردیف‌های شماره‌دار تبدیل می‌کند. */
public final class ImportTableReader {
    public static final int MAX_ROWS = 2000;
    public static final int MAX_BYTES = 1024 * 1024;
    private ImportTableReader() { }

    public static List<Row> read(String format, byte[] bytes) {
        if (bytes == null || bytes.length == 0 || bytes.length > MAX_BYTES) throw invalid("Invalid file size");
        List<Row> rows = switch (format) {
            case "CSV" -> csv(new String(bytes, StandardCharsets.UTF_8).replaceFirst("^\\uFEFF", ""));
            case "XLS", "XLSX" -> excel(bytes);
            default -> throw invalid("Unsupported file format");
        };
        if (rows.size() < 2 || rows.size() > MAX_ROWS + 1) throw invalid("Expected a header and up to 2000 data rows");
        return rows;
    }

    static List<Row> csv(String source) {
        List<Row> result = new ArrayList<>();
        List<String> cells = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false, closed = false;
        int line = 1, start = 1;
        for (int i = 0; i < source.length(); i++) {
            char c = source.charAt(i);
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < source.length() && source.charAt(i + 1) == '"') { cell.append('"'); i++; }
                    else { quoted = false; closed = true; }
                } else {
                    cell.append(c);
                    if (c == '\n' || c == '\r' && (i + 1 == source.length() || source.charAt(i + 1) != '\n')) line++;
                }
            } else if (c == ',' || c == '\n' || c == '\r') {
                cells.add(cell.toString()); cell.setLength(0); closed = false;
                if (c != ',') {
                    if (c == '\r' && i + 1 < source.length() && source.charAt(i + 1) == '\n') i++;
                    add(result, start, cells); cells = new ArrayList<>(); line++; start = line;
                }
            } else if (c == '"') {
                if (closed || cell.length() != 0) throw invalid("Malformed CSV quotation");
                quoted = true;
            } else {
                if (closed) throw invalid("Unexpected text after CSV quotation");
                cell.append(c);
            }
        }
        if (quoted) throw invalid("Unclosed CSV quotation");
        if (!cells.isEmpty() || cell.length() > 0 || closed) {
            cells.add(cell.toString()); add(result, start, cells);
        }
        return result;
    }

    private static List<Row> excel(byte[] bytes) {
        try (var workbook = WorkbookFactory.create(new ByteArrayInputStream(bytes))) {
            if (workbook.getNumberOfSheets() == 0) throw invalid("Workbook has no sheets");
            var sheet = workbook.getSheetAt(0);
            if (sheet.getLastRowNum() > 10000) throw invalid("Worksheet is too large");
            List<Row> result = new ArrayList<>();
            for (var row : sheet) {
                List<String> cells = new ArrayList<>();
                int last = row.getLastCellNum();
                if (last > 32) throw invalid("Too many columns");
                for (int i = 0; i < last; i++) {
                    Cell cell = row.getCell(i);
                    if (cell == null || cell.getCellType() == CellType.BLANK) cells.add("");
                    else if (cell.getCellType() == CellType.STRING) cells.add(cell.getStringCellValue());
                    else if (cell.getCellType() == CellType.NUMERIC)
                        cells.add(BigDecimal.valueOf(cell.getNumericCellValue()).stripTrailingZeros().toPlainString());
                    else throw invalid("Use text or numeric cells without formulas");
                }
                add(result, row.getRowNum() + 1, cells);
            }
            return result;
        } catch (IOException | org.apache.poi.EncryptedDocumentException e) {
            throw invalid("Unable to read workbook");
        } catch (ResponseStatusException e) {
            throw e;
        } catch (RuntimeException e) {
            throw invalid("Invalid workbook");
        }
    }

    private static void add(List<Row> rows, int number, List<String> cells) {
        if (cells.stream().allMatch(String::isBlank)) return;
        if (rows.size() >= MAX_ROWS + 1) throw invalid("Too many rows");
        int end = cells.size();
        while (end > 0 && cells.get(end - 1).isBlank()) end--;
        rows.add(new Row(number, List.copyOf(cells.subList(0, end))));
    }
    private static ResponseStatusException invalid(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
    public record Row(int number, List<String> cells) { }
}
