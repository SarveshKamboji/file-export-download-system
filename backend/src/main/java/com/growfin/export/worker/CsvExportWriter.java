package com.growfin.export.worker;

import com.growfin.export.query.ExportColumn;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import org.springframework.stereotype.Component;

import java.io.BufferedOutputStream;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.GZIPOutputStream;

@Component
public class CsvExportWriter implements ExportFormatWriter {

    private static final char UTF8_BOM = '\uFEFF';

    @Override
    public String format() {
        return "CSV";
    }

    @Override
    public ExportWriteResult write(List<ExportColumn> columns, Path outputFile, RowStreamer streamer)
            throws IOException {
        String[] headers = columns.stream().map(ExportColumn::key).toArray(String[]::new);
        CSVFormat csvFormat = CSVFormat.DEFAULT.builder()
                .setHeader(headers)
                .get();

        AtomicLong rowCount = new AtomicLong(0);
        try (var out = new BufferedOutputStream(Files.newOutputStream(outputFile), 65536);
             var gzip = new GZIPOutputStream(out, 65536);
             var writer = new BufferedWriter(new OutputStreamWriter(gzip, StandardCharsets.UTF_8), 65536)) {
            writer.write(UTF8_BOM);
            try (var printer = new CSVPrinter(writer, csvFormat)) {
                streamer.stream(row -> {
                    List<String> sanitized = new ArrayList<>(columns.size());
                    for (int i = 0; i < columns.size(); i++) {
                        String raw = i < row.size() ? row.get(i) : null;
                        sanitized.add(sanitizeCell(columns.get(i), raw));
                    }
                    printer.printRecord(sanitized);
                    rowCount.incrementAndGet();
                });
                printer.flush();
            }
        }
        long compressedSize = Files.size(outputFile);
        return new ExportWriteResult(rowCount.get(), compressedSize);
    }

    static String sanitizeCell(ExportColumn column, String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        if (column == ExportColumn.ID || column == ExportColumn.AMOUNT) {
            return value;
        }
        char first = value.charAt(0);
        if (first == '=' || first == '+' || first == '-' || first == '@'
                || first == '\t' || first == '\r') {
            return "'" + value;
        }
        return value;
    }
}
