package com.growfin.export.worker;

import com.growfin.export.query.ExportColumn;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.zip.GZIPInputStream;

import static org.assertj.core.api.Assertions.assertThat;

class CsvExportWriterTest {

    @TempDir
    Path tempDir;

    @Test
    void writesGzippedUtf8BomCsvWithQuotingAndFormulaProtection() throws Exception {
        var writer = new CsvExportWriter();
        Path output = tempDir.resolve("test.csv.gz");

        var result = writer.write(
                List.of(ExportColumn.ID, ExportColumn.INVOICE_NO, ExportColumn.CUSTOMER_NAME, ExportColumn.AMOUNT),
                output,
                consumer -> {
                    consumer.accept(List.of("1", "INV-001", "Globex, Inc.", "123.45"));
                    consumer.accept(List.of("2", "INV-002", "Initech \"India\"\nBranch", "-50.00"));
                    consumer.accept(Arrays.asList("3", "=CMD()", "+SUM", null));
                }
        );

        assertThat(writer.format()).isEqualTo("CSV");
        assertThat(result.rowCount()).isEqualTo(3);
        assertThat(result.compressedSizeBytes()).isGreaterThan(0);

        String csv;
        try (var gz = new GZIPInputStream(Files.newInputStream(output));
             var reader = new InputStreamReader(gz, StandardCharsets.UTF_8)) {
            StringBuilder sb = new StringBuilder();
            char[] buf = new char[1024];
            int n;
            while ((n = reader.read(buf)) != -1) {
                sb.append(buf, 0, n);
            }
            csv = sb.toString();
        }

        assertThat(csv).startsWith("\uFEFFid,invoiceNo,customerName,amount");
        assertThat(csv).contains("1,INV-001,\"Globex, Inc.\",123.45");
        assertThat(csv).contains("2,INV-002,\"Initech \"\"India\"\"\nBranch\",-50.00");
        assertThat(csv).contains("3,'=CMD(),'+SUM,");
    }
}
