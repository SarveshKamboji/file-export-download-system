package com.growfin.export.worker;

import com.growfin.export.query.ExportColumn;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

public interface ExportFormatWriter {

    @FunctionalInterface
    interface RowConsumer {
        void accept(List<String> row) throws IOException;
    }

    @FunctionalInterface
    interface RowStreamer {
        void stream(RowConsumer consumer) throws IOException;
    }

    record ExportWriteResult(long rowCount, long compressedSizeBytes) {
    }

    String format();

    ExportWriteResult write(List<ExportColumn> columns, Path outputFile, RowStreamer streamer) throws IOException;
}
