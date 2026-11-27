package com.fundaro.zodiac.taurus.service.convocation;

import com.fundaro.zodiac.taurus.domain.CalendarEventAvailability.Availability;
import com.fundaro.zodiac.taurus.domain.convocation.StaffingRequirement;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Compares the staffing required by an event with the people it expects. Who is expected counts once, for one
 * instrument: the one they are invited for, or the first of their profile that the staffing asks for when the event
 * addresses the whole association. Nobody else counts, not even when they declared themselves available.
 */
public final class StaffingCoverage {
    private StaffingCoverage() {
    }

    /** {@code missing} counts who has not answered, {@code shortfall} how many available people are still needed. */
    public record Row(Long instrumentId, String instrumentName, int required, int available, int unavailable, int missing, int present) {
        public int shortfall() {
            return Math.max(0, required - available);
        }
    }

    /**
     * @param people     who the event expects
     * @param instrument the instrument each one counts for, null for none
     * @param answer     their answer, null while missing
     * @param present    whether they are in the register of the presences
     */
    public static <T> List<Row> compute(
        List<StaffingRequirement> staffing,
        Collection<T> people,
        Function<T, Long> instrument,
        Function<T, Availability> answer,
        Predicate<T> present
    ) {
        Map<Long, int[]> counts = new HashMap<>();
        staffing.forEach(requirement -> counts.put(requirement.instrumentId(), new int[4]));
        for (T person : people) {
            int[] row = counts.get(instrument.apply(person));
            if (row == null) continue;
            Availability given = answer.apply(person);
            row[given == null ? 2 : given == Availability.AVAILABLE ? 0 : 1]++;
            if (present.test(person)) row[3]++;
        }
        List<Row> result = new ArrayList<>();
        for (StaffingRequirement requirement : staffing) {
            int[] row = counts.get(requirement.instrumentId());
            result.add(new Row(requirement.instrumentId(), requirement.instrumentName(), requirement.required(), row[0], row[1], row[2], row[3]));
        }
        return result;
    }

    /** The instrument a member of the association counts for: the first of their profile that the staffing asks for. */
    public static Long firstRequired(Collection<Long> instruments, Set<Long> required) {
        return instruments.stream().filter(required::contains).findFirst().orElse(null);
    }
}
