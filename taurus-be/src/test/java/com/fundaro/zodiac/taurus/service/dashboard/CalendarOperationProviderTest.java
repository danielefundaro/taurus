package com.fundaro.zodiac.taurus.service.dashboard;

import com.fundaro.zodiac.taurus.config.ApplicationProperties;
import com.fundaro.zodiac.taurus.domain.convocation.ConvocationMode;
import com.fundaro.zodiac.taurus.domain.enumeration.RoleEnum;
import com.fundaro.zodiac.taurus.domain.enumeration.StateEnum;
import com.fundaro.zodiac.taurus.domain.enumeration.TenantFeature;
import com.fundaro.zodiac.taurus.repository.CalendarEventsRepository;
import com.fundaro.zodiac.taurus.repository.UsersRepository;
import com.fundaro.zodiac.taurus.repository.convocation.ConvocationRepository;
import com.fundaro.zodiac.taurus.repository.convocation.ConvocationRepository.StaffingGap;
import com.fundaro.zodiac.taurus.repository.projection.CalendarAttentionProjection;
import com.fundaro.zodiac.taurus.repository.projection.CalendarResponseProjection;
import com.fundaro.zodiac.taurus.repository.projection.UserRoleProjection;
import com.fundaro.zodiac.taurus.security.AuthoritiesConstants;
import com.fundaro.zodiac.taurus.service.TenantFeatureService;
import com.fundaro.zodiac.taurus.service.convocation.EventAudienceResolver;
import com.fundaro.zodiac.taurus.service.dashboard.CalendarOperationProvider.CalendarAttention;
import com.fundaro.zodiac.taurus.service.dto.dashboard.DashboardOperationType;
import com.fundaro.zodiac.taurus.service.dto.dashboard.DashboardSeverity;
import com.fundaro.zodiac.taurus.service.dto.dashboard.OperationalItemDTO;
import com.fundaro.zodiac.taurus.service.dto.eventpreparation.EventPreparationDtos.ClosureStatus;
import com.fundaro.zodiac.taurus.service.dto.eventpreparation.EventPreparationDtos.PreparationStatus;
import com.fundaro.zodiac.taurus.service.eventpreparation.EventPreparationService;
import com.fundaro.zodiac.taurus.service.eventpreparation.EventPreparationService.DashboardEntry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Date;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class CalendarOperationProviderTest {

    private final ZonedDateTime now = ZonedDateTime.of(2026, 10, 27, 10, 0, 0, 0, ZoneId.of("Europe/Rome"));
    private CalendarEventsRepository events;
    private UsersRepository users;
    private TenantFeatureService convocationFeature;
    private ConvocationRepository convocations;
    private EventPreparationService preparation;
    private CalendarOperationProvider provider;

    @BeforeEach
    void createProvider() {
        events = mock(CalendarEventsRepository.class);
        users = mock(UsersRepository.class);
        preparation = mock(EventPreparationService.class);
        convocationFeature = mock(TenantFeatureService.class);
        convocations = mock(ConvocationRepository.class);
        provider = new CalendarOperationProvider(events, new EventAudienceResolver(users, convocationFeature, convocations), new ApplicationProperties());
        provider.setConvocations(convocations);
        provider.setEventPreparationService(preparation);
    }

    @Test
    void preparationBlockerReplacesTheGenericMissingResponsesOperationForTheSameEvent() {
        participants("participant");
        responses(StateEnum.COMPLETE, response(42L, now.plusDays(2), 0));
        preparationEntries(entry(42L, now.plusDays(2), PreparationStatus.BLOCKED, ClosureStatus.NOT_REQUIRED, "AVAILABILITY_INCOMPLETE"));

        List<OperationalItemDTO> result = provider.getOperations(context(AuthoritiesConstants.ADMIN));

        assertThat(result).extracting(OperationalItemDTO::type).contains(DashboardOperationType.EVENT_PREPARATION_BLOCKED);
        assertThat(result).extracting(OperationalItemDTO::type).doesNotContain(DashboardOperationType.CALENDAR_RESPONSES_MISSING);
    }

    @Test
    void anEventBetweenSevenAndFourteenDaysWithTheSoleAvailabilityWarningStaysAmongTheMissingResponses() {
        participants("participant");
        responses(StateEnum.COMPLETE, response(43L, now.plusDays(10), 0));
        preparationEntries(entry(43L, now.plusDays(10), PreparationStatus.ATTENTION, ClosureStatus.NOT_REQUIRED, "AVAILABILITY_INCOMPLETE"));

        List<OperationalItemDTO> result = provider.getOperations(context(AuthoritiesConstants.ADMIN));

        // Oltre i sette giorni di EVENT_PREPARATION_ATTENTION l'evento non è in nessuna riga di preparazione: toglierlo
        // anche dalle risposte mancanti lo farebbe sparire dalla dashboard.
        assertThat(result).extracting(OperationalItemDTO::type)
            .containsExactly(DashboardOperationType.CALENDAR_RESPONSES_MISSING)
            .doesNotContain(DashboardOperationType.EVENT_PREPARATION_ATTENTION);
        assertThat(result.get(0).count()).isEqualTo(1);
        assertThat(result.get(0).relatedCount()).isEqualTo(1L);
    }

    @Test
    void anAttentionWithinSevenDaysStillReplacesTheMissingResponses() {
        participants("participant");
        responses(StateEnum.COMPLETE, response(44L, now.plusDays(5), 0));
        preparationEntries(entry(44L, now.plusDays(5), PreparationStatus.ATTENTION, ClosureStatus.NOT_REQUIRED, "AVAILABILITY_INCOMPLETE"));

        List<OperationalItemDTO> result = provider.getOperations(context(AuthoritiesConstants.ADMIN));

        assertThat(result).extracting(OperationalItemDTO::type).containsExactly(DashboardOperationType.EVENT_PREPARATION_ATTENTION);
    }

    @Test
    void listsTheEventsOfTheTwoPreparationRowsNearestFirst() {
        preparationEntries(
            entry(1L, now.plusDays(3), PreparationStatus.BLOCKED, ClosureStatus.NOT_REQUIRED),
            entry(2L, now.plusDays(2), PreparationStatus.ATTENTION, ClosureStatus.NOT_REQUIRED),
            entry(3L, now.plusDays(10), PreparationStatus.ATTENTION, ClosureStatus.NOT_REQUIRED),
            entry(4L, now.minusDays(5), PreparationStatus.READY, ClosureStatus.TO_CLOSE),
            entry(5L, now.plusDays(1), PreparationStatus.READY, ClosureStatus.NOT_REQUIRED)
        );

        assertThat(provider.attentionEventIds(context(AuthoritiesConstants.ADMIN), CalendarAttention.EVENT_PREPARATION)).containsExactly(2L, 1L);
        assertThat(provider.attentionEventIds(context(AuthoritiesConstants.ADMIN), CalendarAttention.EVENT_FOLLOW_UP)).containsExactly(4L);
    }

    @Test
    void theFilterCountsTheSameEventsAsTheDashboardRows() {
        preparationEntries(
            entry(1L, now.plusDays(3), PreparationStatus.BLOCKED, ClosureStatus.NOT_REQUIRED),
            entry(2L, now.plusDays(2), PreparationStatus.ATTENTION, ClosureStatus.NOT_REQUIRED),
            entry(4L, now.minusDays(5), PreparationStatus.READY, ClosureStatus.TO_CLOSE)
        );

        List<OperationalItemDTO> rows = provider.getOperations(context(AuthoritiesConstants.ADMIN));
        long preparationCount = rows.stream()
            .filter(row -> row.targetPath().equals("/calendar?attention=event-preparation"))
            .mapToLong(OperationalItemDTO::count)
            .sum();
        long followUpCount = rows.stream()
            .filter(row -> row.targetPath().equals("/calendar?attention=event-follow-up"))
            .mapToLong(OperationalItemDTO::count)
            .sum();

        assertThat(provider.attentionEventIds(context(AuthoritiesConstants.ADMIN), CalendarAttention.EVENT_PREPARATION)).hasSize((int) preparationCount);
        assertThat(provider.attentionEventIds(context(AuthoritiesConstants.ADMIN), CalendarAttention.EVENT_FOLLOW_UP)).hasSize((int) followUpCount);
    }

    @Test
    void theFilterIsEmptyForNonAdministratorsAndWithoutTheFeature() {
        preparationEntries(entry(1L, now.plusDays(3), PreparationStatus.BLOCKED, ClosureStatus.NOT_REQUIRED));

        assertThat(provider.attentionEventIds(context(AuthoritiesConstants.USER), CalendarAttention.EVENT_PREPARATION)).isEmpty();
        assertThat(provider.attentionEventIds(context(AuthoritiesConstants.TREASURER), CalendarAttention.EVENT_FOLLOW_UP)).isEmpty();

        TenantFeatureService features = mock(TenantFeatureService.class);
        when(features.isEnabled(TenantFeature.EVENT_PREPARATION)).thenReturn(false);
        provider.setTenantFeatureService(features);

        assertThat(provider.attentionEventIds(context(AuthoritiesConstants.ADMIN), CalendarAttention.EVENT_PREPARATION)).isEmpty();
        verifyNoInteractions(preparation);
    }

    @Test
    void translatesOnlyTheSupportedParameters() {
        assertThat(CalendarAttention.fromParameter("event-preparation")).contains(CalendarAttention.EVENT_PREPARATION);
        assertThat(CalendarAttention.fromParameter("event-follow-up")).contains(CalendarAttention.EVENT_FOLLOW_UP);
        assertThat(CalendarAttention.fromParameter("missing-availability")).contains(CalendarAttention.MISSING_AVAILABILITY);
        assertThat(CalendarAttention.fromParameter("staffing-incomplete")).contains(CalendarAttention.STAFFING_INCOMPLETE);
        assertThat(CalendarAttention.fromParameter("my-missing-availability")).isEmpty();
        assertThat(CalendarAttention.fromParameter(null)).isEmpty();
    }

    @Test
    void anExternalUserIsAskedOnlyAboutPublicEvents() {
        missingAvailability(1, now.plusDays(3));

        provider.getOperations(context(AuthoritiesConstants.USER_EXTERNAL));

        verify(events).summarizeMissingAvailability(eq("subject"), eq(EnumSet.of(StateEnum.PUBLIC)), eq(false), any(), any());
    }

    @Test
    void aMemberIsAskedAboutCompleteAndPublicEvents() {
        missingAvailability(1, now.plusDays(3));

        provider.getOperations(context(AuthoritiesConstants.USER));

        verify(events).summarizeMissingAvailability(eq("subject"), eq(EnumSet.of(StateEnum.COMPLETE, StateEnum.PUBLIC)), eq(false), any(), any());
    }

    @Test
    void aTreasurerAloneHasNoCalendarOperationAndRunsNoQuery() {
        assertThat(provider.getOperations(context(AuthoritiesConstants.TREASURER))).isEmpty();
        verifyNoInteractions(events, users, preparation);
    }

    @Test
    void anEventStartingInExactlyTwentyFourHoursIsDanger() {
        missingAvailability(2, now.plusHours(24));

        OperationalItemDTO item = provider.getOperations(context(AuthoritiesConstants.USER)).get(0);

        assertThat(item.type()).isEqualTo(DashboardOperationType.CALENDAR_AVAILABILITY_REQUIRED);
        assertThat(item.severity()).isEqualTo(DashboardSeverity.DANGER);
        assertThat(item.count()).isEqualTo(2);
        assertThat(item.targetPath()).isEqualTo("/calendar?attention=my-missing-availability");
    }

    @Test
    void anEventStartingOneSecondAfterTwentyFourHoursIsWarning() {
        missingAvailability(1, now.plusHours(24).plusSeconds(1));

        assertThat(provider.getOperations(context(AuthoritiesConstants.USER)).get(0).severity()).isEqualTo(DashboardSeverity.WARNING);
    }

    @Test
    void anAdministratorWhoIsAlsoAMemberGetsBothRowsOnce() {
        missingAvailability(1, now.plusDays(3));
        participants("participant");
        responses(StateEnum.COMPLETE, response(7L, now.plusDays(3), 0));

        List<OperationalItemDTO> result = provider.getOperations(context(AuthoritiesConstants.ADMIN, AuthoritiesConstants.USER));

        assertThat(result).extracting(OperationalItemDTO::type)
            .containsExactlyInAnyOrder(DashboardOperationType.CALENDAR_AVAILABILITY_REQUIRED, DashboardOperationType.CALENDAR_RESPONSES_MISSING);
    }

    @Test
    void theAdministrativeRowCountsEventsAndNamesOnlyTheNearest() {
        participants("first", "second");
        responses(StateEnum.COMPLETE, response(8L, now.plusDays(4), 1), response(9L, now.plusDays(2), 0), response(10L, now.plusDays(5), 2));

        OperationalItemDTO item = provider.getOperations(context(AuthoritiesConstants.ADMIN)).get(0);

        assertThat(item.count()).isEqualTo(2);
        assertThat(item.relatedCount()).isEqualTo(3L);
        assertThat(item.description()).isEqualTo("3 risposte mancanti; il primo evento è “Evento 9”.");
        assertThat(item.description()).doesNotContain("first", "second");
    }

    @Test
    void whoManagesTheTenantWithoutBeingAMemberHasNoPersonalRow() {
        missingAvailability(1, now.plusDays(3));

        for (String authority : List.of(AuthoritiesConstants.SUPER_ADMIN, AuthoritiesConstants.ADMIN, AuthoritiesConstants.BOARD, AuthoritiesConstants.ARCHIVIST)) {
            assertThat(provider.getOperations(context(authority))).as(authority).extracting(OperationalItemDTO::type)
                .doesNotContain(DashboardOperationType.CALENDAR_AVAILABILITY_REQUIRED);
        }
        verify(events, never()).summarizeMissingAvailability(any(), any(), anyBoolean(), any(), any());
    }

    @Test
    void aSelectiveConvocationExpectsOnlyItsInvitees() {
        when(convocationFeature.isEnabled(TenantFeature.EVENT_CONVOCATIONS)).thenReturn(true);
        participants("first", "second", "third", "fourth");
        CalendarResponseProjection complete = selected(response(11L, now.plusDays(1), 1), 2, 2);
        CalendarResponseProjection waiting = selected(response(12L, now.plusDays(2), 0), 3, 1);
        responses(StateEnum.COMPLETE, complete, waiting, response(13L, now.plusDays(3), 3));

        OperationalItemDTO item = provider.getOperations(context(AuthoritiesConstants.ADMIN)).get(0);

        assertThat(item.type()).isEqualTo(DashboardOperationType.CALENDAR_RESPONSES_MISSING);
        assertThat(item.count()).isEqualTo(2);
        assertThat(item.relatedCount()).isEqualTo(3L);
        assertThat(provider.attentionEventIds(context(AuthoritiesConstants.ADMIN), CalendarAttention.MISSING_AVAILABILITY)).containsExactly(12L, 13L);
    }

    @Test
    void withTheFeatureOffASavedConvocationAddressesTheWholeAssociation() {
        participants("first", "second");
        responses(StateEnum.COMPLETE, selected(response(14L, now.plusDays(1), 1), 1, 1));
        missingAvailability(1, now.plusDays(1));

        assertThat(provider.getOperations(context(AuthoritiesConstants.ADMIN)).get(0).relatedCount()).isEqualTo(1L);
        assertThat(provider.attentionEventIds(context(AuthoritiesConstants.ADMIN), CalendarAttention.STAFFING_INCOMPLETE)).isEmpty();
        verifyNoInteractions(convocations);
    }

    @Test
    void theStaffingRowLeavesOutTheEventsOfThePreparation() {
        when(convocationFeature.isEnabled(TenantFeature.EVENT_CONVOCATIONS)).thenReturn(true);
        preparationEntries(entry(21L, now.plusDays(1), PreparationStatus.BLOCKED, ClosureStatus.NOT_REQUIRED, "AVAILABILITY_INCOMPLETE"));
        gaps(gap(21L, now.plusDays(1), 4), gap(22L, now.plusDays(2), 1), gap(23L, now.plusDays(3), 2));

        OperationalItemDTO item = provider.getOperations(context(AuthoritiesConstants.BOARD)).stream()
            .filter(row -> row.type() == DashboardOperationType.CALENDAR_STAFFING_INCOMPLETE).findFirst().orElseThrow();

        assertThat(item.count()).isEqualTo(2);
        assertThat(item.relatedCount()).isEqualTo(3L);
        assertThat(item.severity()).isEqualTo(DashboardSeverity.WARNING);
        assertThat(item.description()).isEqualTo("Mancano 3 disponibili; il primo evento è “Evento 22”.");
        assertThat(item.targetPath()).isEqualTo("/calendar?attention=staffing-incomplete");
        assertThat(provider.attentionEventIds(context(AuthoritiesConstants.BOARD), CalendarAttention.STAFFING_INCOMPLETE)).containsExactly(22L, 23L);
    }

    @Test
    void anUncoveredStaffingInTheLastDayIsDanger() {
        when(convocationFeature.isEnabled(TenantFeature.EVENT_CONVOCATIONS)).thenReturn(true);
        gaps(gap(24L, now.plusHours(24), 1));

        OperationalItemDTO item = provider.getOperations(context(AuthoritiesConstants.ADMIN)).get(0);

        assertThat(item.severity()).isEqualTo(DashboardSeverity.DANGER);
        assertThat(item.description()).isEqualTo("Manca 1 disponibile; il primo evento è “Evento 24”.");
    }

    private void gaps(StaffingGap... gaps) {
        when(convocations.staffingGaps(any(), any())).thenReturn(List.of(gaps));
    }

    private static StaffingGap gap(Long eventId, ZonedDateTime startsAt, int missing) {
        return new StaffingGap(eventId, "Evento " + eventId, Date.from(startsAt.toInstant()), missing);
    }

    private static CalendarResponseProjection selected(CalendarResponseProjection response, long invitees, long answers) {
        when(response.getConvocationMode()).thenReturn(ConvocationMode.SELECTED);
        when(response.getInviteeCount()).thenReturn(invitees);
        when(response.getInviteeResponseCount()).thenReturn(answers);
        return response;
    }

    private void participants(String... keycloakIds) {
        List<UserRoleProjection> audience = java.util.Arrays.stream(keycloakIds).map(id -> {
            UserRoleProjection participant = mock(UserRoleProjection.class);
            when(participant.getRole()).thenReturn(RoleEnum.ROLE_USER);
            when(participant.getKeycloakId()).thenReturn(id);
            return participant;
        }).toList();
        when(users.findActiveUserRoles(any())).thenReturn(audience);
    }

    private void responses(StateEnum state, CalendarResponseProjection... summaries) {
        when(events.summarizeResponses(eq(state), any(), any(), any())).thenReturn(List.of(summaries));
    }

    private CalendarResponseProjection response(Long eventId, ZonedDateTime startDate, long responseCount) {
        CalendarResponseProjection responses = mock(CalendarResponseProjection.class);
        when(responses.getEventId()).thenReturn(eventId);
        when(responses.getEventName()).thenReturn("Evento " + eventId);
        when(responses.getState()).thenReturn(StateEnum.COMPLETE);
        when(responses.getStartDate()).thenReturn(Date.from(startDate.toInstant()));
        when(responses.getResponseCount()).thenReturn(responseCount);
        return responses;
    }

    private void missingAvailability(long eventCount, ZonedDateTime earliest) {
        CalendarAttentionProjection summary = mock(CalendarAttentionProjection.class);
        when(summary.getEventCount()).thenReturn(eventCount);
        when(summary.getEarliestStartDate()).thenReturn(Date.from(earliest.toInstant()));
        when(events.summarizeMissingAvailability(any(), any(), anyBoolean(), any(), any())).thenReturn(summary);
    }

    private void preparationEntries(DashboardEntry... entries) {
        when(preparation.dashboardEntries(any(), any())).thenReturn(List.of(entries));
    }

    private static DashboardEntry entry(Long eventId, ZonedDateTime startsAt, PreparationStatus status, ClosureStatus closure, String... issues) {
        return new DashboardEntry(
            eventId,
            "Evento " + eventId,
            startsAt,
            startsAt.plusHours(2),
            startsAt.minusDays(1),
            status,
            closure,
            status == PreparationStatus.BLOCKED ? 1 : 0,
            status == PreparationStatus.ATTENTION ? 1 : 0,
            Set.of(issues),
            List.of()
        );
    }

    private DashboardRequestContext context(String... authorities) {
        return new DashboardRequestContext(
            "subject",
            Set.of(authorities),
            now,
            now.getZone(),
            mock(org.springframework.security.authentication.AbstractAuthenticationToken.class)
        );
    }
}
