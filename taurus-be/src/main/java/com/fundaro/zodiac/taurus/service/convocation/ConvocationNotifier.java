package com.fundaro.zodiac.taurus.service.convocation;

import com.fundaro.zodiac.taurus.domain.notification.NotificationSeverity;
import com.fundaro.zodiac.taurus.domain.notification.NotificationSource;
import com.fundaro.zodiac.taurus.repository.convocation.ConvocationRepository.PersonalNotice;
import com.fundaro.zodiac.taurus.service.TenantTimeZoneService;
import com.fundaro.zodiac.taurus.service.convocation.ConvocationMetrics.Notice;
import com.fundaro.zodiac.taurus.service.impl.NotificationOutboxPublisher;
import com.fundaro.zodiac.taurus.service.notification.NotificationAudience;
import com.fundaro.zodiac.taurus.service.notification.NotificationCommand;
import com.fundaro.zodiac.taurus.service.notification.NotificationEventKey;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

/**
 * Tells each person that they are invited to an event, or no longer are: one notice per person and operation, also when
 * the operation covers many occurrences of a series. People who read the same words share one row of the outbox.
 */
@Component
public class ConvocationNotifier {
    static final String AGGREGATE_TYPE = "EVENT_CONVOCATION";
    /** Keeps the message within the limit of the notifications, whatever the name of the event. */
    private static final int MAX_NAME = 120;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final NotificationOutboxPublisher publisher;
    private final TenantTimeZoneService timeZones;
    private final ConvocationMetrics metrics;

    public ConvocationNotifier(NotificationOutboxPublisher publisher, TenantTimeZoneService timeZones, ConvocationMetrics metrics) {
        this.publisher = publisher;
        this.timeZones = timeZones;
        this.metrics = metrics;
    }

    public record Actor(String id, String displayName) {
    }

    public record Event(String name, Date startDate) {
    }

    /** The series behind a change of many occurrences; null for a single event. */
    public record Series(Long id, String name) {
    }

    void invited(List<PersonalNotice> notices, Series series, Function<Long, Event> events, Actor actor) {
        publish(notices, series, events, actor, Notice.INVITED);
    }

    void cancelled(List<PersonalNotice> notices, Series series, Function<Long, Event> events, Actor actor) {
        publish(notices, series, events, actor, Notice.CANCELLED);
    }

    private void publish(List<PersonalNotice> notices, Series series, Function<Long, Event> events, Actor actor, Notice type) {
        if (notices.isEmpty()) return;
        ZoneId zone = timeZones.currentZoneId();
        boolean invited = type == Notice.INVITED;
        Map<Shared, List<String>> recipients = new LinkedHashMap<>();
        for (PersonalNotice notice : notices) {
            Long eventId = notice.events() == 1 || series == null ? notice.eventId() : null;
            String message = eventId != null ? single(notice, events.apply(eventId), zone, invited) : many(notice, series, invited);
            recipients.computeIfAbsent(new Shared(eventId, message, notice.invitedAt()), ignored -> new ArrayList<>()).add(notice.keycloakId());
        }
        int sent = 0;
        for (Map.Entry<Shared, List<String>> entry : recipients.entrySet()) {
            Shared notice = entry.getKey();
            boolean one = notice.eventId() != null;
            String people = entry.getValue().stream().sorted().collect(Collectors.joining(","));
            boolean recorded = publisher.enqueue(new NotificationCommand(
                // The instant of the invitation makes the key: a delivery taken up again repeats nothing, a new invitation is told again.
                one ? NotificationEventKey.deterministic(invited ? "convocation" : "convocation-cancelled", notice.eventId(), people, notice.invitedAt().toEpochMilli())
                    : NotificationEventKey.deterministic(invited ? "convocation-series" : "convocation-series-cancelled", series.id(), notice.message(), people,
                        notice.invitedAt().toEpochMilli()),
                NotificationSource.CALENDAR,
                AGGREGATE_TYPE,
                String.valueOf(one ? notice.eventId() : series.id()),
                invited ? "INVITED" : "CANCELLED",
                invited ? "Evento: convocazione" : "Evento: convocazione annullata",
                notice.message(),
                NotificationSeverity.INFO,
                one ? "/calendar/" + notice.eventId() : "/calendar",
                actor.id(),
                actor.displayName(),
                entry.getValue().stream().map(NotificationAudience::user).collect(Collectors.toSet()),
                null
            ));
            if (recorded) sent += entry.getValue().size();
        }
        metrics.notifications(type, sent);
    }

    /** What the recipients of one row have in common; {@code eventId} is null when the notice is about a series. */
    private record Shared(Long eventId, String message, Instant invitedAt) {
    }

    private static String single(PersonalNotice notice, Event event, ZoneId zone, boolean invited) {
        String subject = quoted(event.name()) + (event.startDate() == null ? "" : " del " + DAY.format(event.startDate().toInstant().atZone(zone)));
        if (!invited) return "Non sei più convocato a " + subject + ".";
        return "Sei convocato a " + subject + (notice.instrumentName() == null ? "" : " per " + shortened(notice.instrumentName())) + ".";
    }

    private static String many(PersonalNotice notice, Series series, boolean invited) {
        return (invited ? "Sei convocato a " : "Non sei più convocato a ") + notice.events() + " eventi della serie " + quoted(series.name()) + ".";
    }

    private static String quoted(String name) {
        return "“" + (name == null || name.isBlank() ? "senza nome" : shortened(name.trim())) + "”";
    }

    private static String shortened(String value) {
        return value.length() <= MAX_NAME ? value : value.substring(0, MAX_NAME - 1) + "…";
    }
}
