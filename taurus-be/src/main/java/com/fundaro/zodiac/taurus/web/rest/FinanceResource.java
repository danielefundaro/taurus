package com.fundaro.zodiac.taurus.web.rest;

import com.fundaro.zodiac.taurus.domain.enumeration.TenantFeature;
import com.fundaro.zodiac.taurus.domain.finance.FinancialDirection;
import com.fundaro.zodiac.taurus.domain.finance.FinancialMovementNature;
import com.fundaro.zodiac.taurus.service.MediaService;
import com.fundaro.zodiac.taurus.service.dto.finance.FinanceDtos.*;
import com.fundaro.zodiac.taurus.service.impl.FinanceReportService;
import com.fundaro.zodiac.taurus.service.impl.FinanceService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/finance")
@RequiresTenantFeature(TenantFeature.FINANCE)
public class FinanceResource {

    private final FinanceService financeService;
    private final FinanceReportService financeReportService;

    public FinanceResource(FinanceService financeService, FinanceReportService financeReportService) {
        this.financeService = financeService;
        this.financeReportService = financeReportService;
    }

    @GetMapping("/accounts")
    public List<AccountDTO> accounts(@RequestParam(defaultValue = "false") boolean includeArchived, AbstractAuthenticationToken token) {
        return financeService.findAccounts(includeArchived, token);
    }

    @GetMapping("/accounts/{id}")
    public AccountDTO account(
        @PathVariable long id,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
        AbstractAuthenticationToken token
    ) {
        return financeService.findAccount(id, date, token);
    }

    @PostMapping("/accounts")
    public ResponseEntity<AccountDTO> createAccount(@Valid @RequestBody AccountRequest request, AbstractAuthenticationToken token) {
        return ResponseEntity.status(201).body(financeService.createAccount(request, token));
    }

    @PutMapping("/accounts/{id}")
    public AccountDTO updateAccount(@PathVariable long id, @Valid @RequestBody AccountRequest request, AbstractAuthenticationToken token) {
        return financeService.updateAccount(id, request, token);
    }

    @PatchMapping("/accounts/{id}/archive")
    public ResponseEntity<Void> archiveAccount(@PathVariable long id, AbstractAuthenticationToken token) {
        financeService.archiveAccount(id, token);
        return ResponseEntity.noContent().build();
    }

    @PatchMapping("/accounts/{id}/restore")
    public AccountDTO restoreAccount(@PathVariable long id, AbstractAuthenticationToken token) {
        return financeService.restoreAccount(id, token);
    }

    @PatchMapping("/accounts/order")
    public List<AccountDTO> reorderAccounts(@Valid @RequestBody ReorderRequest request, AbstractAuthenticationToken token) {
        return financeService.reorderAccounts(request, token);
    }

    @DeleteMapping("/accounts/{id}")
    public ResponseEntity<Void> deleteAccount(@PathVariable long id, AbstractAuthenticationToken token) {
        financeService.deleteAccount(id, token);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/accounts/{id}/balance")
    public BigDecimal balance(
        @PathVariable long id,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
        AbstractAuthenticationToken token
    ) {
        return financeService.accountBalance(id, date, token);
    }

    @GetMapping("/accounts/{id}/statement")
    public AccountStatementDTO statement(
        @PathVariable long id,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
        AbstractAuthenticationToken token
    ) {
        return financeService.accountStatement(id, from, to, token);
    }

    @GetMapping("/categories")
    public List<CategoryDTO> categories(@RequestParam(defaultValue = "false") boolean includeArchived, AbstractAuthenticationToken token) {
        return financeService.findCategories(includeArchived, token);
    }

    @PostMapping("/categories")
    public ResponseEntity<CategoryDTO> createCategory(@Valid @RequestBody CategoryRequest request, AbstractAuthenticationToken token) {
        return ResponseEntity.status(201).body(financeService.createCategory(request, token));
    }

    @PutMapping("/categories/{id}")
    public CategoryDTO updateCategory(@PathVariable long id, @Valid @RequestBody CategoryRequest request, AbstractAuthenticationToken token) {
        return financeService.updateCategory(id, request, token);
    }

    @PatchMapping("/categories/order")
    public List<CategoryDTO> reorderCategories(@Valid @RequestBody ReorderRequest request, AbstractAuthenticationToken token) {
        return financeService.reorderCategories(request, token);
    }

    @PatchMapping("/categories/{id}/archive")
    public ResponseEntity<Void> archiveCategory(@PathVariable long id, AbstractAuthenticationToken token) {
        financeService.archiveCategory(id, token);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/movements")
    public Page<MovementDTO> movements(
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
        @RequestParam(required = false) Integer year,
        @RequestParam(required = false) Long accountId,
        @RequestParam(required = false) Long categoryId,
        @RequestParam(required = false) Long eventId,
        @RequestParam(required = false) FinancialDirection direction,
        @RequestParam(required = false) FinancialMovementNature nature,
        @RequestParam(required = false) String counterparty,
        @RequestParam(required = false) Boolean reconciled,
        @RequestParam(required = false) String query,
        Pageable pageable,
        AbstractAuthenticationToken token
    ) {
        return financeService.findMovements(
            from,
            to,
            year,
            accountId,
            categoryId,
            eventId,
            direction,
            nature,
            counterparty,
            reconciled,
            query,
            pageable,
            token
        );
    }

    @GetMapping("/movements/{id}")
    public MovementDTO movement(@PathVariable long id, AbstractAuthenticationToken token) {
        return financeService.findMovement(id, token);
    }

    @PostMapping("/movements")
    public ResponseEntity<MovementDTO> createMovement(@Valid @RequestBody MovementRequest request, AbstractAuthenticationToken token) {
        return ResponseEntity.status(201).body(financeService.createMovement(request, token));
    }

    @PutMapping("/movements/{id}")
    public MovementDTO updateMovement(@PathVariable long id, @Valid @RequestBody MovementRequest request, AbstractAuthenticationToken token) {
        return financeService.updateMovement(id, request, token);
    }

    @DeleteMapping("/movements/{id}")
    public ResponseEntity<Void> deleteMovement(@PathVariable long id, AbstractAuthenticationToken token) {
        financeService.deleteMovement(id, token);
        return ResponseEntity.noContent().build();
    }

    @PatchMapping("/movements/{id}/reconciliation")
    public MovementDTO reconcile(
        @PathVariable long id,
        @Valid @RequestBody ReconciliationRequest request,
        AbstractAuthenticationToken token
    ) {
        return financeService.reconcile(id, request, token);
    }

    @PostMapping("/transfers")
    public ResponseEntity<TransferDTO> transfer(@Valid @RequestBody TransferRequest request, AbstractAuthenticationToken token) {
        return ResponseEntity.status(201).body(financeService.createTransfer(request, token));
    }

    @GetMapping("/dashboard")
    public DashboardDTO dashboard(
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
        AbstractAuthenticationToken token
    ) {
        return financeService.dashboard(from, to, token);
    }

    @GetMapping("/reports/cashbook")
    public ResponseEntity<byte[]> cashbook(
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
        @RequestParam(required = false) Integer year,
        @RequestParam(required = false) Long accountId,
        @RequestParam(required = false) Long categoryId,
        @RequestParam(required = false) Long eventId,
        @RequestParam(required = false) FinancialDirection direction,
        @RequestParam(required = false) FinancialMovementNature nature,
        @RequestParam(required = false) String counterparty,
        @RequestParam(required = false) Boolean reconciled,
        @RequestParam(required = false) String query,
        @RequestParam(defaultValue = "csv") String format,
        AbstractAuthenticationToken token
    ) {
        return download(
            financeReportService.cashbook(
                new FinanceReportService.MovementFilter(from, to, year, accountId, categoryId, eventId, direction, nature, counterparty, reconciled, query),
                format,
                token
            )
        );
    }

    @GetMapping("/reports/event-statement")
    @RequiresTenantFeature({TenantFeature.FINANCE, TenantFeature.CALENDAR})
    public ResponseEntity<byte[]> eventStatementReport(
        @RequestParam long eventId,
        @RequestParam(defaultValue = "csv") String format,
        AbstractAuthenticationToken token
    ) {
        return download(financeReportService.eventStatement(eventId, format, token));
    }

    @GetMapping("/reports/account-statement")
    public ResponseEntity<byte[]> accountStatementReport(
        @RequestParam long accountId,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
        @RequestParam(defaultValue = "csv") String format,
        AbstractAuthenticationToken token
    ) {
        return download(financeReportService.accountStatement(accountId, from, to, format, token));
    }

    @GetMapping("/reports/events")
    @RequiresTenantFeature({TenantFeature.FINANCE, TenantFeature.CALENDAR})
    public ResponseEntity<byte[]> eventsReport(
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
        @RequestParam(defaultValue = "csv") String format,
        AbstractAuthenticationToken token
    ) {
        return download(financeReportService.events(from, to, format, token));
    }

    @GetMapping("/reports/categories")
    public ResponseEntity<byte[]> categoriesReport(
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
        @RequestParam(defaultValue = "csv") String format,
        AbstractAuthenticationToken token
    ) {
        return download(financeReportService.categories(from, to, format, token));
    }

    @GetMapping("/reports/annual")
    public ResponseEntity<byte[]> annualReport(
        @RequestParam int year,
        @RequestParam(defaultValue = "csv") String format,
        AbstractAuthenticationToken token
    ) {
        return download(financeReportService.annual(year, format, token));
    }

    @PostMapping(value = "/movements/{id}/attachments", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<AttachmentDTO> addAttachment(
        @PathVariable long id,
        @RequestPart("file") MultipartFile file,
        @RequestPart(value = "description", required = false) String description,
        AbstractAuthenticationToken token
    ) throws IOException {
        return ResponseEntity.status(201).body(financeService.addAttachment(id, file, description, token));
    }

    @GetMapping("/movements/{id}/attachments")
    public List<AttachmentDTO> attachments(@PathVariable long id, AbstractAuthenticationToken token) {
        return financeService.findAttachments(id, token);
    }

    @GetMapping("/attachments/{id}")
    public ResponseEntity<byte[]> attachment(@PathVariable long id, AbstractAuthenticationToken token) {
        MediaService.MediaContent content = financeService.getAttachment(id, token);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(content.mimeType()));
        headers.setContentDisposition(ContentDisposition.attachment().filename(content.fileName()).build());
        return ResponseEntity.ok().headers(headers).body(content.bytes());
    }

    @DeleteMapping("/attachments/{id}")
    public ResponseEntity<Void> deleteAttachment(@PathVariable long id, AbstractAuthenticationToken token) {
        financeService.deleteAttachment(id, token);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/events")
    @RequiresTenantFeature({TenantFeature.FINANCE, TenantFeature.CALENDAR})
    public Page<EventSummaryDTO> events(
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
        @RequestParam(required = false) String status,
        @RequestParam(required = false) String query,
        @RequestParam(required = false) String attention,
        Pageable pageable,
        AbstractAuthenticationToken token
    ) {
        return financeService.findEvents(from, to, status, query, attention, pageable, token);
    }

    @GetMapping("/events/{id}")
    @RequiresTenantFeature({TenantFeature.FINANCE, TenantFeature.CALENDAR})
    public EventSummaryDTO event(@PathVariable long id, AbstractAuthenticationToken token) {
        return financeService.eventSummary(id, token);
    }

    @PatchMapping("/events/{id}/budget")
    @RequiresTenantFeature({TenantFeature.FINANCE, TenantFeature.CALENDAR})
    public EventSummaryDTO updateBudget(
        @PathVariable long id,
        @Valid @RequestBody EventBudgetRequest request,
        AbstractAuthenticationToken token
    ) {
        return financeService.updateEventBudget(id, request, token);
    }

    @GetMapping("/events/{id}/statement")
    @RequiresTenantFeature({TenantFeature.FINANCE, TenantFeature.CALENDAR})
    public EventStatementDTO eventStatement(@PathVariable long id, AbstractAuthenticationToken token) {
        return financeService.eventStatement(id, token);
    }

    @GetMapping("/events/{id}/movements")
    @RequiresTenantFeature({TenantFeature.FINANCE, TenantFeature.CALENDAR})
    public List<MovementDTO> eventMovements(@PathVariable long id, AbstractAuthenticationToken token) {
        return financeService.eventSummary(id, token).movements();
    }

    @PostMapping("/events/{id}/movements")
    @RequiresTenantFeature({TenantFeature.FINANCE, TenantFeature.CALENDAR})
    public ResponseEntity<MovementDTO> createEventMovement(
        @PathVariable long id,
        @Valid @RequestBody MovementRequest request,
        AbstractAuthenticationToken token
    ) {
        MovementRequest linked = new MovementRequest(
            request.accountId(), request.categoryId(), id, request.direction(), request.bookingDate(), request.valueDate(), request.amount(),
            request.description(), request.counterparty(), request.documentReference(), request.notes(), request.requestKey(),
            request.version()
        );
        return ResponseEntity.status(201).body(financeService.createMovement(linked, token));
    }

    @GetMapping("/years")
    public List<YearDTO> years(AbstractAuthenticationToken token) {
        return financeService.findYears(token);
    }

    @GetMapping("/years/{year}")
    public YearDTO year(@PathVariable int year, AbstractAuthenticationToken token) {
        return financeService.findYear(year, token);
    }

    @GetMapping("/years/{year}/summary")
    public YearSummaryDTO yearSummary(@PathVariable int year, AbstractAuthenticationToken token) {
        return financeService.yearSummary(year, token);
    }

    @PostMapping("/years/{year}/rollover")
    public YearDTO rollover(@PathVariable int year, AbstractAuthenticationToken token) {
        return financeService.rollover(year, token);
    }

    @PostMapping("/years/{year}/recalculate")
    public YearDTO recalculate(@PathVariable int year, AbstractAuthenticationToken token) {
        return financeService.recalculate(year, token);
    }

    private static ResponseEntity<byte[]> download(FinanceReportService.ReportContent report) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(report.mimeType()));
        headers.setContentDisposition(ContentDisposition.attachment().filename(report.fileName()).build());
        return ResponseEntity.ok().headers(headers).body(report.bytes());
    }
}
