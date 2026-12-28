package com.fundaro.zodiac.taurus.service.dashboard;

import com.fundaro.zodiac.taurus.config.ApplicationProperties;
import com.fundaro.zodiac.taurus.domain.convocation.ConvocationMode;
import com.fundaro.zodiac.taurus.domain.enumeration.StateEnum;
import com.fundaro.zodiac.taurus.domain.enumeration.TenantFeature;
import com.fundaro.zodiac.taurus.repository.CalendarEventsRepository;
import com.fundaro.zodiac.taurus.repository.convocation.ConvocationRepository;
import com.fundaro.zodiac.taurus.repository.convocation.ConvocationRepository.StaffingGap;
import com.fundaro.zodiac.taurus.repository.projection.CalendarAttentionProjection;
import com.fundaro.zodiac.taurus.repository.projection.CalendarResponseProjection;
import com.fundaro.zodiac.taurus.security.RoleGroups;
import com.fundaro.zodiac.taurus.domain.convocation.EventAudience;
import com.fundaro.zodiac.taurus.service.convocation.EventAudienceResolver;
import com.fundaro.zodiac.taurus.service.dto.dashboard.DashboardDomain;
import com.fundaro.zodiac.taurus.service.dto.dashboard.DashboardOperationType;
import com.fundaro.zodiac.taurus.service.dto.dashboard.DashboardSeverity;
import com.fundaro.zodiac.taurus.service.dto.dashboard.OperationalItemDTO;
import com.fundaro.zodiac.taurus.service.dto.eventpreparation.EventPreparationDtos.ClosureStatus;
import com.fundaro.zodiac.taurus.service.dto.eventpreparation.EventPreparationDtos.PreparationStatus;
import com.fundaro.zodiac.taurus.service.eventpreparation.EventPreparationService;
import com.fundaro.zodiac.taurus.service.TenantFeatureService;
import com.fundaro.zodiac.taurus.service.eventpreparation.EventPreparationService.DashboardEntry;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CalendarOperationProvider implements DashboardOperationProvider {

    /** Days after the end in which an event stays in the follow-up row of the preparation. */
    public static final int FOLLOW_UP_DAYS = 30;

    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
        .withLocale(Locale.ITALIAN);
    private final CalendarEventsRepository eventsRepository;
    private final EventAudienceResolver audienceResolver;
    private final ApplicationProperties.DashboardProperties properties;
    private EventPreparationService eventPreparationService;
    private TenantFeatureService tenantFeatureService;
    private ConvocationRepository convocations;

    public CalendarOperationProvider(
        CalendarEventsRepository eventsRepository,
        EventAudienceResolver audienceResolver,
        ApplicationProperties applicationProperties
    ) {
        this.eventsRepository = eventsRepository;
        this.audienceResolver = audienceResolver;
        this.properties = applicationProperties.getDashboard();
    }

    @Autowired(required = false)
    void setEventPreparationService(EventPreparationService eventPreparationService) {
        this.eventPreparationService = eventPreparationService;
    }

    @Autowired
    void setTenantFeatureService(TenantFeatureService value) {
        tenantFeatureService = value;
    }

    @Autowired
    void setConvocations(ConvocationRepository value) {
        convocations = value;
    }

    @Override
    public DashboardDomain domain() {
        return DashboardDomain.CALENDAR;
    }

    @Override
    @Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
    public List<OperationalItemDTO> getOperations(DashboardRequestContext context) {
        List<OperationalItemDTO> result = new ArrayList<>();
        ZonedDateTime limit = context.generatedAt().plusDays(properties.getCalendarLookAheadDays());
        PreparationGroups preparation = preparationGroups(context, limit);
        Set<Long> counted = countedByPreparation(preparation);
        Set<StateEnum> expectedStates = EventAudienceResolver.expectedStates(context.authorities());
        boolean manager = context.hasAnyAuthority(RoleGroups.tenantManagers());
        if (expectedStates.isEmpty() && !manager) return result;
        boolean selective = audienceResolver.convocationsEnabled();
        if (!expectedStates.isEmpty()) personalOperation(context, limit, expectedStates, selective).ifPresent(result::add);
        if (manager) {
            responsesOperation(context, missingResponses(context, limit, counted, selective)).ifPresent(result::add);
            staffingOperation(context, staffingGaps(context, limit, counted, selective)).ifPresent(result::add);
        }
        result.addAll(preparationOperations(preparation));
        return result;
    }

    /**
     * The events whose availability a preparation row already reports: they leave the missing responses and the staffing.
     * One between seven and fourteen days with the sole availability warning is in no preparation row and stays there.
     */
    private static Set<Long> countedByPreparation(PreparationGroups preparation) {
        return java.util.stream.Stream.concat(preparation.blocked().stream(), preparation.attention().stream())
            .filter(entry -> entry.issueCodes().contains("AVAILABILITY_INCOMPLETE"))
            .map(DashboardEntry::eventId)
            .collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    /**
     * The events behind the rows of the managers, nearest first: the calendar list opened by {@code attention} shows
     * exactly the events counted by the dashboard.
     */
    @Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
    public List<Long> attentionEventIds(DashboardRequestContext context, CalendarAttention attention) {
        ZonedDateTime limit = context.generatedAt().plusDays(properties.getCalendarLookAheadDays());
        PreparationGroups preparation = preparationGroups(context, limit);
        return switch (attention) {
            case EVENT_PREPARATION -> eventIds(java.util.stream.Stream.concat(preparation.blocked().stream(), preparation.attention().stream()));
            case EVENT_FOLLOW_UP -> eventIds(preparation.followUp().stream());
            case MISSING_AVAILABILITY -> missingResponses(context, limit, countedByPreparation(preparation), audienceResolver.convocationsEnabled())
                .stream().map(MissingResponses::eventId).toList();
            case STAFFING_INCOMPLETE -> staffingGaps(context, limit, countedByPreparation(preparation), audienceResolver.convocationsEnabled())
                .stream().map(StaffingGap::eventId).toList();
        };
    }

    private static List<Long> eventIds(java.util.stream.Stream<DashboardEntry> entries) {
        return entries
            .sorted(java.util.Comparator.comparing(DashboardEntry::dueAt).thenComparing(DashboardEntry::eventId))
            .map(DashboardEntry::eventId)
            .distinct()
            .toList();
    }

    /**
     * Calendar filters whose events only the dashboard knows, because they derive from the evaluation of the preparation
     * or from the people each event expects.
     */
    public enum CalendarAttention {
        EVENT_PREPARATION("event-preparation"),
        EVENT_FOLLOW_UP("event-follow-up"),
        MISSING_AVAILABILITY("missing-availability"),
        STAFFING_INCOMPLETE("staffing-incomplete");

        private final String parameter;

        CalendarAttention(String parameter) {
            this.parameter = parameter;
        }

        public static java.util.Optional<CalendarAttention> fromParameter(String value) {
            return java.util.Arrays.stream(values()).filter(attention -> attention.parameter.equals(value)).findFirst();
        }
    }

    private record PreparationGroups(List<DashboardEntry> blocked, List<DashboardEntry> attention, List<DashboardEntry> followUp) {
        static final PreparationGroups EMPTY = new PreparationGroups(List.of(), List.of(), List.of());
    }

    private PreparationGroups preparationGroups(DashboardRequestContext context, ZonedDateTime limit) {
        if (eventPreparationService == null
            || tenantFeatureService != null && !tenantFeatureService.isEnabled(TenantFeature.EVENT_PREPARATION)
            || !context.hasAnyAuthority(RoleGroups.tenantManagers())) return PreparationGroups.EMPTY;
        List<DashboardEntry> entries = eventPreparationService.dashboardEntries(context.generatedAt().minusDays(FOLLOW_UP_DAYS), limit);
        ZonedDateTime now = context.generatedAt();
        return new PreparationGroups(
            entries.stream()
                .filter(entry -> !entry.dueAt().isBefore(now) && entry.preparationStatus() == PreparationStatus.BLOCKED)
                .toList(),
            entries.stream()
                .filter(entry -> !entry.dueAt().isBefore(now) && !entry.dueAt().isAfter(now.plusDays(7)) && entry.preparationStatus() == PreparationStatus.ATTENTION)
                .toList(),
            entries.stream()
                .filter(entry -> entry.closureStatus() == ClosureStatus.TO_CLOSE)
                .toList()
        );
    }

    private static List<OperationalItemDTO> preparationOperations(PreparationGroups preparation) {
        List<OperationalItemDTO> result = new ArrayList<>();
        if (!preparation.blocked().isEmpty())
            result.add(preparationItem(DashboardOperationType.EVENT_PREPARATION_BLOCKED, DashboardSeverity.DANGER, preparation.blocked(), "Eventi con preparazione bloccata", "Completa la preparazione", "/calendar?attention=event-preparation"));
        if (!preparation.attention().isEmpty())
            result.add(preparationItem(DashboardOperationType.EVENT_PREPARATION_ATTENTION, DashboardSeverity.WARNING, preparation.attention(), "Eventi da verificare", "Verifica la preparazione", "/calendar?attention=event-preparation"));
        if (!preparation.followUp().isEmpty())
            result.add(preparationItem(DashboardOperationType.EVENT_FOLLOW_UP_REQUIRED, DashboardSeverity.WARNING, preparation.followUp(), "Eventi da chiudere", "Completa le attività successive", "/calendar?attention=event-follow-up"));
        return result;
    }

    private static OperationalItemDTO preparationItem(
        DashboardOperationType type,
        DashboardSeverity severity,
        List<DashboardEntry> entries,
        String title,
        String actionLabel,
        String targetPath
    ) {
        DashboardEntry nearest = entries.stream().min(java.util.Comparator.comparing(DashboardEntry::dueAt)).orElseThrow();
        String description = entries.size() == 1
            ? "“" + nearest.eventName() + "” richiede attenzione."
            : "Il primo evento è “" + nearest.eventName() + "”; altri " + (entries.size() - 1) + " richiedono attenzione.";
        return item(type, severity, entries.size(), null, title, description, nearest.dueAt(), actionLabel, targetPath);
    }

    /** Only who is expected to answer: a manager or an archivist who is not a member of the association has no row. */
    private java.util.Optional<OperationalItemDTO> personalOperation(DashboardRequestContext context, ZonedDateTime limit, Set<StateEnum> expectedStates, boolean selective) {
        CalendarAttentionProjection summary = eventsRepository.summarizeMissingAvailability(
            context.subject(),
            expectedStates,
            selective,
            Date.from(context.generatedAt().toInstant()),
            Date.from(limit.toInstant())
        );
        if (summary == null || summary.getEventCount() == 0 || summary.getEarliestStartDate() == null) {
            return java.util.Optional.empty();
        }
        ZonedDateTime dueAt = summary.getEarliestStartDate().toInstant().atZone(context.zoneId());
        DashboardSeverity severity = severity(context, dueAt);
        String description = "Il primo evento inizia " + DATE_TIME.format(dueAt) + ".";
        return java.util.Optional.of(item(
            DashboardOperationType.CALENDAR_AVAILABILITY_REQUIRED,
            severity,
            summary.getEventCount(),
            null,
            "Disponibilità da indicare",
            description,
            dueAt,
            "Rispondi",
            "/calendar?attention=my-missing-availability"
        ));
    }

    /** An event of the window with the expected people who have not answered. */
    private record MissingResponses(Long eventId, String eventName, Date startDate, long missing) {
    }

    private List<MissingResponses> missingResponses(DashboardRequestContext context, ZonedDateTime limit, Set<Long> counted, boolean selective) {
        EventAudience audience = audienceResolver.association();
        Date from = Date.from(context.generatedAt().toInstant());
        Date to = Date.from(limit.toInstant());
        List<MissingResponses> result = new ArrayList<>();
        for (StateEnum state : List.of(StateEnum.COMPLETE, StateEnum.PUBLIC)) {
            Set<String> expected = audience.expected(state);
            if (expected.isEmpty()) continue;
            for (CalendarResponseProjection summary : eventsRepository.summarizeResponses(state, expected, from, to)) {
                if (counted.contains(summary.getEventId())) continue;
                long missing = selective && summary.getConvocationMode() == ConvocationMode.SELECTED
                    ? summary.getInviteeCount() - summary.getInviteeResponseCount()
                    : expected.size() - summary.getResponseCount();
                if (missing > 0) result.add(new MissingResponses(summary.getEventId(), summary.getEventName(), summary.getStartDate(), missing));
            }
        }
        result.sort(java.util.Comparator.comparing(MissingResponses::startDate).thenComparing(MissingResponses::eventId));
        return result;
    }

    private static java.util.Optional<OperationalItemDTO> responsesOperation(DashboardRequestContext context, List<MissingResponses> events) {
        if (events.isEmpty()) return java.util.Optional.empty();
        long missing = events.stream().mapToLong(MissingResponses::missing).sum();
        MissingResponses nearest = events.get(0);
        ZonedDateTime dueAt = nearest.startDate().toInstant().atZone(context.zoneId());
        return java.util.Optional.of(item(
            DashboardOperationType.CALENDAR_RESPONSES_MISSING,
            severity(context, dueAt),
            events.size(),
            missing,
            "Risposte agli eventi mancanti",
            missing + (missing == 1 ? " risposta mancante" : " risposte mancanti") + "; il primo evento è “" + nearest.eventName() + "”.",
            dueAt,
            "Verifica risposte",
            "/calendar?attention=missing-availability"
        ));
    }

    private List<StaffingGap> staffingGaps(DashboardRequestContext context, ZonedDateTime limit, Set<Long> counted, boolean selective) {
        if (!selective || convocations == null) return List.of();
        return convocations.staffingGaps(Date.from(context.generatedAt().toInstant()), Date.from(limit.toInstant()))
            .stream().filter(gap -> !counted.contains(gap.eventId())).toList();
    }

    private static java.util.Optional<OperationalItemDTO> staffingOperation(DashboardRequestContext context, List<StaffingGap> events) {
        if (events.isEmpty()) return java.util.Optional.empty();
        long missing = events.stream().mapToLong(StaffingGap::missing).sum();
        StaffingGap nearest = events.get(0);
        ZonedDateTime dueAt = nearest.startDate().toInstant().atZone(context.zoneId());
        return java.util.Optional.of(item(
            DashboardOperationType.CALENDAR_STAFFING_INCOMPLETE,
            severity(context, dueAt),
            events.size(),
            missing,
            "Organico da completare",
            (missing == 1 ? "Manca 1 disponibile" : "Mancano " + missing + " disponibili") + "; il primo evento è “" + nearest.eventName() + "”.",
            dueAt,
            "Verifica organico",
            "/calendar?attention=staffing-incomplete"
        ));
    }

    private static DashboardSeverity severity(DashboardRequestContext context, ZonedDateTime dueAt) {
        return isWithinTwentyFourHours(context.generatedAt(), dueAt) ? DashboardSeverity.DANGER : DashboardSeverity.WARNING;
    }

    private static boolean isWithinTwentyFourHours(ZonedDateTime now, ZonedDateTime dueAt) {
        Duration remaining = Duration.between(now.toInstant(), dueAt.toInstant());
        return !remaining.isNegative() && remaining.compareTo(Duration.ofHours(24)) <= 0;
    }

    private static OperationalItemDTO item(
        DashboardOperationType type,
        DashboardSeverity severity,
        long count,
        Long relatedCount,
        String title,
        String description,
        ZonedDateTime dueAt,
        String actionLabel,
        String targetPath
    ) {
        return new OperationalItemDTO(type.name(), type, DashboardDomain.CALENDAR, severity, count, relatedCount, title, description, dueAt, actionLabel, targetPath);
    }
}
