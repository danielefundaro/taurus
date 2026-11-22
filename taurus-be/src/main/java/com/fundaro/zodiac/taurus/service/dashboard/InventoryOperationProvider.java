package com.fundaro.zodiac.taurus.service.dashboard;

import com.fundaro.zodiac.taurus.config.ApplicationProperties;
import com.fundaro.zodiac.taurus.domain.inventory.InventoryAssignmentStatus;
import com.fundaro.zodiac.taurus.domain.inventory.InventoryErasureStatus;
import com.fundaro.zodiac.taurus.domain.inventory.InventoryReturnStatus;
import com.fundaro.zodiac.taurus.domain.inventory.InventoryIssueSeverity;
import com.fundaro.zodiac.taurus.domain.inventory.InventoryIssueStatus;
import com.fundaro.zodiac.taurus.domain.enumeration.TenantFeature;
import com.fundaro.zodiac.taurus.repository.inventory.InventoryAssignmentDecisionRepository;
import com.fundaro.zodiac.taurus.repository.inventory.InventoryAssignmentRepository;
import com.fundaro.zodiac.taurus.repository.inventory.InventoryErasureRequestRepository;
import com.fundaro.zodiac.taurus.repository.inventory.InventoryReturnRepository;
import com.fundaro.zodiac.taurus.repository.inventory.InventoryIssueReportRepository;
import com.fundaro.zodiac.taurus.repository.projection.InventoryErasureSummaryProjection;
import com.fundaro.zodiac.taurus.repository.projection.InventoryExpirationProjection;
import com.fundaro.zodiac.taurus.security.RoleGroups;
import com.fundaro.zodiac.taurus.service.dto.dashboard.DashboardDomain;
import com.fundaro.zodiac.taurus.service.dto.dashboard.DashboardOperationType;
import com.fundaro.zodiac.taurus.service.dto.dashboard.DashboardSeverity;
import com.fundaro.zodiac.taurus.service.dto.dashboard.OperationalItemDTO;
import com.fundaro.zodiac.taurus.service.TenantFeatureService;
import com.fundaro.zodiac.taurus.service.signature.LoanSheetSignatureService;

import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class InventoryOperationProvider implements DashboardOperationProvider {

    private static final List<InventoryAssignmentStatus> OUTSTANDING = List.of(
        InventoryAssignmentStatus.ACTIVE,
        InventoryAssignmentStatus.PARTIALLY_RETURNED
    );
    private final InventoryAssignmentRepository assignmentRepository;
    private final InventoryAssignmentDecisionRepository decisionRepository;
    private final InventoryReturnRepository returnRepository;
    private final ApplicationProperties.DashboardProperties properties;
    private final InventoryIssueReportRepository issueRepository;
    private final ApplicationProperties.QrProperties qrProperties;
    private TenantFeatureService tenantFeatureService;
    private LoanSheetSignatureService signatureService;
    private InventoryErasureRequestRepository erasureRepository;

    public InventoryOperationProvider(
        InventoryAssignmentRepository assignmentRepository,
        InventoryAssignmentDecisionRepository decisionRepository,
        InventoryReturnRepository returnRepository,
        ApplicationProperties applicationProperties,
        InventoryIssueReportRepository issueRepository
    ) {
        this.assignmentRepository = assignmentRepository;
        this.decisionRepository = decisionRepository;
        this.returnRepository = returnRepository;
        this.properties = applicationProperties.getDashboard();
        this.qrProperties = applicationProperties.getInventory().getQr();
        this.issueRepository = issueRepository;
    }

    @Autowired
    void setTenantFeatureService(TenantFeatureService value) {
        tenantFeatureService = value;
    }

    @Autowired
    void setSignatureService(LoanSheetSignatureService value) {
        signatureService = value;
    }

    @Autowired(required = false)
    void setErasureRepository(InventoryErasureRequestRepository value) {
        erasureRepository = value;
    }

    @Override
    public DashboardDomain domain() {
        return DashboardDomain.INVENTORY;
    }

    @Override
    @Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
    public List<OperationalItemDTO> getOperations(DashboardRequestContext context) {
        List<OperationalItemDTO> result = new ArrayList<>();
        boolean administrator = context.hasAnyAuthority(RoleGroups.tenantManagers());
        if (administrator && qrProperties.isEnabled()
            && (tenantFeatureService == null || tenantFeatureService.isEnabled(TenantFeature.INVENTORY_QR)))
            addIssues(result);
        long pendingDecisions = administrator
            ? decisionRepository.countPendingCurrentRevisions(OUTSTANDING)
            : decisionRepository.countPendingCurrentRevisionsForUser(context.subject(), OUTSTANDING);
        if (pendingDecisions > 0) {
            DashboardOperationType type = administrator
                ? DashboardOperationType.INVENTORY_DECISIONS_PENDING
                : DashboardOperationType.INVENTORY_DECISION_REQUIRED;
            result.add(item(
                type,
                DashboardSeverity.WARNING,
                pendingDecisions,
                administrator ? "Prese visione da verificare" : "Presa visione richiesta",
                administrator ? "Assegnazioni ancora senza una decisione dell’assegnatario." : "Accetta o rifiuta la revisione corrente delle tue assegnazioni.",
                null,
                administrator ? "Verifica" : "Decidi",
                administrator ? "/inventory?attention=pending-decisions" : "/inventory?view=mine&attention=pending-decisions"
            ));
        }
        addSignatures(context, result);
        if (administrator) {
            long pendingReturns = returnRepository.countByDeletedFalseAndStatus(InventoryReturnStatus.REQUESTED);
            if (pendingReturns > 0) {
                result.add(item(
                    DashboardOperationType.INVENTORY_RETURNS_PENDING,
                    DashboardSeverity.WARNING,
                    pendingReturns,
                    "Riconsegne da verificare",
                    "Richieste di riconsegna in attesa di chiusura amministrativa.",
                    null,
                    "Verifica",
                    "/inventory?attention=pending-returns"
                ));
            }
        }
        addExpiring(context, administrator, result);
        if (administrator) addErasures(context, result);
        return result;
    }

    /**
     * Erasure requests of people who still hold material: only their number and the date of the oldest, never who
     * asked. The threshold reminds the one-month term of the GDPR ahead of time; it is not a compliance check.
     */
    private void addErasures(DashboardRequestContext context, List<OperationalItemDTO> result) {
        if (erasureRepository == null) return;
        InventoryErasureSummaryProjection summary = erasureRepository.summarizeByStatus(InventoryErasureStatus.PENDING_INVENTORY_RESOLUTION);
        if (summary == null || summary.getRequestCount() == 0 || summary.getOldestRequestedAt() == null) return;
        ZonedDateTime oldest = summary.getOldestRequestedAt().withZoneSameInstant(context.zoneId());
        DashboardSeverity severity = oldest.isBefore(context.generatedAt().minusDays(properties.getInventoryErasureWarningDays()))
            ? DashboardSeverity.DANGER
            : DashboardSeverity.WARNING;
        result.add(item(
            DashboardOperationType.INVENTORY_ERASURES_PENDING,
            severity,
            summary.getRequestCount(),
            "Cancellazioni in attesa di riconsegna",
            (summary.getRequestCount() == 1 ? "La richiesta è del " : "La richiesta più vecchia è del ")
                + DateTimeFormatter.ofPattern("dd/MM/yyyy").format(oldest) + ".",
            oldest,
            "Gestisci",
            "/inventory?attention=erasure-requests"
        ));
    }

    /**
     * Acts of the loan sheets waiting for the user, administrators included when they sign for the association: they
     * are signed from the box of the signatures in the personal inventory.
     */
    private void addSignatures(DashboardRequestContext context, List<OperationalItemDTO> result) {
        if (signatureService == null) return;
        if (tenantFeatureService != null && !tenantFeatureService.isEnabled(TenantFeature.INVENTORY_SIGNATURE)) return;
        long acts = signatureService.countAwaitingUser(context.subject());
        if (acts == 0) return;
        result.add(item(
            DashboardOperationType.INVENTORY_SIGNATURE_REQUIRED,
            DashboardSeverity.WARNING,
            acts,
            "Firma richiesta",
            acts == 1 ? "Un atto dei fogli di affidamento attende la tua firma." : acts + " atti dei fogli di affidamento attendono la tua firma.",
            null,
            "Firma",
            "/inventory?view=mine"
        ));
    }

    private void addIssues(List<OperationalItemDTO> result) {
        List<InventoryIssueStatus> open = List.of(InventoryIssueStatus.OPEN, InventoryIssueStatus.ACKNOWLEDGED);
        long unsafe = issueRepository.countBySeverityAndStatusInAndDeletedFalse(InventoryIssueSeverity.UNSAFE, open);
        if (unsafe > 0)
            result.add(item(DashboardOperationType.INVENTORY_UNSAFE_ISSUES, DashboardSeverity.DANGER, unsafe,
                "Guasti non sicuri", "Segnalazioni che bloccano prudenzialmente nuove assegnazioni.", null, "Verifica", "/inventory?attention=issues-unsafe"));
        long limiting = issueRepository.countBySeverityAndStatusInAndDeletedFalse(InventoryIssueSeverity.LIMITING, open);
        if (limiting > 0)
            result.add(item(DashboardOperationType.INVENTORY_LIMITING_ISSUES, DashboardSeverity.WARNING, limiting,
                "Guasti limitanti", "Segnalazioni che richiedono una valutazione amministrativa.", null, "Verifica", "/inventory?attention=issues-limiting"));
    }

    private void addExpiring(DashboardRequestContext context, boolean administrator, List<OperationalItemDTO> result) {
        LocalDate today = context.generatedAt().toLocalDate();
        InventoryExpirationProjection summary = assignmentRepository.summarizeExpiring(
            OUTSTANDING,
            today,
            today.plusDays(properties.getInventoryExpirationLookAheadDays()),
            administrator ? null : context.subject()
        );
        if (summary == null || summary.getAssignmentCount() == 0 || summary.getEarliestExpirationDate() == null) return;
        DashboardSeverity severity;
        if (summary.getOverdueCount() > 0) severity = DashboardSeverity.DANGER;
        else if (!summary.getEarliestExpirationDate().isAfter(today.plusDays(properties.getInventoryWarningDays()))) {
            severity = DashboardSeverity.WARNING;
        } else severity = DashboardSeverity.INFO;
        ZonedDateTime dueAt = summary.getEarliestExpirationDate().atStartOfDay(context.zoneId());
        String description = summary.getOverdueCount() > 0
            ? summary.getOverdueCount() + (summary.getOverdueCount() == 1 ? " assegnazione è scaduta." : " assegnazioni sono scadute.")
            : "La prima assegnazione scade il " + summary.getEarliestExpirationDate() + ".";
        result.add(item(
            DashboardOperationType.INVENTORY_ASSIGNMENTS_EXPIRING,
            severity,
            summary.getAssignmentCount(),
            "Assegnazioni in scadenza",
            description,
            dueAt,
            "Apri inventario",
            administrator ? "/inventory?attention=expiring" : "/inventory?view=mine&attention=expiring"
        ));
    }

    private static OperationalItemDTO item(
        DashboardOperationType type,
        DashboardSeverity severity,
        long count,
        String title,
        String description,
        ZonedDateTime dueAt,
        String actionLabel,
        String targetPath
    ) {
        return new OperationalItemDTO(type.name(), type, DashboardDomain.INVENTORY, severity, count, null, title, description, dueAt, actionLabel, targetPath);
    }
}
