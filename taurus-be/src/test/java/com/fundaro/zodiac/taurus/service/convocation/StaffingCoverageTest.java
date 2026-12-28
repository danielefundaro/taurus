package com.fundaro.zodiac.taurus.service.convocation;

import com.fundaro.zodiac.taurus.domain.CalendarEventAvailability.Availability;
import com.fundaro.zodiac.taurus.domain.convocation.StaffingRequirement;
import com.fundaro.zodiac.taurus.service.convocation.StaffingCoverage.Row;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class StaffingCoverageTest {

    @Test
    void countsEachPersonOnceForTheirInstrument() {
        Map<String, Long> instruments = new HashMap<>(Map.of("a", 1L, "b", 1L, "c", 1L, "d", 2L, "e", 9L));
        instruments.put("f", null);
        Map<String, Availability> answers = Map.of("a", Availability.AVAILABLE, "b", Availability.UNAVAILABLE, "d", Availability.AVAILABLE, "e", Availability.AVAILABLE, "f", Availability.AVAILABLE);

        List<Row> rows = StaffingCoverage.compute(List.of(new StaffingRequirement(1L, "Clarinetto", 4), new StaffingRequirement(2L, "Tromba", 1)), instruments.keySet(), instruments::get,
            answers::get, Set.of("a", "c")::contains);

        assertThat(rows).containsExactly(new Row(1L, "Clarinetto", 4, 1, 1, 1, 2), new Row(2L, "Tromba", 1, 1, 0, 0, 0));
        assertThat(rows).extracting(Row::shortfall).containsExactly(3, 0);
    }

    @Test
    void aSurplusNeverBecomesANegativeShortfall() {
        assertThat(new Row(1L, "Tromba", 1, 3, 0, 0, 0).shortfall()).isZero();
    }

    @Test
    void aMemberOfTheAssociationCountsForTheFirstInstrumentOfTheProfileThatIsRequired() {
        assertThat(StaffingCoverage.firstRequired(List.of(5L, 3L, 4L), Set.of(4L, 3L))).isEqualTo(3L);
        assertThat(StaffingCoverage.firstRequired(List.of(5L), Set.of(4L))).isNull();
    }
}
