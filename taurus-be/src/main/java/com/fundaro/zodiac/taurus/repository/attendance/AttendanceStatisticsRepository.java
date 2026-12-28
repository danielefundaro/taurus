package com.fundaro.zodiac.taurus.repository.attendance;

import com.fundaro.zodiac.taurus.domain.CalendarEventAvailability.Availability;
import com.fundaro.zodiac.taurus.domain.convocation.ConvocationMode;
import com.fundaro.zodiac.taurus.domain.enumeration.StateEnum;
import com.fundaro.zodiac.taurus.domain.eventpreparation.PreparationProfile;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.stream.Collectors;

import org.springframework.stereotype.Repository;

/**
 * What the attendance statistics read of the events of a period: one query for the events and one for each kind of row
 * about people, whatever their number. The reads of one person use the indexes that start from the user.
 */
@Repository
public class AttendanceStatisticsRepository {
    private final EntityManager entityManager;

    public AttendanceStatisticsRepository(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    /**
     * A concluded event.
     *
     * @param profile          the kind of event chosen in its preparation, null without a preparation
     * @param confirmationHash what the confirmation of the register of the presences attests, null without one
     * @param presences        whether the register has at least one presence, whoever it belongs to
     */
    public record EventRow(Long id, String name, Instant startDate, StateEnum state, ConvocationMode convocationMode, PreparationProfile profile,
                           String confirmationHash, boolean presences) {
    }

    public record AnswerRow(Long eventId, Long userId, Availability answer) {
    }

    public record PresenceRow(Long eventId, Long userId) {
    }

    /** {@code instrumentId} is null for who is invited without an instrument, or for one no longer in the catalogue. */
    public record InviteeRow(Long eventId, Long userId, Long instrumentId, String instrumentName) {
    }

    /** The events in one of the states that ended from {@code from}, included, to {@code until}, excluded, oldest first. */
    public List<EventRow> events(Instant from, Instant until, Collection<StateEnum> states) {
        return rows(entityManager.createNativeQuery("""
            select e.id as event_id, e.name as event_name, e.start_date as start_date, e.state as state, e.convocation_mode as convocation_mode,
                   p.profile as profile, p.presence_confirmation_hash as confirmation_hash,
                   exists (select 1 from calendar_event_presence r where r.event_id = e.id and r.deleted = false) as presences
            from calendar_event e
            left join calendar_event_preparation p on p.event_id = e.id and p.deleted = false
            where e.deleted = false and coalesce(e.series_excluded, false) = false and e.state in (:states)
              and e.end_date >= :from and e.end_date < :until
            order by e.start_date, e.id
            """).setParameter("states", states.stream().map(Enum::name).toList()).setParameter("from", Date.from(from)).setParameter("until", Date.from(until)))
            .stream()
            .map(row -> new EventRow(id(row[0]), (String) row[1], instant(row[2]), StateEnum.valueOf((String) row[3]), ConvocationMode.valueOf((String) row[4]),
                row[5] == null ? null : PreparationProfile.valueOf((String) row[5]), (String) row[6], Boolean.TRUE.equals(row[7])))
            .toList();
    }

    /** The answers to the events, of everyone or of one person when {@code userId} is given. */
    public List<AnswerRow> answers(Collection<Long> eventIds, Long userId) {
        return rows(people("select a.event_id as event_id, a.user_id as user_id, a.availability as availability from calendar_event_availability a", "a", eventIds, userId))
            .stream().map(row -> new AnswerRow(id(row[0]), id(row[1]), Availability.valueOf((String) row[2]))).toList();
    }

    public List<PresenceRow> presences(Collection<Long> eventIds, Long userId) {
        return rows(people("select r.event_id as event_id, r.user_id as user_id from calendar_event_presence r", "r", eventIds, userId))
            .stream().map(row -> new PresenceRow(id(row[0]), id(row[1]))).toList();
    }

    /** The saved invitees of the events with a selective convocation. */
    public List<InviteeRow> invitees(Collection<Long> eventIds, Long userId) {
        return rows(people("select v.event_id as event_id, v.user_id as user_id, i.id as instrument_id, i.name as instrument_name from calendar_event_invitee v "
            + "left join instrument i on i.id = v.instrument_id and i.deleted = false", "v", eventIds, userId))
            .stream().map(row -> new InviteeRow(id(row[0]), id(row[1]), id(row[2]), (String) row[3])).toList();
    }

    /** The identifiers travel as one array: the statement is the same for any number of events. */
    private Query people(String select, String alias, Collection<Long> eventIds, Long userId) {
        Query query = entityManager.createNativeQuery(select + " where " + alias + ".deleted = false and " + alias + ".event_id = any(cast(string_to_array(:events, ',') as bigint[]))"
                + (userId == null ? "" : " and " + alias + ".user_id = :user"))
            .setParameter("events", eventIds.stream().map(String::valueOf).collect(Collectors.joining(",")));
        return userId == null ? query : query.setParameter("user", userId);
    }

    @SuppressWarnings("unchecked")
    private static List<Object[]> rows(Query query) {
        return (List<Object[]>) query.getResultList();
    }

    private static Long id(Object value) {
        return value == null ? null : ((Number) value).longValue();
    }

    private static Instant instant(Object value) {
        return switch (value) {
            case Instant instant -> instant;
            case OffsetDateTime offset -> offset.toInstant();
            case ZonedDateTime zoned -> zoned.toInstant();
            case Timestamp timestamp -> timestamp.toInstant();
            default -> throw new IllegalStateException("Unsupported timestamp type: " + value.getClass().getName());
        };
    }
}
