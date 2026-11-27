package com.fundaro.zodiac.taurus.service.dashboard;

import com.fundaro.zodiac.taurus.config.ApplicationProperties;
import com.fundaro.zodiac.taurus.domain.enumeration.TenantFeature;
import com.fundaro.zodiac.taurus.domain.finance.AccountingYearStatus;
import com.fundaro.zodiac.taurus.domain.finance.FinancialMovementNature;
import com.fundaro.zodiac.taurus.repository.finance.FinancialMovementRepository;
import com.fundaro.zodiac.taurus.repository.finance.MembershipFeePositionRepository;
import com.fundaro.zodiac.taurus.repository.projection.FinanceUnreconciledProjection;
import com.fundaro.zodiac.taurus.security.RoleGroups;
import com.fundaro.zodiac.taurus.service.TenantFeatureService;
import com.fundaro.zodiac.taurus.service.dto.dashboard.DashboardDomain;
import com.fundaro.zodiac.taurus.service.dto.dashboard.DashboardOperationType;
import com.fundaro.zodiac.taurus.service.dto.dashboard.DashboardSeverity;
import com.fundaro.zodiac.taurus.service.dto.dashboard.OperationalItemDTO;
import com.fundaro.zodiac.taurus.service.finance.EventOpenPositions;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.time.ZonedDateTime;
import java.util.Currency;
import java.util.List;
import java.util.Locale;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class FinanceOperationProvider implements DashboardOperationProvider {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private final FinancialMovementRepository repository;
    private final ApplicationProperties.DashboardProperties properties;
    private EventOpenPositions eventOpenPositions;
    private TenantFeatureService tenantFeatureService;
    private MembershipFeePositionRepository feePositionRepository;

    public FinanceOperationProvider(FinancialMovementRepository repository, ApplicationProperties applicationProperties) {
        this.repository = repository;
        this.properties = applicationProperties.getDashboard();
    }

    @Autowired(required = false)
    void setEventOpenPositions(EventOpenPositions value) {
        eventOpenPositions = value;
    }

    @Autowired(required = false)
    void setTenantFeatureService(TenantFeatureService value) {
        tenantFeatureService = value;
    }

    @Autowired(required = false)
    void setFeePositionRepository(MembershipFeePositionRepository value) {
        feePositionRepository = value;
    }

    @Override
    public DashboardDomain domain() {
        return DashboardDomain.FINANCE;
    }

    @Override
    @Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
    public List<OperationalItemDTO> getOperations(DashboardRequestContext context) {
        if (!context.hasAnyAuthority(RoleGroups.financeManagers())) {
            return List.of();
        }
        List<OperationalItemDTO> result = new ArrayList<>();
        unreconciled(context).ifPresent(result::add);
        openEvents(context).ifPresent(result::add);
        overdueFees(context).ifPresent(result::add);
        return result;
    }

    private java.util.Optional<OperationalItemDTO> unreconciled(DashboardRequestContext context) {
        LocalDate today = context.generatedAt().toLocalDate();
        List<FinanceUnreconciledProjection> summaries = repository.summarizeUnreconciled(
            FinancialMovementNature.ORDINARY,
            AccountingYearStatus.OPEN,
            today.withDayOfYear(1),
            today
        );
        long count = summaries.stream().mapToLong(FinanceUnreconciledProjection::getMovementCount).sum();
        if (count == 0) return java.util.Optional.empty();
        LocalDate oldest = summaries.stream()
            .map(FinanceUnreconciledProjection::getOldestBookingDate)
            .filter(java.util.Objects::nonNull)
            .min(LocalDate::compareTo)
            .orElse(today);
        DashboardSeverity severity = oldest.isBefore(today.minusDays(properties.getFinanceUnreconciledWarningDays()))
            ? DashboardSeverity.WARNING
            : DashboardSeverity.INFO;
        String totals = summaries.stream()
            .map(value -> formatAmount(value.getTotalAmount(), value.getCurrency()))
            .collect(java.util.stream.Collectors.joining("; "));
        ZonedDateTime dueAt = oldest.atStartOfDay(context.zoneId());
        return java.util.Optional.of(new OperationalItemDTO(
            DashboardOperationType.FINANCE_MOVEMENTS_UNRECONCILED.name(),
            DashboardOperationType.FINANCE_MOVEMENTS_UNRECONCILED,
            DashboardDomain.FINANCE,
            severity,
            count,
            null,
            "Movimenti da riconciliare",
            "Importo complessivo: " + totals + ".",
            dueAt,
            "Verifica movimenti",
            "/finance?section=movements&reconciled=false"
        ));
    }

    /**
     * Events ended with an amount still to collect or to pay. The economics of the events need the calendar as well as
     * the finance, like the events tab of the finance page.
     */
    private java.util.Optional<OperationalItemDTO> openEvents(DashboardRequestContext context) {
        if (eventOpenPositions == null || tenantFeatureService != null && !tenantFeatureService.isEnabled(TenantFeature.CALENDAR))
            return java.util.Optional.empty();
        List<EventOpenPositions.Position> positions = eventOpenPositions.find(context.generatedAt(), context.authorities());
        if (positions.isEmpty()) return java.util.Optional.empty();
        EventOpenPositions.Position oldest = positions.getFirst();
        BigDecimal toCollect = positions.stream().map(EventOpenPositions.Position::toCollect).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal toPay = positions.stream().map(EventOpenPositions.Position::toPay).reduce(BigDecimal.ZERO, BigDecimal::add);
        List<String> amounts = new ArrayList<>();
        if (toCollect.signum() > 0) amounts.add("da incassare: " + formatAmount(toCollect, "EUR"));
        if (toPay.signum() > 0) amounts.add("da pagare: " + formatAmount(toPay, "EUR"));
        String totals = String.join("; ", amounts);
        ZonedDateTime oldestEnd = oldest.endDate().atZone(context.zoneId());
        String event = "“" + oldest.eventName() + "” del " + DATE.format(oldestEnd);
        String description = Character.toUpperCase(totals.charAt(0)) + totals.substring(1) + ". "
            + (positions.size() == 1 ? "L’evento è " : "Il più vecchio è ") + event + ".";
        DashboardSeverity severity = oldestEnd.isBefore(context.generatedAt().minusDays(properties.getFinanceEventWarningDays()))
            ? DashboardSeverity.WARNING
            : DashboardSeverity.INFO;
        return java.util.Optional.of(new OperationalItemDTO(
            DashboardOperationType.FINANCE_EVENTS_OPEN.name(),
            DashboardOperationType.FINANCE_EVENTS_OPEN,
            DashboardDomain.FINANCE,
            severity,
            positions.size(),
            null,
            "Eventi con importi da saldare",
            description,
            oldestEnd,
            "Apri eventi",
            "/finance?tab=events&attention=open-positions"
        ));
    }

    /**
     * The membership fee positions still to pay after the due date of their plan (docs/membership-fees-spec.md): one
     * aggregate query, only with the fees enabled.
     */
    private java.util.Optional<OperationalItemDTO> overdueFees(DashboardRequestContext context) {
        if (feePositionRepository == null || tenantFeatureService == null || !tenantFeatureService.isEnabled(TenantFeature.MEMBERSHIP_FEES))
            return java.util.Optional.empty();
        LocalDate today = context.generatedAt().toLocalDate();
        List<Object[]> rows = feePositionRepository.summarizeOverdue(today);
        Object[] row = rows.isEmpty() ? null : rows.getFirst();
        long count = row == null || row[0] == null ? 0 : ((Number) row[0]).longValue();
        if (count == 0) return java.util.Optional.empty();
        LocalDate oldest = row[1] instanceof LocalDate value ? value : today;
        return java.util.Optional.of(new OperationalItemDTO(
            DashboardOperationType.MEMBERSHIP_FEES_OVERDUE.name(),
            DashboardOperationType.MEMBERSHIP_FEES_OVERDUE,
            DashboardDomain.FINANCE,
            DashboardSeverity.WARNING,
            count,
            null,
            "Quote associative scadute",
            count == 1
                ? "Una posizione è ancora da versare: la scadenza era il " + DATE.format(oldest) + "."
                : count + " posizioni sono ancora da versare; la scadenza più vecchia è del " + DATE.format(oldest) + ".",
            oldest.atStartOfDay(context.zoneId()),
            "Apri quote",
            "/finance?tab=fees&attention=overdue"
        ));
    }

    private static String formatAmount(BigDecimal amount, String currencyCode) {
        NumberFormat formatter = NumberFormat.getCurrencyInstance(Locale.ITALY);
        formatter.setCurrency(Currency.getInstance(currencyCode));
        return formatter.format(amount == null ? BigDecimal.ZERO : amount);
    }
}
