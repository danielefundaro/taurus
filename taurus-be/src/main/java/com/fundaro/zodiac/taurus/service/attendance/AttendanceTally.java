package com.fundaro.zodiac.taurus.service.attendance;

import com.fundaro.zodiac.taurus.service.attendance.AttendanceEvent.Participation;
import com.fundaro.zodiac.taurus.service.dto.attendance.AttendanceStatisticsDtos.Indicators;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashSet;
import java.util.Set;

/** The counts of one member, instrument or kind of event while the events are read. */
final class AttendanceTally {
    /** Below this number of events with a register, an attendance rate says little. */
    private static final int SIGNIFICANT_EVENTS = 3;

    private int expected;
    private int answers;
    private int registeredEvents;
    private int presences;
    private int available;
    private int availableAbsent;
    private int presentWithoutAvailability;
    private int unexpectedPresences;
    /** The distinct events: ten people at one event are ten participations, but still one event. */
    private final Set<Long> distinctRegistered = new HashSet<>();

    void add(AttendanceEvent event, Participation participation) {
        if (!participation.expected()) {
            if (participation.present()) unexpectedPresences++;
            return;
        }
        expected++;
        if (participation.answer() != null) answers++;
        if (!event.registered()) return;
        registeredEvents++;
        distinctRegistered.add(event.row().id());
        if (participation.present()) presences++;
        if (participation.available()) {
            available++;
            if (!participation.present()) availableAbsent++;
        } else if (participation.present()) presentWithoutAvailability++;
    }

    Indicators indicators() {
        return new Indicators(expected, answers, rate(answers, expected), registeredEvents, presences, rate(presences, registeredEvents),
            registeredEvents > 0 && distinctRegistered.size() < SIGNIFICANT_EVENTS, available, availableAbsent, presentWithoutAvailability,
            rate(available - availableAbsent, available), unexpectedPresences);
    }

    private static BigDecimal rate(int part, int whole) {
        return whole == 0 ? null : BigDecimal.valueOf(part).divide(BigDecimal.valueOf(whole), 4, RoundingMode.HALF_UP);
    }
}
