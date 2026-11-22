package com.fundaro.zodiac.taurus.service.finance;

import com.fundaro.zodiac.taurus.config.ApplicationProperties;
import com.fundaro.zodiac.taurus.domain.enumeration.TenantFeature;
import com.fundaro.zodiac.taurus.repository.CalendarEventsRepository;
import com.fundaro.zodiac.taurus.security.RoleGroups;
import com.fundaro.zodiac.taurus.service.TenantFeatureService;
import com.fundaro.zodiac.taurus.service.TenantTimeZoneService;
import com.fundaro.zodiac.taurus.service.dashboard.CalendarOperationProvider;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.Collection;
import java.util.Date;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * The events with an amount still to collect or to pay, counted by the dashboard row {@code FINANCE_EVENTS_OPEN} and
 * listed by the finance page opened from it: both read the same selection, so the list always matches the count.
 */
@Service
public class EventOpenPositions {

    /** The value of {@code attention} that opens the finance events already filtered. */
    public static final String ATTENTION = "open-positions";

    private final CalendarEventsRepository repository;
    private final ApplicationProperties.DashboardProperties properties;
    private final TenantFeatureService tenantFeatureService;
    private final TenantTimeZoneService timeZoneService;

    public EventOpenPositions(
        CalendarEventsRepository repository,
        ApplicationProperties applicationProperties,
        TenantFeatureService tenantFeatureService,
        TenantTimeZoneService timeZoneService
    ) {
        this.repository = repository;
        this.properties = applicationProperties.getDashboard();
        this.tenantFeatureService = tenantFeatureService;
        this.timeZoneService = timeZoneService;
    }

    /** One event of the selection, with the positive parts of its remaining amounts. */
    public record Position(long eventId, String eventName, Instant endDate, BigDecimal toCollect, BigDecimal toPay) {}

    /**
     * The events counted for a caller with these authorities, oldest end first. Who also sees the follow-up row of the
     * preparation does not receive the events that row already counts.
     */
    public List<Position> find(ZonedDateTime now, Collection<String> authorities) {
        boolean deduplicate = followUpVisible(authorities);
        return repository
            .findOpenPositions(
                Date.from(now.toInstant()),
                Date.from(now.minusDays(properties.getFinanceEventLookBackDays()).toInstant()),
                Date.from(now.minusDays(CalendarOperationProvider.FOLLOW_UP_DAYS).toInstant()),
                deduplicate
            )
            .stream()
            .map(EventOpenPositions::position)
            .toList();
    }

    /**
     * The selection at this moment in the time zone of the tenant, where the dashboard row computes its windows: the
     * finance tab opened from the row starts from the same instants, also across a change of daylight saving time.
     */
    public List<Position> findNow(Collection<String> authorities) {
        return find(ZonedDateTime.now(timeZoneService.currentZoneId()), authorities);
    }

    /** The follow-up row is shown to the tenant managers when the preparation of the events is on. */
    boolean followUpVisible(Collection<String> authorities) {
        return Arrays.stream(RoleGroups.tenantManagers()).anyMatch(authorities::contains)
            && tenantFeatureService.isEnabled(TenantFeature.EVENT_PREPARATION);
    }

    private static Position position(Object[] row) {
        return new Position(
            ((Number) row[0]).longValue(),
            (String) row[1],
            instant(row[2]),
            positive((BigDecimal) row[3]),
            positive((BigDecimal) row[4])
        );
    }

    private static BigDecimal positive(BigDecimal value) {
        return value == null || value.signum() < 0 ? BigDecimal.ZERO : value;
    }

    /** The driver returns the end of the event with the type of the column: every temporal form becomes an instant. */
    static Instant instant(Object value) {
        return switch (value) {
            case Instant instant -> instant;
            case OffsetDateTime offset -> offset.toInstant();
            case ZonedDateTime zoned -> zoned.toInstant();
            case LocalDateTime local -> local.atZone(ZoneId.systemDefault()).toInstant();
            case Date date -> date.toInstant();
            default -> throw new IllegalStateException("Unsupported event end " + value.getClass().getName());
        };
    }
}
