package com.fundaro.zodiac.taurus.web.rest;

import com.fundaro.zodiac.taurus.domain.enumeration.TenantFeature;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.ApplyRateRequest;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.ApplyRateResultDTO;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.CandidateDTO;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.GenerateResultDTO;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.LinkRequest;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.MemberOptionDTO;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.PaymentDTO;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.PaymentRequest;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.PlanDTO;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.PlanRequest;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.PositionCreateRequest;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.PositionDTO;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.PositionPageDTO;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.PositionUpdateRequest;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.ReminderRequest;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.ReminderResultDTO;
import com.fundaro.zodiac.taurus.service.finance.MembershipFeeCalculator.Status;
import com.fundaro.zodiac.taurus.service.finance.MembershipFeeReportService;
import com.fundaro.zodiac.taurus.service.finance.MembershipFeeService;
import com.fundaro.zodiac.taurus.service.impl.FinanceReportService.ReportContent;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * The annual membership fees (docs/membership-fees-spec.md). The finance rule of the security chain already admits
 * only the finance managers; the tenant feature includes the finance among its dependencies.
 */
@RestController
@RequestMapping("/api/finance/membership-fees")
@RequiresTenantFeature(TenantFeature.MEMBERSHIP_FEES)
@PreAuthorize("hasAnyAuthority('ROLE_SUPER_ADMIN','ROLE_ADMIN','ROLE_BOARD','ROLE_TREASURER')")
public class MembershipFeeResource {

    private final MembershipFeeService service;

    private final MembershipFeeReportService reportService;

    public MembershipFeeResource(MembershipFeeService service, MembershipFeeReportService reportService) {
        this.service = service;
        this.reportService = reportService;
    }

    @GetMapping("/plans")
    public ResponseEntity<List<PlanDTO>> plans(AbstractAuthenticationToken token) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.findPlans(token));
    }

    @PostMapping("/plans")
    public ResponseEntity<PlanDTO> createPlan(@Valid @RequestBody PlanRequest request, AbstractAuthenticationToken token) {
        return ResponseEntity.status(201).body(service.createPlan(request, token));
    }

    @PutMapping("/plans/{id}")
    public PlanDTO updatePlan(@PathVariable long id, @Valid @RequestBody PlanRequest request, AbstractAuthenticationToken token) {
        return service.updatePlan(id, request, token);
    }

    @DeleteMapping("/plans/{id}")
    public ResponseEntity<Void> deletePlan(@PathVariable long id, AbstractAuthenticationToken token) {
        service.deletePlan(id, token);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/plans/{id}/positions/generate")
    public GenerateResultDTO generate(@PathVariable long id, AbstractAuthenticationToken token) {
        return service.generatePositions(id, token);
    }

    @GetMapping("/plans/{id}/positions")
    public ResponseEntity<PositionPageDTO> positions(
        @PathVariable long id,
        @RequestParam(required = false) Status status,
        @RequestParam(required = false) Boolean overdue,
        @RequestParam(required = false) Long rateId,
        @RequestParam(required = false) String text,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "50") int size,
        AbstractAuthenticationToken token
    ) {
        return ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .body(service.findPositions(id, status, overdue, rateId, text, page, size, token));
    }

    /** The users without a position in the plan. */
    @GetMapping("/plans/{id}/members")
    public ResponseEntity<List<MemberOptionDTO>> availableMembers(@PathVariable long id, AbstractAuthenticationToken token) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.findAvailableMembers(id, token));
    }

    @PostMapping("/plans/{id}/positions")
    public ResponseEntity<PositionDTO> addPosition(
        @PathVariable long id,
        @Valid @RequestBody PositionCreateRequest request,
        AbstractAuthenticationToken token
    ) {
        return ResponseEntity.status(201).body(service.addPosition(id, request, token));
    }

    @PostMapping("/plans/{id}/positions/rate")
    public ApplyRateResultDTO applyRate(@PathVariable long id, @Valid @RequestBody ApplyRateRequest request, AbstractAuthenticationToken token) {
        return service.applyRate(id, request, token);
    }

    @PatchMapping("/positions/{id}")
    public PositionDTO updatePosition(
        @PathVariable long id,
        @Valid @RequestBody PositionUpdateRequest request,
        AbstractAuthenticationToken token
    ) {
        return service.updatePosition(id, request, token);
    }

    @DeleteMapping("/positions/{id}")
    public ResponseEntity<Void> deletePosition(@PathVariable long id, AbstractAuthenticationToken token) {
        service.deletePosition(id, token);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/payments")
    public ResponseEntity<PaymentDTO> registerPayment(@Valid @RequestBody PaymentRequest request, AbstractAuthenticationToken token) {
        return ResponseEntity.status(201).body(service.registerPayment(request, token));
    }

    @PostMapping("/payments/link")
    public PaymentDTO link(@Valid @RequestBody LinkRequest request, AbstractAuthenticationToken token) {
        return service.linkMovement(request, token);
    }

    /** The positions a movement pays, for its detail in the finance: empty when it pays none. */
    @GetMapping("/payments/movements/{movementId}")
    public ResponseEntity<List<PaymentDTO>> movementPayment(@PathVariable long movementId, AbstractAuthenticationToken token) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.findMovementPayment(movementId, token));
    }

    @DeleteMapping("/payments/movements/{movementId}")
    public ResponseEntity<Void> unlink(@PathVariable long movementId, AbstractAuthenticationToken token) {
        service.unlinkMovement(movementId, token);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/payments/candidates")
    public ResponseEntity<List<CandidateDTO>> candidates(
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
        @RequestParam(required = false) BigDecimal amount,
        @RequestParam(required = false) String text,
        AbstractAuthenticationToken token
    ) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.findCandidates(from, to, amount, text, token));
    }

    @PostMapping("/plans/{id}/reminders")
    public ReminderResultDTO reminders(
        @PathVariable long id,
        @RequestBody(required = false) ReminderRequest request,
        AbstractAuthenticationToken token
    ) {
        return service.sendReminders(id, request, token);
    }

    @GetMapping("/plans/{id}/report")
    public ResponseEntity<byte[]> report(
        @PathVariable long id,
        @RequestParam(defaultValue = "csv") String format,
        AbstractAuthenticationToken token
    ) {
        ReportContent report = reportService.export(id, format, token);
        return ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .contentType(MediaType.parseMediaType(report.mimeType()))
            .header("Content-Disposition", ContentDisposition.attachment().filename(report.fileName()).build().toString())
            .body(report.bytes());
    }
}
