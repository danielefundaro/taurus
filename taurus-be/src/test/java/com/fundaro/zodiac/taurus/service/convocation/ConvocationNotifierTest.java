package com.fundaro.zodiac.taurus.service.convocation;

import com.fundaro.zodiac.taurus.repository.convocation.ConvocationRepository.PersonalNotice;
import com.fundaro.zodiac.taurus.service.TenantTimeZoneService;
import com.fundaro.zodiac.taurus.service.convocation.ConvocationNotifier.Actor;
import com.fundaro.zodiac.taurus.service.convocation.ConvocationNotifier.Event;
import com.fundaro.zodiac.taurus.service.convocation.ConvocationNotifier.Series;
import com.fundaro.zodiac.taurus.service.impl.NotificationOutboxPublisher;
import com.fundaro.zodiac.taurus.service.notification.NotificationAudience;
import com.fundaro.zodiac.taurus.service.notification.NotificationCommand;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import java.time.Instant;
import java.time.ZoneId;
import java.util.Date;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ConvocationNotifierTest {
    private static final Instant INVITED_AT = Instant.parse("2027-03-01T10:00:00Z");
    private final NotificationOutboxPublisher publisher = mock(NotificationOutboxPublisher.class);
    private final TenantTimeZoneService timeZones = mock(TenantTimeZoneService.class);
    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final ConvocationNotifier notifier = new ConvocationNotifier(publisher, timeZones, new ConvocationMetrics(registry));
    private final Actor actor = new Actor("manager", "Mario Rossi");
    // Le 23.30 UTC dell'11 aprile sono già il 12 in Italia.
    private final Event event = new Event("Concerto di primavera", Date.from(Instant.parse("2027-04-11T23:30:00Z")));

    @BeforeEach
    void setUp() {
        when(timeZones.currentZoneId()).thenReturn(ZoneId.of("Europe/Rome"));
        when(publisher.enqueue(any())).thenReturn(true);
    }

    @Test
    void tellsWhoIsInvitedAndForWhichInstrument() {
        notifier.invited(List.of(new PersonalNotice("user-1", 1, 42L, "Clarinetto", INVITED_AT), new PersonalNotice("user-2", 1, 42L, null, INVITED_AT)), null, id -> event, actor);

        List<NotificationCommand> commands = commands(2);
        assertThat(commands).extracting(NotificationCommand::title).containsOnly("Evento: convocazione");
        assertThat(commands).extracting(NotificationCommand::message).containsExactly(
            "Sei convocato a “Concerto di primavera” del 12/04/2027 per Clarinetto.", "Sei convocato a “Concerto di primavera” del 12/04/2027.");
        assertThat(commands.get(0).audiences()).containsExactly(NotificationAudience.user("user-1"));
        assertThat(commands.get(0).targetPath()).isEqualTo("/calendar/42");
        assertThat(commands.get(0).eventKey()).isNotEqualTo(commands.get(1).eventKey());
        assertThat(registry.get("taurus.event_convocations.notifications").counters().stream().mapToDouble(counter -> counter.count()).sum()).isEqualTo(2);
    }

    @Test
    void theInstantOfTheInvitationMakesTheKey() {
        PersonalNotice notice = new PersonalNotice("user-1", 1, 42L, null, INVITED_AT);
        notifier.invited(List.of(notice), null, id -> event, actor);
        notifier.invited(List.of(notice), null, id -> event, actor);
        notifier.invited(List.of(new PersonalNotice("user-1", 1, 42L, null, INVITED_AT.plusSeconds(60))), null, id -> event, actor);

        List<NotificationCommand> commands = commands(3);
        assertThat(commands.get(1).eventKey()).isEqualTo(commands.get(0).eventKey());
        assertThat(commands.get(2).eventKey()).isNotEqualTo(commands.get(0).eventKey());
    }

    @Test
    void aSeriesTellsEachPersonOnceWhateverTheOccurrences() {
        Series series = new Series(7L, "Prove di sezione");
        notifier.invited(List.of(new PersonalNotice("user-1", 8, 42L, "Tromba", INVITED_AT), new PersonalNotice("user-2", 1, 43L, "Tromba", INVITED_AT)), series, id -> event, actor);
        notifier.cancelled(List.of(new PersonalNotice("user-3", 3, 42L, null, INVITED_AT)), series, id -> event, actor);

        List<NotificationCommand> commands = commands(3);
        assertThat(commands).extracting(NotificationCommand::message).containsExactly(
            "Sei convocato a 8 eventi della serie “Prove di sezione”.",
            "Sei convocato a “Concerto di primavera” del 12/04/2027 per Tromba.",
            "Non sei più convocato a 3 eventi della serie “Prove di sezione”.");
        assertThat(commands.get(2).title()).isEqualTo("Evento: convocazione annullata");
        assertThat(commands.get(0).targetPath()).isEqualTo("/calendar");
    }

    @Test
    void whoReadsTheSameWordsSharesOneRowAndTheKeyFollowsThePeople() {
        PersonalNotice first = new PersonalNotice("user-1", 1, 42L, "Tromba", INVITED_AT);
        PersonalNotice second = new PersonalNotice("user-2", 1, 42L, "Tromba", INVITED_AT);
        notifier.cancelled(List.of(first, second), null, id -> event, actor);
        notifier.cancelled(List.of(second), null, id -> event, actor);

        List<NotificationCommand> commands = commands(2);
        assertThat(commands.get(0).audiences()).containsExactlyInAnyOrder(NotificationAudience.user("user-1"), NotificationAudience.user("user-2"));
        assertThat(commands.get(1).eventKey()).as("chi viene tolto dopo va avvisato anche se era stato convocato nello stesso istante").isNotEqualTo(commands.get(0).eventKey());
        assertThat(registry.get("taurus.event_convocations.notifications").counters().stream().mapToDouble(counter -> counter.count()).sum()).isEqualTo(3);
    }

    @Test
    void nobodyToTellMeansNoNotice() {
        notifier.cancelled(List.of(), null, id -> event, actor);
        verifyNoInteractions(publisher);
    }

    @Test
    void aLongNameStaysWithinTheMessage() {
        notifier.cancelled(List.of(new PersonalNotice("user-1", 1, 42L, null, INVITED_AT)), null, id -> new Event("N".repeat(255), null), actor);
        assertThat(commands(1).get(0).message()).isEqualTo("Non sei più convocato a “" + "N".repeat(119) + "…”.");
    }

    private List<NotificationCommand> commands(int count) {
        ArgumentCaptor<NotificationCommand> captor = ArgumentCaptor.forClass(NotificationCommand.class);
        verify(publisher, times(count)).enqueue(captor.capture());
        return captor.getAllValues();
    }
}
