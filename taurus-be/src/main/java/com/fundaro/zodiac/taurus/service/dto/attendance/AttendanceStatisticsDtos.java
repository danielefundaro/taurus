package com.fundaro.zodiac.taurus.service.dto.attendance;

import com.fundaro.zodiac.taurus.domain.CalendarEventAvailability.Availability;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** Attendance statistics of a period (docs/attendance-statistics-spec.md). A rate without a denominator is null, never zero. */
public final class AttendanceStatisticsDtos {
    private AttendanceStatisticsDtos() {
    }

    public enum GroupBy {MEMBER, INSTRUMENT, EVENT_TYPE}

    /** The profile of the preparation of an event, {@code UNSPECIFIED} without a preparation. */
    public enum EventType {PERFORMANCE, REHEARSAL, OTHER, UNSPECIFIED}

    /** What a manager asks, as it arrives: the service refuses the invalid values with the codes of the catalogue. */
    public record StatisticsRequest(String from, String to, String groupBy, Long instrumentId, String eventType) {
    }

    /**
     * The counts always travel with the rates they explain, which are fractions between 0 and 1.
     *
     * @param expected                   events that expected an answer
     * @param answers                    of those, the ones with an answer
     * @param registeredEvents           expected events with a register of the presences
     * @param presences                  of those, the attended ones
     * @param fewEvents                  whether the attendance rate rests on fewer than three events with a register
     * @param available                  events with a register answered as available, the denominator of the reliability
     * @param availableAbsent            of those, the ones not attended
     * @param presentWithoutAvailability events with a register attended without having answered as available
     * @param unexpectedPresences        presences in events that did not expect the person
     */
    public record Indicators(int expected, int answers, BigDecimal responseRate, int registeredEvents, int presences, BigDecimal attendanceRate, boolean fewEvents,
                             int available, int availableAbsent, int presentWithoutAvailability, BigDecimal reliability, int unexpectedPresences) {
    }

    /** How many events of the period the attendance rates rest on: the ones without a register are left out. */
    public record Coverage(int events, int registered, int unregistered) {
    }

    /**
     * One member, instrument or kind of event. {@code id} and {@code label} are null for who plays no instrument;
     * {@code eventType} is set only in the grouping by kind of event.
     */
    public record Row(Long id, String label, EventType eventType, Indicators indicators) {
    }

    /** Only the rows of the members are paged: the other groupings are short and arrive whole, with {@code size} equal to their number. */
    public record Overview(LocalDate from, LocalDate to, GroupBy groupBy, boolean eventTypesAvailable, Coverage coverage, Indicators totals, List<Row> rows,
                           int page, int size, long totalRows) {
    }

    /** An event that expected the person or that they attended. */
    public record PersonEvent(Long eventId, String name, Instant startDate, EventType eventType, boolean expected, Availability answer, boolean registered, boolean present) {
    }

    /** The statistics of one person, for the managers or for themselves. */
    public record PersonStatistics(LocalDate from, LocalDate to, Long userId, String name, boolean eventTypesAvailable, Indicators indicators, List<PersonEvent> events) {
    }

    public record UncoveredEvent(Long eventId, String name, Instant startDate, EventType eventType) {
    }
}
