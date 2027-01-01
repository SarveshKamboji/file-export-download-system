package com.growfin.export.dto;

import java.util.List;
import java.util.Map;

public record PreviewRequest(List<String> columns, Map<String, Object> filters) {
}