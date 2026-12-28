package com.fundaro.zodiac.taurus.service.attendance;

import com.fundaro.zodiac.taurus.config.ApplicationProperties;
import com.fundaro.zodiac.taurus.domain.CalendarEventAvailability.Availability;
import com.fundaro.zodiac.taurus.domain.convocation.ConvocationMember;
import com.fundaro.zodiac.taurus.domain.convocation.ConvocationMode;
import com.fundaro.zodiac.taurus.domain.convocation.PastMember;
import com.fundaro.zodiac.taurus.domain.enumeration.StateEnum;
import com.fundaro.zodiac.taurus.domain.enumeration.TenantFeature;
import com.fundaro.zodiac.taurus.multitenancy.TenantContext;
import com.fundaro.zodiac.taurus.repository.attendance.AttendanceStatisticsRepository;
import com.fundaro.zodiac.taurus.repository.attendance.AttendanceStatisticsRepository.EventRow;
import com.fundaro.zodiac.taurus.security.RoleGroups;
import com.fundaro.zodiac.taurus.security.SecurityUtils;
import com.fundaro.zodiac.taurus.service.TenantFeatureService;
import com.fundaro.zodiac.taurus.service.TenantTimeZoneService;
import com.fundaro.zodiac.taurus.service.attendance.AttendanceEvent.Participation;
import com.fundaro.zodiac.taurus.service.attendance.AttendanceEvent.PlayedInstrument;
import com.fundaro.zodiac.taurus.service.attendance.AttendanceStatisticsMetrics.View;
import com.fundaro.zodiac.taurus.service.convocation.EventAudienceResolver;
import com.fundaro.zodiac.taurus.service.dto.attendance.AttendanceStatisticsDtos.Coverage;
import com.fundaro.zodiac.taurus.service.dto.attendance.AttendanceStatisticsDtos.EventType;
import com.fundaro.zodiac.taurus.service.dto.attendance.AttendanceStatisticsDtos.GroupBy;
import com.fundaro.zodiac.taurus.service.dto.attendance.AttendanceStatisticsDtos.Indicators;
import com.fundaro.zodiac.taurus.service.dto.attendance.AttendanceStatisticsDtos.Overview;
import com.fundaro.zodiac.taurus.service.dto.attendance.AttendanceStatisticsDtos.PersonEvent;
import com.fundaro.zodiac.taurus.service.dto.attendance.AttendanceStatisticsDtos.PersonStatistics;
import com.fundaro.zodiac.taurus.service.dto.attendance.AttendanceStatisticsDtos.Row;
import com.fundaro.zodiac.taurus.service.dto.attendance.AttendanceStatisticsDtos.StatisticsRequest;
import com.fundaro.zodiac.taurus.service.dto.attendance.AttendanceStatisticsDtos.UncoveredEvent;
import com.fundaro.zodiac.taurus.service.eventpreparation.PreparationHashes;
import com.fundaro.zodiac.taurus.web.rest.errors.RequestAlertException;

import java.text.Collator;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * How much the members answer, take part and keep their word, counted from what the calendar already records
 * (docs/attendance-statistics-spec.md). Each request reads the events of the period and the rows about people with a fixed
 * number of queries and counts in memory, so the rule of who was expected stays the one of {@link EventAudienceResolver}.
 */
@Service
@Transactional(readOnly = true)
public class AttendanceStatisticsService {
    private static final Logger LOG = LoggerFactory.getLogger(AttendanceStatisticsService.class);
    private static final String ENTITY = "attendanceStatistics";
    private static final Set<StateEnum> PUBLISHED = Set.of(StateEnum.COMPLETE, StateEnum.PUBLIC);
    private static final int MAX_PAGE_SIZE = 200;

    /** The columns a list of members can be sorted by, besides the name. */
    private static final Map<String, Function<Indicators, Comparable<?>>> SORTS = Map.ofEntries(
        Map.entry("expected", Indicators::expected),
        Map.entry("answers", Indicators::answers),
        Map.entry("responseRate", Indicators::responseRate),
        Map.entry("registeredEvents", Indicators::registeredEvents),
        Map.entry("presences", Indicators::presences),
        Map.entry("attendanceRate", Indicators::attendanceRate),
        Map.entry("availableAbsent", Indicators::availableAbsent),
        Map.entry("presentWithoutAvailability", Indicators::presentWithoutAvailability),
        Map.entry("reliability", Indicators::reliability),
        Map.entry("unexpectedPresences", Indicators::unexpectedPresences)
    );
    private static final String NAME_SORT = "name";

    private final AttendanceStatisticsRepository repository;
    private final EventAudienceResolver audiences;
    private final TenantFeatureService tenantFeatures;
    private final TenantTimeZoneService timeZones;
    private final AttendanceStatisticsMetrics metrics;
    private final ApplicationProperties.AttendanceStatisticsProperties limits;

    public AttendanceStatisticsService(AttendanceStatisticsRepository repository, EventAudienceResolver audiences, TenantFeatureService tenantFeatures,
                                       TenantTimeZoneService timeZones, AttendanceStatisticsMetrics metrics, ApplicationProperties properties) {
        this.repository = repository;
        this.audiences = audiences;
        this.tenantFeatures = tenantFeatures;
        this.timeZones = timeZones;
        this.metrics = metrics;
        this.limits = properties.getAttendanceStatistics();
    }

    /** Totals, coverage and one row per group; the rows of the members are sorted and paged as asked. */
    public Overview overview(StatisticsRequest request, Pageable pageable) {
        return measured(View.OVERVIEW, request, () -> {
            Overview all = statistics(request, pageable.getSort());
            if (all.groupBy() != GroupBy.MEMBER || pageable.isUnpaged()) return all;
            int size = Math.min(pageable.getPageSize(), MAX_PAGE_SIZE);
            List<Row> page = all.rows().stream().skip((long) pageable.getPageNumber() * size).limit(size).toList();
            return new Overview(all.from(), all.to(), all.groupBy(), all.eventTypesAvailable(), all.coverage(), all.totals(), page, pageable.getPageNumber(), size, all.totalRows());
        });
    }

    /** Every row of the grouping, for the export. */
    Overview report(StatisticsRequest request, Sort sort) {
        return measured(View.REPORT, request, () -> statistics(request, sort));
    }

    /** The events of the period that a member was expected at or attended, with the indicators they explain. */
    public PersonStatistics member(Long userId, StatisticsRequest request) {
        return measured(View.MEMBER, request, () -> {
            Period period = period(request);
            boolean types = eventTypesAvailable();
            EventType type = eventType(request, types);
            PastMember member = audiences.pastMember(userId).orElseThrow(() ->
                new RequestAlertException(HttpStatus.NOT_FOUND, "The member does not exist in the tenant", ENTITY, "calendar.statisticsUser.notFound"));
            return person(member, period, PUBLISHED, types, type, true);
        });
    }

    /**
     * The statistics of the caller, limited to the events their calendar shows them: an external user sees the public
     * ones, so a presence recorded at an internal event stays with the managers.
     */
    public PersonStatistics own(StatisticsRequest request, AbstractAuthenticationToken token) {
        return measured(View.OWN, request, () -> {
            Period period = period(request);
            boolean types = eventTypesAvailable();
            String subject = SecurityUtils.getUserIdFromAuthentication(token);
            return Optional.ofNullable(subject).flatMap(audiences::pastMember)
                .map(member -> person(member, period, visibleStates(token), types, null, false))
                // Whoever manages the platform without a profile in the tenant has nothing to count.
                .orElseGet(() -> new PersonStatistics(period.from(), period.to(), null, null, types, new AttendanceTally().indicators(), List.of()));
        });
    }

    /** The events of the period without a register, which the attendance rates leave out, latest first. */
    public List<UncoveredEvent> uncoveredEvents(StatisticsRequest request) {
        return measured(View.UNCOVERED_EVENTS, request, () -> {
            Period period = period(request);
            boolean types = eventTypesAvailable();
            EventType type = eventType(request, types);
            return rows(period, PUBLISHED, types, type).stream()
                .filter(row -> !registered(row, types))
                .map(row -> new UncoveredEvent(row.id(), row.name(), row.startDate(), type(row, types)))
                .sorted(Comparator.comparing(UncoveredEvent::startDate).reversed().thenComparing(UncoveredEvent::eventId))
                .toList();
        });
    }

    ZoneId zoneId() {
        return timeZones.currentZoneId();
    }

    // ---- Calculation -----------------------------------------------------------------------------------------------

    private Overview statistics(StatisticsRequest request, Sort sort) {
        Period period = period(request);
        boolean types = eventTypesAvailable();
        GroupBy group = groupBy(request, types);
        EventType type = eventType(request, types);
        Comparator<Row> order = order(group, sort);

        List<AttendanceEvent> events = events(period, PUBLISHED, types, type, null);
        List<PastMember> members = audiences.pastMembers().stream()
            .filter(member -> request.instrumentId() == null || member.member().instruments().containsKey(request.instrumentId()))
            .toList();

        AttendanceTally totals = new AttendanceTally();
        Map<Key, AttendanceTally> groups = new LinkedHashMap<>();
        for (PastMember member : members)
            for (AttendanceEvent event : events) {
                Participation participation = event.of(member);
                if (!participation.counts()) continue;
                totals.add(event, participation);
                groups.computeIfAbsent(key(group, member, event), key -> new AttendanceTally()).add(event, participation);
            }
        List<Row> rows = groups.entrySet().stream()
            .map(entry -> new Row(entry.getKey().id(), entry.getKey().label(), entry.getKey().type(), entry.getValue().indicators()))
            .sorted(order)
            .toList();
        int registered = (int) events.stream().filter(AttendanceEvent::registered).count();
        return new Overview(period.from(), period.to(), group, types, new Coverage(events.size(), registered, events.size() - registered), totals.indicators(), rows,
            0, rows.size(), rows.size());
    }

    private PersonStatistics person(PastMember member, Period period, Set<StateEnum> states, boolean types, EventType type, boolean identified) {
        AttendanceTally tally = new AttendanceTally();
        List<PersonEvent> rows = new ArrayList<>();
        for (AttendanceEvent event : events(period, states, types, type, member.member().userId())) {
            Participation participation = event.of(member);
            if (!participation.counts()) continue;
            tally.add(event, participation);
            rows.add(new PersonEvent(event.row().id(), event.row().name(), event.row().startDate(), event.type(), participation.expected(), participation.answer(),
                event.registered(), participation.present()));
        }
        return new PersonStatistics(period.from(), period.to(), identified ? member.member().userId() : null, identified ? name(member.member()) : null, types,
            tally.indicators(), rows.reversed());
    }

    /** What the rows of a grouping have in common. */
    private record Key(Long id, String label, EventType type) {
    }

    private static Key key(GroupBy group, PastMember member, AttendanceEvent event) {
        return switch (group) {
            case MEMBER -> new Key(member.member().userId(), name(member.member()), null);
            case INSTRUMENT -> {
                PlayedInstrument instrument = event.instrumentOf(member);
                yield new Key(instrument.id(), instrument.name(), null);
            }
            case EVENT_TYPE -> new Key(null, null, event.type());
        };
    }

    // ---- Reads -----------------------------------------------------------------------------------------------------

    private List<EventRow> rows(Period period, Set<StateEnum> states, boolean types, EventType type) {
        if (states.isEmpty() || !period.start().isBefore(period.end())) return List.of();
        return repository.events(period.start(), period.end(), states).stream().filter(row -> type == null || type(row, types) == type).toList();
    }

    /** The events with answers, presences and invitees of everyone, or of one person: at most four queries. */
    private List<AttendanceEvent> events(Period period, Set<StateEnum> states, boolean types, EventType type, Long userId) {
        List<EventRow> rows = rows(period, states, types, type);
        if (rows.isEmpty()) return List.of();
        List<Long> ids = rows.stream().map(EventRow::id).toList();
        Map<Long, Map<Long, Availability>> answers = new HashMap<>();
        repository.answers(ids, userId).forEach(row -> answers.computeIfAbsent(row.eventId(), key -> new HashMap<>()).put(row.userId(), row.answer()));
        Map<Long, Set<Long>> presences = new HashMap<>();
        repository.presences(ids, userId).forEach(row -> presences.computeIfAbsent(row.eventId(), key -> new HashSet<>()).add(row.userId()));

        List<Long> selective = rows.stream().filter(row -> row.convocationMode() == ConvocationMode.SELECTED).map(EventRow::id).toList();
        // Off, an event addresses the whole association, whatever mode it has saved.
        boolean convocations = !selective.isEmpty() && audiences.convocationsEnabled();
        Map<Long, Map<Long, PlayedInstrument>> invitees = new HashMap<>();
        if (convocations)
            repository.invitees(selective, userId).forEach(row -> invitees.computeIfAbsent(row.eventId(), key -> new HashMap<>())
                .put(row.userId(), new PlayedInstrument(row.instrumentId(), row.instrumentName())));

        return rows.stream().map(row -> new AttendanceEvent(row, type(row, types), convocations && row.convocationMode() == ConvocationMode.SELECTED, registered(row, types),
            answers.getOrDefault(row.id(), Map.of()), presences.getOrDefault(row.id(), Set.of()), invitees.getOrDefault(row.id(), Map.of()))).toList();
    }

    /**
     * The register was taken when it has a presence, or when a manager confirmed it empty. A confirmation given on other
     * presences, later removed, attests nothing; without the preparation there are no confirmations at all.
     */
    private static boolean registered(EventRow row, boolean preparation) {
        return row.presences() || preparation && PreparationHashes.emptyPresence().equals(row.confirmationHash());
    }

    private static EventType type(EventRow row, boolean preparation) {
        if (!preparation || row.profile() == null) return EventType.UNSPECIFIED;
        return switch (row.profile()) {
            case PERFORMANCE -> EventType.PERFORMANCE;
            case REHEARSAL -> EventType.REHEARSAL;
            case OTHER -> EventType.OTHER;
        };
    }

    private boolean eventTypesAvailable() {
        return tenantFeatures.isEnabled(TenantFeature.EVENT_PREPARATION);
    }

    /** The states in which the calendar shows an event to the caller, as in {@code /api/users/me/calendar-events}. */
    private static Set<StateEnum> visibleStates(AbstractAuthenticationToken token) {
        return RoleGroups.hasAny(token, RoleGroups.members()) ? PUBLISHED : EnumSet.of(StateEnum.PUBLIC);
    }

    // ---- Request ---------------------------------------------------------------------------------------------------

    /** The days as asked and the instants they mean for the tenant; {@code end} never goes past now, because only concluded events count. */
    private record Period(LocalDate from, LocalDate to, Instant start, Instant end) {
    }

    private Period period(StatisticsRequest request) {
        LocalDate from = date(request.from());
        LocalDate to = date(request.to());
        if (from.isAfter(to)) throw invalidPeriod();
        ZoneId zone = timeZones.currentZoneId();
        if (!to.isBefore(from.plusMonths(limits.getMaxPeriodMonths())) || from.isBefore(LocalDate.now(zone).minusMonths(limits.getMaxHistoryMonths())))
            throw new RequestAlertException(HttpStatus.UNPROCESSABLE_CONTENT, "The period is too long or starts too far in the past", ENTITY, "calendar.statisticsPeriod.limit")
                .with("maximum", limits.getMaxPeriodMonths()).with("history", limits.getMaxHistoryMonths());
        Instant now = Instant.now();
        Instant end = to.plusDays(1).atStartOfDay(zone).toInstant();
        return new Period(from, to, from.atStartOfDay(zone).toInstant(), end.isAfter(now) ? now : end);
    }

    private static LocalDate date(String value) {
        if (value == null || value.isBlank()) throw invalidPeriod();
        try {
            return LocalDate.parse(value.trim());
        } catch (DateTimeException exception) {
            throw invalidPeriod();
        }
    }

    private static RequestAlertException invalidPeriod() {
        return new RequestAlertException(HttpStatus.BAD_REQUEST, "The period is missing or invalid", ENTITY, "calendar.statisticsPeriod.invalid");
    }

    private static GroupBy groupBy(StatisticsRequest request, boolean types) {
        if (request.groupBy() == null || request.groupBy().isBlank()) return GroupBy.MEMBER;
        GroupBy group = named(GroupBy.values(), request.groupBy());
        if (group == GroupBy.EVENT_TYPE && !types) throw invalidGroup();
        return group;
    }

    /** Null without a filter. The kinds of event exist only with the preparation, like their grouping. */
    private static EventType eventType(StatisticsRequest request, boolean types) {
        if (request.eventType() == null || request.eventType().isBlank()) return null;
        if (!types) throw invalidGroup();
        return named(EventType.values(), request.eventType());
    }

    private static <E extends Enum<E>> E named(E[] values, String name) {
        return Stream.of(values).filter(value -> value.name().equalsIgnoreCase(name.trim())).findFirst().orElseThrow(AttendanceStatisticsService::invalidGroup);
    }

    private static RequestAlertException invalidGroup() {
        return new RequestAlertException(HttpStatus.BAD_REQUEST, "Unknown or unavailable grouping or kind of event", ENTITY, "calendar.statisticsGroup.invalid");
    }

    /**
     * The rows as asked, by name when nothing is asked or two are equal; a missing rate always comes last. «No
     * instrument» follows every instrument, and the name of a kind of event is its place in the preparation.
     */
    private static Comparator<Row> order(GroupBy group, Sort sort) {
        Collator collator = Collator.getInstance(Locale.ITALIAN);
        boolean types = group == GroupBy.EVENT_TYPE;
        Comparator<Row> byName = types ? Comparator.comparing(Row::eventType) : Comparator.comparing(Row::label, Comparator.nullsLast(collator::compare));
        Comparator<Row> byNameDescending = types ? byName.reversed() : Comparator.comparing(Row::label, Comparator.nullsLast(((Comparator<String>) collator::compare).reversed()));
        Comparator<Row> stable = byName.thenComparing(Row::id, Comparator.nullsLast(Comparator.naturalOrder()));
        Comparator<Row> result = null;
        for (Sort.Order wanted : sort) {
            Comparator<Row> next = !NAME_SORT.equals(wanted.getProperty()) ? byIndicator(wanted) : wanted.isAscending() ? byName : byNameDescending;
            result = result == null ? next : result.thenComparing(next);
        }
        return result == null ? stable : result.thenComparing(stable);
    }

    @SuppressWarnings({ "unchecked", "rawtypes" })
    private static Comparator<Row> byIndicator(Sort.Order wanted) {
        Function<Indicators, Comparable<?>> value = SORTS.get(wanted.getProperty());
        if (value == null) throw new RequestAlertException(HttpStatus.BAD_REQUEST, "Unknown sort property", ENTITY, "calendar.statisticsSort.invalid");
        Comparator<Comparable> direction = wanted.isAscending() ? Comparator.naturalOrder() : Comparator.reverseOrder();
        return Comparator.comparing(row -> (Comparable) value.apply(row.indicators()), Comparator.nullsLast(direction));
    }

    private static String name(ConvocationMember member) {
        return Stream.of(member.name(), member.lastName()).filter(Objects::nonNull).map(String::trim).filter(part -> !part.isEmpty()).collect(Collectors.joining(" "));
    }

    /** Counts and times a request; the log says which tenant asked for which period, never about whom. */
    private <R> R measured(View view, StatisticsRequest request, Supplier<R> work) {
        GroupBy group = view == View.OVERVIEW || view == View.REPORT ? groupTag(request) : null;
        long startedAt = System.nanoTime();
        try {
            R result = work.get();
            long elapsed = System.nanoTime() - startedAt;
            metrics.succeeded(view, group, elapsed);
            LOG.info("attendance_statistics tenant={} view={} group={} from={} to={} durationMs={}", TenantContext.getTenantCode().orElse("-"), view, group,
                date(request.from()), date(request.to()), elapsed / 1_000_000);
            return result;
        } catch (RuntimeException exception) {
            metrics.failed(view, group, exception);
            throw exception;
        }
    }

    private static GroupBy groupTag(StatisticsRequest request) {
        if (request.groupBy() == null || request.groupBy().isBlank()) return GroupBy.MEMBER;
        return Stream.of(GroupBy.values()).filter(value -> value.name().equalsIgnoreCase(request.groupBy().trim())).findFirst().orElse(null);
    }
}
