package com.fundaro.zodiac.taurus.service.finance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fundaro.zodiac.taurus.config.ApplicationProperties;
import com.fundaro.zodiac.taurus.domain.enumeration.TenantFeature;
import com.fundaro.zodiac.taurus.repository.CalendarEventsRepository;
import com.fundaro.zodiac.taurus.security.AuthoritiesConstants;
import com.fundaro.zodiac.taurus.service.TenantFeatureService;
import com.fundaro.zodiac.taurus.service.TenantTimeZoneService;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Date;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The selection shared by the dashboard row and the finance tab: the window asked to the database, when the events of
 * the follow-up are left out, and how a row of the query becomes a position. The query itself runs on PostgreSQL in
 * {@code OperationalDashboardIT}.
 */
class EventOpenPositionsTest {

    private final ZonedDateTime now = ZonedDateTime.of(2026, 11, 20, 10, 0, 0, 0, ZoneId.of("Europe/Rome"));
    private CalendarEventsRepository repository;
    private TenantFeatureService features;
    private TenantTimeZoneService timeZones;
    private EventOpenPositions positions;

    @BeforeEach
    void createSelection() {
        repository = mock(CalendarEventsRepository.class);
        features = mock(TenantFeatureService.class);
        timeZones = mock(TenantTimeZoneService.class);
        positions = new EventOpenPositions(repository, new ApplicationProperties(), features, timeZones);
    }

    @Test
    void computesTheWindowsOfTheFinanceTabInTheTimeZoneOfTheTenant() {
        when(timeZones.currentZoneId()).thenReturn(ZoneId.of("Pacific/Auckland"));
        when(repository.findOpenPositions(any(), any(), any(), anyBoolean())).thenReturn(List.of());
        org.mockito.ArgumentCaptor<Date> to = org.mockito.ArgumentCaptor.forClass(Date.class);
        org.mockito.ArgumentCaptor<Date> from = org.mockito.ArgumentCaptor.forClass(Date.class);
        org.mockito.ArgumentCaptor<Date> followUpFrom = org.mockito.ArgumentCaptor.forClass(Date.class);

        positions.findNow(Set.of(AuthoritiesConstants.TREASURER));

        verify(timeZones).currentZoneId();
        verify(repository).findOpenPositions(to.capture(), from.capture(), followUpFrom.capture(), eq(false));
        ZonedDateTime end = to.getValue().toInstant().atZone(ZoneId.of("Pacific/Auckland"));
        assertThat(from.getValue().toInstant()).isEqualTo(end.minusDays(365).toInstant());
        assertThat(followUpFrom.getValue().toInstant()).isEqualTo(end.minusDays(30).toInstant());
    }

    @Test
    void asksTheEventsEndedInTheLookBackWindow() {
        when(repository.findOpenPositions(any(), any(), any(), anyBoolean())).thenReturn(List.of());

        positions.find(now, Set.of(AuthoritiesConstants.TREASURER));

        verify(repository).findOpenPositions(
            Date.from(now.toInstant()),
            Date.from(now.minusDays(365).toInstant()),
            Date.from(now.minusDays(30).toInstant()),
            false
        );
        // The treasurer does not see the follow-up: the feature of the preparation is not even read.
        verifyNoInteractions(features);
    }

    @Test
    void leavesOutTheFollowUpEventsOnlyForWhoSeesTheFollowUp() {
        when(repository.findOpenPositions(any(), any(), any(), anyBoolean())).thenReturn(List.of());
        when(features.isEnabled(TenantFeature.EVENT_PREPARATION)).thenReturn(true, false);

        positions.find(now, Set.of(AuthoritiesConstants.ADMIN));
        verify(repository).findOpenPositions(any(), any(), any(), eq(true));

        positions.find(now, Set.of(AuthoritiesConstants.BOARD));
        verify(repository).findOpenPositions(any(), any(), any(), eq(false));
    }

    @Test
    void keepsOnlyThePositivePartsOfTheRemainingAmounts() {
        Instant end = Instant.parse("2026-10-01T19:00:00Z");
        List<Object[]> rows = List.<Object[]>of(new Object[] { 4L, "Concerto", Timestamp.from(end), new BigDecimal("120.00"), new BigDecimal("-15.00") });
        when(repository.findOpenPositions(any(), any(), any(), anyBoolean())).thenReturn(rows);

        assertThat(positions.find(now, Set.of(AuthoritiesConstants.TREASURER))).containsExactly(
            new EventOpenPositions.Position(4L, "Concerto", end, new BigDecimal("120.00"), BigDecimal.ZERO)
        );
    }

    @Test
    void readsTheEndOfTheEventInEveryTemporalFormOfTheDriver() {
        Instant end = Instant.parse("2026-10-01T19:00:00Z");

        assertThat(EventOpenPositions.instant(end)).isEqualTo(end);
        assertThat(EventOpenPositions.instant(end.atOffset(ZoneOffset.ofHours(2)))).isEqualTo(end);
        assertThat(EventOpenPositions.instant(OffsetDateTime.ofInstant(end, ZoneOffset.UTC).toZonedDateTime())).isEqualTo(end);
        assertThat(EventOpenPositions.instant(Timestamp.from(end))).isEqualTo(end);
        assertThat(EventOpenPositions.instant(LocalDateTime.ofInstant(end, ZoneId.systemDefault()))).isEqualTo(end);
        assertThatThrownBy(() -> EventOpenPositions.instant("2026-10-01")).isInstanceOf(IllegalStateException.class);
    }
}
