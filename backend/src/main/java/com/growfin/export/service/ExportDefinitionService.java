package com.growfin.export.service;

import com.growfin.export.api.ApiException;
import com.growfin.export.api.FieldError;
import com.growfin.export.dto.CreateExportDefinitionRequest;
import com.growfin.export.dto.ExportDefinitionResponse;
import com.growfin.export.dto.PreviewRequest;
import com.growfin.export.dto.PreviewResponse;
import com.growfin.export.query.InvoiceQuery;
import com.growfin.export.repository.ExportDefinitionRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Service
public class ExportDefinitionService {

    public record Page(List<ExportDefinitionResponse> items, int page, int size, long total) {}

    private final ExportDefinitionRepository repository;
    private final ExportSpecValidator validator;
    private final JsonMapper json;

    public ExportDefinitionService(
            ExportDefinitionRepository repository,
            ExportSpecValidator validator,
            JsonMapper json) {
        this.repository = repository;
        this.validator = validator;
        this.json = json;
    }

    public ExportDefinitionResponse create(CreateExportDefinitionRequest request, String owner) {
        Map<String, Object> filters = validator.mergeFilters(null, request.filters());
        validator.validate(request.columns(), filters);
        return toResponse(repository.insert(owner, request.name(),
                json.writeValueAsString(request.columns()), json.writeValueAsString(filters)));
    }

    public ExportDefinitionResponse update(long id, CreateExportDefinitionRequest request) {
        Map<String, Object> filters = validator.mergeFilters(null, request.filters());
        validator.validate(request.columns(), filters);
        return repository.update(id, request.name(),
                        json.writeValueAsString(request.columns()),
                        json.writeValueAsString(filters))
                .map(this::toResponse)
                .orElseThrow(ExportDefinitionService::notFound);
    }

    public void delete(long id) {
        if (!repository.delete(id)) throw notFound();
    }

    public PreviewResponse preview(long id, PreviewRequest request) {
        ExportDefinitionResponse saved = get(id);

        List<String> columns = request != null && request.columns() != null
                ? request.columns() : saved.columns();
        Map<String, Object> filters = validator.mergeFilters(
                saved.filters(),
                request == null ? null : request.filters()
        );

        ExportSpecValidator.CheckedSpec checked = validator.validate(columns, filters);
        InvoiceQuery query = InvoiceQuery.of(checked.columns(), checked.filters());
        return new PreviewResponse(columns, repository.preview(query, columns.size()));
    }

    public ExportDefinitionResponse get(long id) {
        return repository.findById(id).map(this::toResponse)
                .orElseThrow(ExportDefinitionService::notFound);
    }

    public Page list(int page, int size) {
        List<FieldError> errors = new ArrayList<>();
        if (page < 0) errors.add(new FieldError("page", "must be 0 or more"));
        if (size < 1 || size > 100) errors.add(new FieldError("size", "must be between 1 and 100"));
        if (!errors.isEmpty()) {
            throw ExportSpecValidator.invalid("page must be 0 or more, size 1 to 100", errors);
        }
        var items = repository.listAll(page, size).stream().map(this::toResponse).toList();
        return new Page(items, page, size, repository.countAll());
    }

    private ExportDefinitionResponse toResponse(ExportDefinitionRepository.Row row) {
        return new ExportDefinitionResponse(row.id(), row.name(),
                json.readValue(row.columnsJson(), new TypeReference<List<String>>() {}),
                json.readValue(row.filtersJson(), new TypeReference<Map<String, Object>>() {}),
                row.format(), row.createdAt(), row.updatedAt());
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Not found");
    }
}
