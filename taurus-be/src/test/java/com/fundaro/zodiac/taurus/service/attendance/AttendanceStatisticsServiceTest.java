package com.fundaro.zodiac.taurus.service.attendance;

import com.fundaro.zodiac.taurus.config.ApplicationProperties;
import com.fundaro.zodiac.taurus.domain.CalendarEventAvailability.Availability;
import com.fundaro.zodiac.taurus.domain.convocation.ConvocationMember;
import com.fundaro.zodiac.taurus.domain.convocation.ConvocationMode;
import com.fundaro.zodiac.taurus.domain.convocation.PastMember;
import com.fundaro.zodiac.taurus.domain.enumeration.StateEnum;
import com.fundaro.zodiac.taurus.domain.enumeration.TenantFeature;
import com.fundaro.zodiac.taurus.domain.eventpreparation.PreparationProfile;
import com.fundaro.zodiac.taurus.repository.attendance.AttendanceStatisticsRepository;
import com.fundaro.zodiac.taurus.repository.attendance.AttendanceStatisticsRepository.AnswerRow;
import com.fundaro.zodiac.taurus.repository.attendance.AttendanceStatisticsRepository.EventRow;
import com.fundaro.zodiac.taurus.repository.attendance.AttendanceStatisticsRepository.InviteeRow;
import com.fundaro.zodiac.taurus.repository.attendance.AttendanceStatisticsRepository.PresenceRow;
import com.fundaro.zodiac.taurus.security.AuthoritiesConstants;
import com.fundaro.zodiac.taurus.service.TenantFeatureService;
import com.fundaro.zodiac.taurus.service.TenantTimeZoneService;
import com.fundaro.zodiac.taurus.service.convocation.EventAudienceResolver;
import com.fundaro.zodiac.taurus.service.dto.attendance.AttendanceStatisticsDtos.Coverage;
import com.fundaro.zodiac.taurus.service.dto.attendance.AttendanceStatisticsDtos.EventType;
import com.fundaro.zodiac.taurus.service.dto.attendance.AttendanceStatisticsDtos.Indicators;
import com.fundaro.zodiac.taurus.service.dto.attendance.AttendanceStatisticsDtos.Overview;
import com.fundaro.zodiac.taurus.service.dto.attendance.AttendanceStatisticsDtos.PersonEvent;
import com.fundaro.zodiac.taurus.service.dto.attendance.AttendanceStatisticsDtos.Row;
import com.fundaro.zodiac.taurus.service.dto.attendance.AttendanceStatisticsDtos.StatisticsRequest;
import com.fundaro.zodiac.taurus.service.dto.attendance.AttendanceStatisticsDtos.UncoveredEvent;
import com.fundaro.zodiac.taurus.service.eventpreparation.PreparationHashes;
import com.fundaro.zodiac.taurus.web.rest.errors.RequestAlertException;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Gli indicatori della specifica, calcolati su eventi e righe scelti a mano. */
class AttendanceStatisticsServiceTest {
    private static final ZoneId ROME = ZoneId.of("Europe/Rome");
    private static final long TRUMPET = 1;
    private static final long CLARINET = 2;
    private static final long FLUTE = 3;

    private final AttendanceStatisticsRepository repository = mock(AttendanceStatisticsRepository.class);
    private final EventAudienceResolver audiences = mock(EventAudienceResolver.class);
    private final TenantFeatureService features = mock(TenantFeatureService.class);
    private final TenantTimeZoneService zones = mock(TenantTimeZoneService.class);
    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final AttendanceStatisticsService service = new AttendanceStatisticsService(repository, audiences, features, zones, new AttendanceStatisticsMetrics(registry),
        new ApplicationProperties());

    private final LocalDate today = LocalDate.now(ROME);
    private final List<EventRow> events = new ArrayList<>();
    private final List<AnswerRow> answers = new ArrayList<>();
    private final List<PresenceRow> presences = new ArrayList<>();
    private final List<InviteeRow> invitees = new ArrayList<>();

    // Anna suona la tromba, Bruno flauto e poi clarinetto, Carla niente; Ester è esterna e suona la tromba.
    private final PastMember anna = member(1, "Anna", true, false, instruments(TRUMPET, "Tromba"));
    private final PastMember bruno = member(2, "Bruno", true, false, instruments(FLUTE, "Flauto", CLARINET, "Clarinetto"));
    private final PastMember carla = member(3, "Carla", true, false, Map.of());
    private final PastMember ester = member(4, "Ester", false, true, instruments(TRUMPET, "Tromba"));
    private final PastMember manager = member(5, "Gestore", false, false, Map.of());

    @BeforeEach
    void readTheFixtures() {
        when(zones.currentZoneId()).thenReturn(ROME);
        when(features.isEnabled(TenantFeature.EVENT_PREPARATION)).thenReturn(true);
        when(audiences.pastMembers()).thenReturn(List.of(anna, bruno, carla, ester, manager));
        when(repository.events(any(), any(), anyCollection())).thenReturn(events);
        when(repository.answers(anyCollection(), any())).thenReturn(answers);
        when(repository.presences(anyCollection(), any())).thenReturn(presences);
        when(repository.invitees(anyCollection(), any())).thenReturn(invitees);
    }

    @Test
    void countsEveryIndicatorOfAMember() {
        attended(event(1, StateEnum.COMPLETE, true), anna, Availability.AVAILABLE);
        answered(event(2, StateEnum.COMPLETE, true), anna, Availability.AVAILABLE);
        attended(event(3, StateEnum.COMPLETE, true), anna, Availability.UNAVAILABLE);
        attended(event(4, StateEnum.COMPLETE, true), anna, null);
        event(5, StateEnum.COMPLETE, true);
        answered(event(6, StateEnum.COMPLETE, false), anna, Availability.AVAILABLE);

        assertThat(row(overview("MEMBER"), "Anna Rossi")).satisfies(anna -> {
            assertThat(anna.expected()).isEqualTo(6);
            assertThat(anna.answers()).isEqualTo(4);
            assertThat(anna.responseRate()).isEqualByComparingTo("0.6667");
            assertThat(anna.registeredEvents()).as("l'evento senza registro non entra nei tassi di presenza").isEqualTo(5);
            assertThat(anna.presences()).isEqualTo(3);
            assertThat(anna.attendanceRate()).isEqualByComparingTo("0.6");
            assertThat(anna.available()).isEqualTo(2);
            assertThat(anna.availableAbsent()).isEqualTo(1);
            assertThat(anna.reliability()).isEqualByComparingTo("0.5");
            assertThat(anna.presentWithoutAvailability()).as("chi ha risposto di no e chi non ha risposto").isEqualTo(2);
            assertThat(anna.unexpectedPresences()).isZero();
            assertThat(anna.fewEvents()).isFalse();
        });
    }

    @Test
    void aRateWithoutADenominatorIsMissingAndNotZero() {
        event(1, StateEnum.COMPLETE, false);

        Indicators anna = row(overview("MEMBER"), "Anna Rossi");

        assertThat(anna.expected()).isEqualTo(1);
        assertThat(anna.responseRate()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(anna.attendanceRate()).isNull();
        assertThat(anna.reliability()).isNull();
        assertThat(anna.fewEvents()).as("senza tasso non c'è nulla da qualificare").isFalse();
        assertThat(service.overview(request("MEMBER", null, null), Pageable.unpaged()).totals().attendanceRate()).isNull();
    }

    @Test
    void theCoverageCountsTheEventsWithoutARegister() {
        attended(event(1, StateEnum.COMPLETE, true), anna, null);
        event(2, StateEnum.COMPLETE, false);
        // Un registro confermato vuoto vale; una conferma data su presenze poi tolte non vale più.
        events.add(new EventRow(3L, "Evento 3", start(3), StateEnum.COMPLETE, ConvocationMode.ALL, PreparationProfile.REHEARSAL, PreparationHashes.emptyPresence(), false));
        events.add(new EventRow(4L, "Evento 4", start(4), StateEnum.COMPLETE, ConvocationMode.ALL, PreparationProfile.REHEARSAL, "a".repeat(64), false));

        Overview overview = overview("MEMBER");

        assertThat(overview.coverage()).isEqualTo(new Coverage(4, 2, 2));
        assertThat(row(overview, "Bruno Rossi")).satisfies(bruno -> {
            assertThat(bruno.registeredEvents()).isEqualTo(2);
            assertThat(bruno.attendanceRate()).isEqualByComparingTo(BigDecimal.ZERO);
            assertThat(bruno.fewEvents()).isTrue();
        });
        assertThat(service.uncoveredEvents(request(null, null, null))).extracting(UncoveredEvent::eventId).as("dal più recente").containsExactly(4L, 2L);

        // Senza la preparazione non esistono conferme: resta il registro con almeno una presenza.
        when(features.isEnabled(TenantFeature.EVENT_PREPARATION)).thenReturn(false);
        assertThat(overview("MEMBER").coverage()).isEqualTo(new Coverage(4, 1, 3));
    }

    @Test
    void aPresenceWhereNobodyExpectedThePersonStaysApart() {
        attended(event(1, StateEnum.COMPLETE, true), ester, Availability.AVAILABLE);
        attended(event(2, StateEnum.PUBLIC, true), ester, Availability.AVAILABLE);
        attended(event(3, StateEnum.COMPLETE, true), manager, null);
        PastMember late = new PastMember(new ConvocationMember(6L, "user-6", "Luca", "Rossi", true, true, false, Map.of()), start(3).plus(1, ChronoUnit.HOURS), null);
        when(audiences.pastMembers()).thenReturn(List.of(ester, manager, late));
        presences.add(new PresenceRow(2L, 6L));

        Overview overview = overview("MEMBER");

        assertThat(row(overview, "Ester Rossi")).satisfies(ester -> {
            assertThat(ester.expected()).as("un esterno è atteso solo agli eventi pubblici").isEqualTo(1);
            assertThat(ester.presences()).isEqualTo(1);
            assertThat(ester.unexpectedPresences()).isEqualTo(1);
        });
        assertThat(row(overview, "Gestore Rossi")).satisfies(manager -> {
            assertThat(manager.expected()).isZero();
            assertThat(manager.unexpectedPresences()).isEqualTo(1);
            assertThat(manager.attendanceRate()).isNull();
        });
        // Entrato dopo tutti gli eventi: nessuno lo aspettava, ma la sua presenza si vede.
        assertThat(row(overview, "Luca Rossi")).extracting(Indicators::expected, Indicators::unexpectedPresences).containsExactly(0, 1);
    }

    @Test
    void whoIsNeitherExpectedNorPresentHasNoRow() {
        event(1, StateEnum.COMPLETE, true);
        assertThat(overview("MEMBER").rows()).extracting(Row::label).containsExactly("Anna Rossi", "Bruno Rossi", "Carla Rossi");
    }

    @Test
    void aSelectiveEventExpectsItsInviteesForTheInstrumentTheyWereInvitedFor() {
        long selective = 1;
        events.add(new EventRow(selective, "Prova di sezione", start(1), StateEnum.COMPLETE, ConvocationMode.SELECTED, null, null, true));
        invitees.add(new InviteeRow(selective, 2L, CLARINET, "Clarinetto"));
        invitees.add(new InviteeRow(selective, 3L, null, null));
        presences.add(new PresenceRow(selective, 1L));
        presences.add(new PresenceRow(selective, 2L));

        when(audiences.convocationsEnabled()).thenReturn(true);
        Overview members = overview("MEMBER");
        assertThat(members.rows()).extracting(Row::label, row -> row.indicators().expected(), row -> row.indicators().unexpectedPresences())
            .containsExactly(tuple("Anna Rossi", 0, 1), tuple("Bruno Rossi", 1, 0), tuple("Carla Rossi", 1, 0));
        assertThat(overview("INSTRUMENT").rows()).extracting(Row::label, row -> row.indicators().expected(), row -> row.indicators().presences())
            .containsExactly(tuple("Clarinetto", 1, 1), tuple("Tromba", 0, 0), tuple(null, 1, 0));

        // Funzionalità spenta: l'evento torna a tutta l'associazione e l'elenco non si legge.
        when(audiences.convocationsEnabled()).thenReturn(false);
        assertThat(overview("INSTRUMENT").rows()).extracting(Row::label, row -> row.indicators().expected())
            .containsExactly(tuple("Flauto", 1), tuple("Tromba", 1), tuple(null, 1));
        verify(repository, org.mockito.Mockito.times(2)).invitees(eq(List.of(selective)), isNull());
    }

    @Test
    void groupsByTheFirstInstrumentAndFiltersByAnyOfThem() {
        attended(event(1, StateEnum.PUBLIC, true), anna, Availability.AVAILABLE);
        attended(1, ester, Availability.AVAILABLE);
        attended(1, bruno, Availability.AVAILABLE);

        Overview instruments = overview("INSTRUMENT");
        assertThat(instruments.rows()).extracting(Row::id, Row::label, row -> row.indicators().expected(), row -> row.indicators().presences())
            .containsExactly(tuple(FLUTE, "Flauto", 1, 1), tuple(TRUMPET, "Tromba", 2, 2), tuple(null, null, 1, 0));
        assertThat(instruments.rows().get(1).indicators().fewEvents()).as("due persone a un solo evento").isTrue();

        Overview clarinets = service.overview(request("MEMBER", CLARINET, null), Pageable.unpaged());
        assertThat(clarinets.rows()).extracting(Row::label).as("il clarinetto è il suo secondo strumento").containsExactly("Bruno Rossi");
        assertThat(clarinets.totals().expected()).isEqualTo(1);
        assertThat(clarinets.coverage().events()).as("la copertura riguarda gli eventi, non le persone").isEqualTo(1);
    }

    @Test
    void groupsAndFiltersByTheProfileOfThePreparation() {
        profile(1, PreparationProfile.REHEARSAL);
        profile(2, PreparationProfile.PERFORMANCE);
        profile(3, null);
        profile(4, PreparationProfile.REHEARSAL);

        assertThat(overview("EVENT_TYPE").rows()).extracting(Row::eventType, row -> row.indicators().expected())
            .containsExactly(tuple(EventType.PERFORMANCE, 3), tuple(EventType.REHEARSAL, 6), tuple(EventType.UNSPECIFIED, 3));
        assertThat(service.overview(request("EVENT_TYPE", null, null), PageRequest.of(0, 20, Sort.by(Sort.Direction.DESC, "expected"))).rows()).extracting(Row::eventType)
            .containsExactly(EventType.REHEARSAL, EventType.PERFORMANCE, EventType.UNSPECIFIED);
        assertThat(service.overview(request("EVENT_TYPE", null, null), PageRequest.of(0, 20, Sort.by(Sort.Direction.DESC, "name"))).rows()).extracting(Row::eventType)
            .containsExactly(EventType.UNSPECIFIED, EventType.REHEARSAL, EventType.PERFORMANCE);

        Overview rehearsals = service.overview(request("member", null, "rehearsal"), Pageable.unpaged());
        assertThat(rehearsals.coverage().events()).isEqualTo(2);
        assertThat(row(rehearsals, "Anna Rossi").expected()).isEqualTo(2);
        assertThat(service.overview(request(null, null, "UNSPECIFIED"), Pageable.unpaged()).coverage().events()).isEqualTo(1);
    }

    @Test
    void withoutThePreparationTheKindsOfEventDoNotExist() {
        when(features.isEnabled(TenantFeature.EVENT_PREPARATION)).thenReturn(false);
        profile(1, PreparationProfile.REHEARSAL);

        refused(() -> overview("EVENT_TYPE"), 400, "calendar.statisticsGroup.invalid");
        refused(() -> service.overview(request("MEMBER", null, "REHEARSAL"), Pageable.unpaged()), 400, "calendar.statisticsGroup.invalid");
        assertThat(overview("MEMBER").eventTypesAvailable()).isFalse();
        assertThat(service.member(1L, member(request(null, null, null))).events()).extracting(PersonEvent::eventType).containsExactly(EventType.UNSPECIFIED);
    }

    @Test
    void sortsAndPagesTheMembersWithTheMissingRatesLast() {
        attended(event(1, StateEnum.COMPLETE, true), bruno, Availability.AVAILABLE);
        attended(1, manager, null);

        assertThat(sorted(Sort.by(Sort.Direction.DESC, "attendanceRate"))).containsExactly("Bruno Rossi", "Anna Rossi", "Carla Rossi", "Gestore Rossi");
        assertThat(sorted(Sort.by("attendanceRate"))).containsExactly("Anna Rossi", "Carla Rossi", "Bruno Rossi", "Gestore Rossi");
        assertThat(sorted(Sort.by(Sort.Direction.DESC, "name"))).containsExactly("Gestore Rossi", "Carla Rossi", "Bruno Rossi", "Anna Rossi");
        assertThat(sorted(Sort.by(Sort.Order.desc("unexpectedPresences"), Sort.Order.desc("name")))).containsExactly("Gestore Rossi", "Carla Rossi", "Bruno Rossi", "Anna Rossi");
        refused(() -> sorted(Sort.by("keycloakId")), 400, "calendar.statisticsSort.invalid");

        Overview second = service.overview(request("MEMBER", null, null), PageRequest.of(1, 3));
        assertThat(second.rows()).extracting(Row::label).containsExactly("Gestore Rossi");
        assertThat(second).extracting(Overview::page, Overview::size, Overview::totalRows).containsExactly(1, 3, 4L);
        assertThat(second.totals().expected()).as("i totali non dipendono dalla pagina").isEqualTo(3);
        assertThat(service.overview(request("MEMBER", null, null), PageRequest.of(0, 5_000)).size()).isEqualTo(200);
        assertThat(service.overview(request("INSTRUMENT", null, null), PageRequest.of(1, 1)).rows()).as("gli altri raggruppamenti arrivano interi").hasSize(3);
    }

    @Test
    void refusesThePeriodsThatAreInvalidOrTooLong() {
        for (String[] period : new String[][] { { null, "2026-01-01" }, { "2026-01-01", " " }, { "2026-02-30", "2026-03-01" }, { "ieri", "oggi" }, { "2026-02-01", "2026-01-31" } })
            refused(() -> service.overview(new StatisticsRequest(period[0], period[1], null, null, null), Pageable.unpaged()), 400, "calendar.statisticsPeriod.invalid");

        LocalDate from = today.minusYears(2);
        assertThat(service.overview(period(from, from.plusMonths(12).minusDays(1)), Pageable.unpaged()).to()).isEqualTo(from.plusMonths(12).minusDays(1));
        refused(() -> service.overview(period(from, from.plusMonths(12)), Pageable.unpaged()), 422, "calendar.statisticsPeriod.limit");
        LocalDate oldest = today.minusMonths(36);
        assertThat(service.overview(period(oldest, oldest), Pageable.unpaged()).from()).isEqualTo(oldest);
        assertThatThrownBy(() -> service.overview(period(oldest.minusDays(1), oldest), Pageable.unpaged()))
            .isInstanceOfSatisfying(RequestAlertException.class, error -> assertThat(error.getArgs().values()).containsEntry("maximum", 12).containsEntry("history", 36));
        refused(() -> overview("ROLE"), 400, "calendar.statisticsGroup.invalid");
        refused(() -> service.overview(request("MEMBER", null, "CONCERT"), Pageable.unpaged()), 400, "calendar.statisticsGroup.invalid");
    }

    @Test
    void readsTheDaysOfTheTenantAndOnlyWhatIsOver() {
        ArgumentCaptor<Instant> from = ArgumentCaptor.forClass(Instant.class);
        ArgumentCaptor<Instant> until = ArgumentCaptor.forClass(Instant.class);
        LocalDate day = today.minusDays(30);

        service.overview(period(day, day), Pageable.unpaged());
        service.overview(period(today, today.plusDays(60)), Pageable.unpaged());
        service.overview(period(today.plusDays(1), today.plusDays(2)), Pageable.unpaged());

        verify(repository, org.mockito.Mockito.times(2)).events(from.capture(), until.capture(), eq(Set.of(StateEnum.COMPLETE, StateEnum.PUBLIC)));
        assertThat(from.getAllValues().getFirst()).isEqualTo(day.atStartOfDay(ROME).toInstant());
        assertThat(until.getAllValues().getFirst()).isEqualTo(day.plusDays(1).atStartOfDay(ROME).toInstant());
        assertThat(until.getAllValues().getLast()).as("un periodo che arriva nel futuro si ferma adesso").isBeforeOrEqualTo(Instant.now());
    }

    @Test
    void aMemberIsDetailedEventByEvent() {
        attended(event(1, StateEnum.COMPLETE, true), ester, null);
        answered(event(2, StateEnum.PUBLIC, false), ester, Availability.UNAVAILABLE);
        event(3, StateEnum.COMPLETE, true);
        when(audiences.pastMember(4L)).thenReturn(Optional.of(ester));

        var view = service.member(4L, request(null, null, null));

        assertThat(view.name()).isEqualTo("Ester Rossi");
        assertThat(view.userId()).isEqualTo(4);
        assertThat(view.events()).as("dal più recente, senza l'evento che non la riguarda")
            .extracting(PersonEvent::eventId, PersonEvent::expected, PersonEvent::answer, PersonEvent::registered, PersonEvent::present)
            .containsExactly(tuple(2L, true, Availability.UNAVAILABLE, false, false), tuple(1L, false, null, true, true));
        assertThat(view.indicators().unexpectedPresences()).isEqualTo(1);
        verify(repository).answers(anyCollection(), eq(4L));
        verify(repository).presences(anyCollection(), eq(4L));

        when(audiences.pastMember(99L)).thenReturn(Optional.empty());
        refused(() -> service.member(99L, request(null, null, null)), 404, "calendar.statisticsUser.notFound");
    }

    @Test
    void theOwnStatisticsStopAtWhatTheCalendarShows() {
        event(1, StateEnum.PUBLIC, false);
        when(audiences.pastMember("user-4")).thenReturn(Optional.of(ester));
        when(audiences.pastMember("user-1")).thenReturn(Optional.of(anna));

        var external = service.own(request(null, null, null), token("user-4", AuthoritiesConstants.USER_EXTERNAL));
        verify(repository).events(any(), any(), eq(Set.of(StateEnum.PUBLIC)));
        assertThat(external.indicators().expected()).isEqualTo(1);
        assertThat(external.userId()).as("chi guarda sé stesso non riceve il proprio identificativo").isNull();
        assertThat(external.name()).isNull();

        service.own(request(null, null, null), token("user-1", AuthoritiesConstants.USER));
        verify(repository).events(any(), any(), eq(Set.of(StateEnum.COMPLETE, StateEnum.PUBLIC)));
    }

    @Test
    void whoHasNoProfileInTheTenantHasNothingToCount() {
        when(audiences.pastMember("platform")).thenReturn(Optional.empty());

        var view = service.own(request(null, null, null), token("platform", AuthoritiesConstants.SUPER_ADMIN));

        assertThat(view.events()).isEmpty();
        assertThat(view.indicators().expected()).isZero();
        assertThat(view.indicators().responseRate()).isNull();
        verifyNoInteractions(repository);
    }

    @Test
    void anEmptyPeriodReadsNothingAboutThePeople() {
        Overview overview = overview("MEMBER");
        assertThat(overview.rows()).isEmpty();
        assertThat(overview.coverage()).isEqualTo(new Coverage(0, 0, 0));
        verify(repository, never()).answers(anyCollection(), any());
        verify(repository, never()).presences(anyCollection(), any());
    }

    @Test
    void theMetricsNameTheViewTheGroupAndTheOutcome() {
        overview("INSTRUMENT");
        refused(() -> overview("ROLE"), 400, "calendar.statisticsGroup.invalid");
        when(repository.events(any(), any(), anyCollection())).thenThrow(new IllegalStateException("database"));
        assertThatThrownBy(() -> overview("MEMBER")).isInstanceOf(IllegalStateException.class);

        assertThat(requests("instrument", "success")).isEqualTo(1);
        assertThat(requests("none", "refused")).isEqualTo(1);
        assertThat(requests("member", "error")).isEqualTo(1);
        assertThat(registry.get("taurus.attendance_statistics.duration").tag("view", "overview").tag("group", "instrument").timer().count()).isEqualTo(1);
    }

    // ---- Fixtures --------------------------------------------------------------------------------------------------

    private double requests(String group, String outcome) {
        return registry.get("taurus.attendance_statistics.requests").tag("view", "overview").tag("group", group).tag("outcome", outcome).counter().count();
    }

    private Overview overview(String groupBy) {
        return service.overview(request(groupBy, null, null), Pageable.unpaged());
    }

    private List<String> sorted(Sort sort) {
        return service.overview(request("MEMBER", null, null), PageRequest.of(0, 20, sort)).rows().stream().map(Row::label).toList();
    }

    private static Indicators row(Overview overview, String label) {
        return overview.rows().stream().filter(row -> label.equals(row.label())).findFirst().orElseThrow(() -> new AssertionError("Missing row " + label)).indicators();
    }

    private StatisticsRequest request(String groupBy, Long instrumentId, String eventType) {
        return new StatisticsRequest(today.minusMonths(6).toString(), today.toString(), groupBy, instrumentId, eventType);
    }

    private StatisticsRequest member(StatisticsRequest request) {
        when(audiences.pastMember(1L)).thenReturn(Optional.of(anna));
        return request;
    }

    private static StatisticsRequest period(LocalDate from, LocalDate to) {
        return new StatisticsRequest(from.toString(), to.toString(), null, null, null);
    }

    /** Events follow each other day by day, starting two months ago. */
    private static Instant start(long id) {
        return Instant.now().truncatedTo(ChronoUnit.SECONDS).minus(60 - id, ChronoUnit.DAYS);
    }

    private long event(long id, StateEnum state, boolean registered) {
        events.add(new EventRow(id, "Evento " + id, start(id), state, ConvocationMode.ALL, null, null, registered));
        return id;
    }

    private void profile(long id, PreparationProfile profile) {
        events.add(new EventRow(id, "Evento " + id, start(id), StateEnum.COMPLETE, ConvocationMode.ALL, profile, null, false));
    }

    private void answered(long event, PastMember member, Availability answer) {
        if (answer != null) answers.add(new AnswerRow(event, member.member().userId(), answer));
    }

    private void attended(long event, PastMember member, Availability answer) {
        answered(event, member, answer);
        presences.add(new PresenceRow(event, member.member().userId()));
    }

    private static PastMember member(long id, String name, boolean internal, boolean external, Map<Long, String> instruments) {
        return new PastMember(new ConvocationMember(id, "user-" + id, name, "Rossi", true, internal, external, instruments), Instant.EPOCH, null);
    }

    private static Map<Long, String> instruments(Object... idsAndNames) {
        Map<Long, String> result = new LinkedHashMap<>();
        for (int index = 0; index < idsAndNames.length; index += 2) result.put((Long) idsAndNames[index], (String) idsAndNames[index + 1]);
        return result;
    }

    private static JwtAuthenticationToken token(String subject, String authority) {
        Jwt jwt = Jwt.withTokenValue("token").header("alg", "none").subject(subject).build();
        return new JwtAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority(authority)), subject);
    }

    private static void refused(ThrowingCallable action, int status, String key) {
        assertThatThrownBy(action).isInstanceOfSatisfying(RequestAlertException.class, error -> {
            assertThat(error.getErrorKey()).isEqualTo(key);
            assertThat(error.getStatusCode().value()).isEqualTo(status);
        });
    }
}
