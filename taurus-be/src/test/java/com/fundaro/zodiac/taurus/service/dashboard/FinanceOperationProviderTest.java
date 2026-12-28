package com.fundaro.zodiac.taurus.service.dashboard;

import com.fundaro.zodiac.taurus.config.ApplicationProperties;
import com.fundaro.zodiac.taurus.domain.enumeration.TenantFeature;
import com.fundaro.zodiac.taurus.domain.finance.AccountingYearStatus;
import com.fundaro.zodiac.taurus.domain.finance.FinancialMovementNature;
import com.fundaro.zodiac.taurus.repository.finance.FinancialMovementRepository;
import com.fundaro.zodiac.taurus.repository.finance.MembershipFeePositionRepository;
import com.fundaro.zodiac.taurus.repository.projection.FinanceUnreconciledProjection;
import com.fundaro.zodiac.taurus.security.AuthoritiesConstants;
import com.fundaro.zodiac.taurus.service.TenantFeatureService;
import com.fundaro.zodiac.taurus.service.dto.dashboard.DashboardDomain;
import com.fundaro.zodiac.taurus.service.dto.dashboard.DashboardOperationType;
import com.fundaro.zodiac.taurus.service.dto.dashboard.DashboardSeverity;
import com.fundaro.zodiac.taurus.service.dto.dashboard.OperationalItemDTO;
import com.fundaro.zodiac.taurus.service.finance.EventOpenPositions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AbstractAuthenticationToken;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Movimenti ordinari non riconciliati: chi li vede, quale esercizio conta, quando diventano un avviso e come si
 * presentano gli importi in più valute.
 */
class FinanceOperationProviderTest {

    private final ZonedDateTime now = ZonedDateTime.of(2026, 10, 27, 10, 0, 0, 0, ZoneId.of("Europe/Rome"));
    private FinancialMovementRepository repository;
    private FinanceOperationProvider provider;

    @BeforeEach
    void createProvider() {
        repository = mock(FinancialMovementRepository.class);
        provider = new FinanceOperationProvider(repository, new ApplicationProperties());
    }

    @Test
    void membersArchivistsAndExternalUsersRunNoQuery() {
        for (String authority : List.of(AuthoritiesConstants.USER, AuthoritiesConstants.ARCHIVIST, AuthoritiesConstants.USER_EXTERNAL)) {
            assertThat(provider.getOperations(context(authority))).as(authority).isEmpty();
        }
        verifyNoInteractions(repository);
    }

    @Test
    void theTreasurerSeesTheOrdinaryMovementsOfTheOpenYearsAndOfTheCurrentYear() {
        summaries(summary("EUR", 3, "120.50", LocalDate.of(2026, 10, 20)));

        OperationalItemDTO item = provider.getOperations(context(AuthoritiesConstants.TREASURER)).get(0);

        // Trasferimenti e aperture restano fuori perché si chiede soltanto la natura ORDINARY.
        verify(repository).summarizeUnreconciled(
            FinancialMovementNature.ORDINARY,
            AccountingYearStatus.OPEN,
            LocalDate.of(2026, 1, 1),
            LocalDate.of(2026, 10, 27)
        );
        assertThat(item.type()).isEqualTo(DashboardOperationType.FINANCE_MOVEMENTS_UNRECONCILED);
        assertThat(item.domain()).isEqualTo(DashboardDomain.FINANCE);
        assertThat(item.count()).isEqualTo(3);
        assertThat(item.targetPath()).isEqualTo("/finance?section=movements&reconciled=false");
        assertThat(item.dueAt()).isEqualTo(LocalDate.of(2026, 10, 20).atStartOfDay(now.getZone()));
    }

    @Test
    void neverAddsAmountsOfDifferentCurrencies() {
        summaries(summary("CHF", 1, "10.00", LocalDate.of(2026, 10, 1)), summary("EUR", 2, "1234.56", LocalDate.of(2026, 10, 2)));

        OperationalItemDTO item = provider.getOperations(context(AuthoritiesConstants.ADMIN)).get(0);

        assertThat(item.count()).isEqualTo(3);
        assertThat(item.description()).startsWith("Importo complessivo: ").contains("; ").contains("CHF").contains("€");
        assertThat(item.description()).contains("1.234,56").contains("10,00");
    }

    @Test
    void becomesAWarningOnlyAfterTheConfiguredDays() {
        summaries(summary("EUR", 1, "10.00", now.toLocalDate().minusDays(30)));
        assertThat(provider.getOperations(context(AuthoritiesConstants.ADMIN)).get(0).severity()).isEqualTo(DashboardSeverity.INFO);

        summaries(summary("EUR", 1, "10.00", now.toLocalDate().minusDays(31)));
        assertThat(provider.getOperations(context(AuthoritiesConstants.ADMIN)).get(0).severity()).isEqualTo(DashboardSeverity.WARNING);
    }

    @Test
    void producesNoRowWithoutUnreconciledMovements() {
        summaries();

        assertThat(provider.getOperations(context(AuthoritiesConstants.SUPER_ADMIN))).isEmpty();
    }

    @Test
    void neverExposesDescriptionsOrCounterparties() {
        summaries(summary("EUR", 1, "10.00", LocalDate.of(2026, 10, 1)));

        OperationalItemDTO item = provider.getOperations(context(AuthoritiesConstants.TREASURER)).get(0);

        // La proiezione porta solo valuta, numero, totale e data più vecchia: la riga non può nominare un movimento.
        assertThat(item.title()).isEqualTo("Movimenti da riconciliare");
        assertThat(item.relatedCount()).isNull();
    }

    @Test
    void theTreasurerSeesTheEventsToSettleWithTotalsAndTheOldestEvent() {
        EventOpenPositions positions = openPositions(
            position(1, "Concerto di Natale", now.minusDays(45), "1200.00", "0"),
            position(2, "Festa patronale", now.minusDays(3), "0", "350.00")
        );

        OperationalItemDTO item = provider.getOperations(context(AuthoritiesConstants.TREASURER)).get(0);

        verify(positions).find(eq(now), eq(Set.of(AuthoritiesConstants.TREASURER)));
        assertThat(item.type()).isEqualTo(DashboardOperationType.FINANCE_EVENTS_OPEN);
        assertThat(item.key()).isEqualTo("FINANCE_EVENTS_OPEN");
        assertThat(item.domain()).isEqualTo(DashboardDomain.FINANCE);
        assertThat(item.count()).isEqualTo(2);
        assertThat(item.title()).isEqualTo("Eventi con importi da saldare");
        assertThat(spaced(item.description())).isEqualTo(
            "Da incassare: 1.200,00 €; da pagare: 350,00 €. Il più vecchio è “Concerto di Natale” del "
                + now.minusDays(45).format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy")) + "."
        );
        assertThat(item.dueAt()).isEqualTo(now.minusDays(45));
        assertThat(item.severity()).isEqualTo(DashboardSeverity.WARNING);
        assertThat(item.actionLabel()).isEqualTo("Apri eventi");
        assertThat(item.targetPath()).isEqualTo("/finance?tab=events&attention=open-positions");
    }

    @Test
    void omitsAZeroPartAndNamesTheOnlyEvent() {
        openPositions(position(7, "Saggio", now.minusDays(2), "80.00", "0"));

        OperationalItemDTO item = provider.getOperations(context(AuthoritiesConstants.ADMIN)).get(0);

        assertThat(spaced(item.description())).startsWith("Da incassare: 80,00 €. L’evento è “Saggio” del ").doesNotContain("da pagare");
    }

    @Test
    void theEventsToSettleBecomeAWarningOnlyAfterTheConfiguredDays() {
        openPositions(position(1, "A", now.minusDays(30), "1.00", "0"));
        assertThat(provider.getOperations(context(AuthoritiesConstants.ADMIN)).get(0).severity()).isEqualTo(DashboardSeverity.INFO);

        openPositions(position(1, "A", now.minusDays(30).minusMinutes(1), "1.00", "0"));
        assertThat(provider.getOperations(context(AuthoritiesConstants.ADMIN)).get(0).severity()).isEqualTo(DashboardSeverity.WARNING);
    }

    @Test
    void withoutTheCalendarTheEventsToSettleRunNoQuery() {
        EventOpenPositions positions = openPositions(position(1, "A", now.minusDays(2), "1.00", "0"));
        TenantFeatureService features = mock(TenantFeatureService.class);
        when(features.isEnabled(TenantFeature.CALENDAR)).thenReturn(false);
        provider.setTenantFeatureService(features);

        assertThat(provider.getOperations(context(AuthoritiesConstants.TREASURER))).isEmpty();
        verifyNoInteractions(positions);
    }

    @Test
    void noEventToSettleProducesNoRowAndOtherRolesRunNoQuery() {
        EventOpenPositions positions = openPositions();

        assertThat(provider.getOperations(context(AuthoritiesConstants.TREASURER))).isEmpty();
        for (String authority : List.of(AuthoritiesConstants.USER, AuthoritiesConstants.ARCHIVIST, AuthoritiesConstants.USER_EXTERNAL)) {
            assertThat(provider.getOperations(context(authority))).as(authority).isEmpty();
        }
        verify(positions, org.mockito.Mockito.times(1)).find(any(), any());
    }

    /** The Italian currency format puts a non-breaking space before the euro sign. */
    private static String spaced(String value) {
        return value.replace('\u00a0', ' ').replace('\u202f', ' ');
    }

    @Test
    void theTreasurerSeesTheOverdueFeesOnlyWithTheFeature() {
        summaries();
        MembershipFeePositionRepository fees = mock(MembershipFeePositionRepository.class);
        TenantFeatureService features = mock(TenantFeatureService.class);
        provider.setFeePositionRepository(fees);
        provider.setTenantFeatureService(features);
        List<Object[]> overdue = List.<Object[]>of(new Object[] { 3L, LocalDate.of(2026, 3, 31) });
        when(fees.summarizeOverdue(LocalDate.of(2026, 10, 27))).thenReturn(overdue);

        assertThat(provider.getOperations(context(AuthoritiesConstants.TREASURER))).isEmpty();
        verifyNoInteractions(fees);

        when(features.isEnabled(TenantFeature.MEMBERSHIP_FEES)).thenReturn(true);
        OperationalItemDTO item = provider.getOperations(context(AuthoritiesConstants.TREASURER)).getFirst();

        assertThat(item.type()).isEqualTo(DashboardOperationType.MEMBERSHIP_FEES_OVERDUE);
        assertThat(item.domain()).isEqualTo(DashboardDomain.FINANCE);
        assertThat(item.severity()).isEqualTo(DashboardSeverity.WARNING);
        assertThat(item.count()).isEqualTo(3);
        assertThat(item.title()).isEqualTo("Quote associative scadute");
        assertThat(item.description()).isEqualTo("3 posizioni sono ancora da versare; la scadenza più vecchia è del 31/03/2026.");
        assertThat(item.targetPath()).isEqualTo("/finance?tab=fees&attention=overdue");

        List<Object[]> none = List.<Object[]>of(new Object[] { 0L, null });
        when(fees.summarizeOverdue(any())).thenReturn(none);
        assertThat(provider.getOperations(context(AuthoritiesConstants.TREASURER))).isEmpty();
    }

    private EventOpenPositions openPositions(EventOpenPositions.Position... values) {
        EventOpenPositions positions = mock(EventOpenPositions.class);
        when(positions.find(any(), any())).thenReturn(List.of(values));
        provider.setEventOpenPositions(positions);
        return positions;
    }

    private static EventOpenPositions.Position position(long id, String name, ZonedDateTime end, String toCollect, String toPay) {
        Instant instant = end.toInstant();
        return new EventOpenPositions.Position(id, name, instant, new BigDecimal(toCollect), new BigDecimal(toPay));
    }

    private void summaries(FinanceUnreconciledProjection... values) {
        when(repository.summarizeUnreconciled(any(), any(), any(), any())).thenReturn(List.of(values));
    }

    private static FinanceUnreconciledProjection summary(String currency, long count, String total, LocalDate oldest) {
        FinanceUnreconciledProjection value = mock(FinanceUnreconciledProjection.class);
        when(value.getCurrency()).thenReturn(currency);
        when(value.getMovementCount()).thenReturn(count);
        when(value.getTotalAmount()).thenReturn(new BigDecimal(total));
        when(value.getOldestBookingDate()).thenReturn(oldest);
        return value;
    }

    private DashboardRequestContext context(String authority) {
        return new DashboardRequestContext("subject", Set.of(authority), now, now.getZone(), mock(AbstractAuthenticationToken.class));
    }
}
