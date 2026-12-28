package com.fundaro.zodiac.taurus.service.attendance;

import com.fundaro.zodiac.taurus.domain.CalendarEventAvailability.Availability;
import com.fundaro.zodiac.taurus.domain.convocation.PastMember;
import com.fundaro.zodiac.taurus.repository.attendance.AttendanceStatisticsRepository.EventRow;
import com.fundaro.zodiac.taurus.service.dto.attendance.AttendanceStatisticsDtos.EventType;

import java.util.Map;
import java.util.Set;

/**
 * A concluded event with what is recorded about the people, by user identifier.
 *
 * @param selective  whether only the invitees were expected
 * @param registered whether the presences were taken: a missing person is absent only here
 * @param invitees   the invitees of a selective event, with the instrument they were invited for
 */
record AttendanceEvent(EventRow row, EventType type, boolean selective, boolean registered, Map<Long, Availability> answers, Set<Long> presences,
                       Map<Long, PlayedInstrument> invitees) {
    /** An instrument of the catalogue, or {@link #NONE}. */
    record PlayedInstrument(Long id, String name) {
        static final PlayedInstrument NONE = new PlayedInstrument(null, null);
    }

    /** What an event says about one person; events that neither expected nor saw them say nothing. */
    record Participation(boolean expected, Availability answer, boolean present) {
        boolean counts() {
            return expected || present;
        }

        boolean available() {
            return answer == Availability.AVAILABLE;
        }
    }

    Participation of(PastMember member) {
        Long user = member.member().userId();
        return new Participation(member.expected(row.state(), row.startDate(), selective, invitees.containsKey(user)), answers.get(user), presences.contains(user));
    }

    /** The instrument the invitation asked for; without one, or in an event of the whole association, the first of the profile. */
    PlayedInstrument instrumentOf(PastMember member) {
        PlayedInstrument invited = selective ? invitees.getOrDefault(member.member().userId(), PlayedInstrument.NONE) : PlayedInstrument.NONE;
        if (invited.id() != null) return invited;
        return member.member().instruments().entrySet().stream().findFirst()
            .map(first -> new PlayedInstrument(first.getKey(), first.getValue()))
            .orElse(PlayedInstrument.NONE);
    }
}
