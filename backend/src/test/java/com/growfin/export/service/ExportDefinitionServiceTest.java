package com.growfin.export.service;

import com.growfin.export.api.ApiException;
import com.growfin.export.api.FieldError;
import com.growfin.export.dto.CreateExportDefinitionRequest;
import com.growfin.export.dto.PreviewRequest;
import com.growfin.export.dto.PreviewResponse;
import com.growfin.export.query.InvoiceQuery;
import com.growfin.export.repository.ExportDefinitionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ExportDefinitionServiceTest {

    @Mock
    private ExportDefinitionRepository repository;

    private ExportDefinitionService service;

    @BeforeEach
    void setUp() {
        JsonMapper mapper = JsonMapper.builder().build();
        service = new ExportDefinitionService(repository, new ExportSpecValidator(mapper), mapper);
    }

    @Test
    void createPersistsValidDefinitionWithListStatusAndAmountRange() {
        Map<String, Object> filters = Map.of(
                "status", List.of("OVERDUE"),
                "issuedFrom", "2026-01-01",
                "amountMin", 100,
                "amountMax", 5000
        );
        var request = new CreateExportDefinitionRequest(
                "Overdue invoices",
                List.of("invoiceNo", "amount"),
                filters,
                "CSV"
        );
        var now = OffsetDateTime.now();
        when(repository.insert(eq("demo-user"), eq("Overdue invoices"), any(), any()))
                .thenReturn(new ExportDefinitionRepository.Row(
                        1L,
                        "Overdue invoices",
                        "[\"invoiceNo\",\"amount\"]",
                        "{\"status\":[\"OVERDUE\"],\"issuedFrom\":\"2026-01-01\",\"amountMin\":100,\"amountMax\":5000}",
                        "CSV",
                        now,
                        now
                ));

        var response = service.create(request, "demo-user");

        assertThat(response.id()).isEqualTo(1L);
        assertThat(response.name()).isEqualTo("Overdue invoices");
        assertThat(response.format()).isEqualTo("CSV");
        assertThat(response.columns()).containsExactly("invoiceNo", "amount");
        assertThat(response.filters()).containsEntry("status", List.of("OVERDUE"));
    }

    @Test
    void updateReturnsUpdatedDefinitionOrThrowsNotFound() {
        var now = OffsetDateTime.now();
        var request = new CreateExportDefinitionRequest(
                "Updated",
                List.of("invoiceNo"),
                null,
                "CSV"
        );
        when(repository.update(eq(5L), eq("Updated"), any(), eq("{}")))
                .thenReturn(Optional.of(new ExportDefinitionRepository.Row(
                        5L, "Updated", "[\"invoiceNo\"]", "{}", "CSV", now, now)));
        when(repository.update(eq(99L), any(), any(), any()))
                .thenReturn(Optional.empty());

        var updated = service.update(5L, request);
        assertThat(updated.id()).isEqualTo(5L);
        assertThat(updated.name()).isEqualTo("Updated");

        assertThatThrownBy(() -> service.update(99L, request))
                .isInstanceOf(ApiException.class)
                .extracting(ex -> ((ApiException) ex).getStatus())
                .isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void deleteSucceedsOrThrowsNotFound() {
        when(repository.delete(1L)).thenReturn(true);
        when(repository.delete(2L)).thenReturn(false);

        service.delete(1L);
        verify(repository).delete(1L);

        assertThatThrownBy(() -> service.delete(2L))
                .isInstanceOf(ApiException.class)
                .extracting(ex -> ((ApiException) ex).getStatus())
                .isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void createRejectsEmptyDuplicateAndUnknownColumnsWithFieldErrors() {
        var emptyCols = new CreateExportDefinitionRequest("Bad", List.of(), Map.of(), "CSV");
        assertThatThrownBy(() -> service.create(emptyCols, "demo-user"))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> assertThat(((ApiException) ex).getFieldErrors())
                        .containsExactly(new FieldError("columns", "must be non-empty and unique")));

        var dupCols = new CreateExportDefinitionRequest("Bad", List.of("id", "id"), Map.of(), "CSV");
        assertThatThrownBy(() -> service.create(dupCols, "demo-user"))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> assertThat(((ApiException) ex).getFieldErrors())
                        .containsExactly(new FieldError("columns", "must be non-empty and unique")));

        var unknownCol = new CreateExportDefinitionRequest("Bad", List.of("invoiceNo", "secretField"), Map.of(), "CSV");
        assertThatThrownBy(() -> service.create(unknownCol, "demo-user"))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException apiEx = (ApiException) ex;
                    assertThat(apiEx.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(apiEx.getCode()).isEqualTo("VALIDATION_FAILED");
                    assertThat(apiEx.getFieldErrors())
                            .containsExactly(new FieldError("columns", "unknown column: secretField"));
                });
    }

    @Test
    void createRejectsUnknownFilterKeyAndBadFilterValues() {
        var unknownKey = new CreateExportDefinitionRequest(
                "Bad filter", List.of("invoiceNo"), Map.of("bogus", "value"), "CSV");
        assertThatThrownBy(() -> service.create(unknownKey, "demo-user"))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> assertThat(((ApiException) ex).getFieldErrors())
                        .containsExactly(new FieldError("filters.bogus", "unknown filter")));

        var badRange = new CreateExportDefinitionRequest(
                "Bad range", List.of("invoiceNo"), Map.of("amountMin", 500, "amountMax", 100), "CSV");
        assertThatThrownBy(() -> service.create(badRange, "demo-user"))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> assertThat(((ApiException) ex).getFieldErrors())
                        .containsExactly(new FieldError("filters", "amountMin must be less than or equal to amountMax")));

        var badType = new CreateExportDefinitionRequest(
                "Bad type", List.of("invoiceNo"), Map.of("issuedFrom", "not-a-date"), "CSV");
        assertThatThrownBy(() -> service.create(badType, "demo-user"))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> assertThat(((ApiException) ex).getFieldErrors())
                        .containsExactly(new FieldError("filters", "Invalid filter values")));
    }

    @Test
    void previewMergesFilterOverridesAndUsesSavedColumnsWhenOmitted() {
        var now = OffsetDateTime.now();
        when(repository.findById(4L))
                .thenReturn(Optional.of(new ExportDefinitionRepository.Row(
                        4L,
                        "Saved",
                        "[\"invoiceNo\",\"amount\"]",
                        "{\"status\":[\"PAID\"],\"amountMin\":10}",
                        "CSV",
                        now,
                        now
                )));
        when(repository.preview(any(), anyInt()))
                .thenReturn(List.of(List.of("INV-0000001", "250.00")));

        PreviewResponse response = service.preview(
                4L,
                new PreviewRequest(null, Map.of("status", List.of("OVERDUE")))
        );

        ArgumentCaptor<InvoiceQuery> queryCaptor = ArgumentCaptor.forClass(InvoiceQuery.class);
        verify(repository).preview(queryCaptor.capture(), eq(2));
        assertThat(queryCaptor.getValue().params()).containsExactly("OVERDUE", new BigDecimal("10"));
        assertThat(response.columns()).containsExactly("invoiceNo", "amount");
        assertThat(response.rows()).hasSize(1);
    }

    @Test
    void listReturnsPageAndRejectsInvalidPagination() {
        var now = OffsetDateTime.now();
        when(repository.listAll(0, 20)).thenReturn(List.of(
                new ExportDefinitionRepository.Row(1L, "All", "[\"id\"]", "{}", "CSV", now, now)
        ));
        when(repository.countAll()).thenReturn(1L);

        var page = service.list(0, 20);
        assertThat(page.items()).hasSize(1);
        assertThat(page.total()).isEqualTo(1L);

        assertThatThrownBy(() -> service.list(-1, 500))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> assertThat(((ApiException) ex).getFieldErrors()).containsExactly(
                        new FieldError("page", "must be 0 or more"),
                        new FieldError("size", "must be between 1 and 100")
                ));
    }
}
