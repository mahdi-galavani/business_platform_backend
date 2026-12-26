package com.weecan.platform.service.importing;

import com.weecan.platform.dao.importing.ImportTableReader;


import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class ImportTableReaderTest {
    @Test
    void readsQuotedCsvAndPersianText() {
        var rows = ImportTableReader.read("CSV", ("\uFEFFname,paymentterms\r\n"
                + "\"شرکت، نمونه\",\"۳۰ روز\r\nمرحله دوم\"\r\n").getBytes(StandardCharsets.UTF_8));
        assertThat(rows).hasSize(2);
        assertThat(rows.get(1).cells()).containsExactly("شرکت، نمونه", "۳۰ روز\r\nمرحله دوم");
        assertThat(rows.get(1).number()).isEqualTo(2);
    }

    @Test
    void readsExcelTextAndNumbers() throws Exception {
        byte[] bytes;
        try (var book = new XSSFWorkbook(); var output = new ByteArrayOutputStream()) {
            var sheet = book.createSheet();
            var header = sheet.createRow(0); header.createCell(0).setCellValue("name"); header.createCell(1).setCellValue("price");
            var row = sheet.createRow(1); row.createCell(0).setCellValue("کالا"); row.createCell(1).setCellValue(12.5);
            book.write(output); bytes = output.toByteArray();
        }
        var rows = ImportTableReader.read("XLSX", bytes);
        assertThat(rows.get(1).cells()).containsExactly("کالا", "12.5");
    }

    @Test
    void rejectsMalformedCsv() {
        assertThatThrownBy(() -> ImportTableReader.read("CSV", "name,terms\n\"unfinished".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void rejectsFilesAboveTheRowAndByteLimits() {
        String csv = "name,terms\n" + "supplier,net30\n".repeat(2001);
        assertThatThrownBy(() -> ImportTableReader.read("CSV", csv.getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> ImportTableReader.read("CSV", new byte[ImportTableReader.MAX_BYTES + 1]))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void rejectsFormulaCellsInsteadOfEvaluatingThem() throws Exception {
        byte[] bytes;
        try (var book = new XSSFWorkbook(); var output = new ByteArrayOutputStream()) {
            var sheet = book.createSheet();
            sheet.createRow(0).createCell(0).setCellValue("price");
            sheet.createRow(1).createCell(0).setCellFormula("1+2");
            book.write(output);
            bytes = output.toByteArray();
        }
        assertThatThrownBy(() -> ImportTableReader.read("XLSX", bytes)).isInstanceOf(ResponseStatusException.class);
    }
}
