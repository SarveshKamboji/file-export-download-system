package com.growfin.export.dto;

import java.util.List;

public record PreviewResponse(List<String> columns, List<List<String>> rows) {
}