package com.fundaro.zodiac.taurus.domain.convocation;

import com.fundaro.zodiac.taurus.domain.CalendarEventAvailability.Availability;
import com.fundaro.zodiac.taurus.domain.convocation.StaffingRequirement;

import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Answers, invitees and staffing of an event, read together for many events with one query. People are identified by
 * their Keycloak id.
 *
 * @param answers  every answer, whoever gave it
 * @param invitees the active invitees, empty for an event that addresses the whole association
 * @param staffing the required staffing, in the order of the ensemble
 */
public record EventPeople(Map<String, Availability> answers, Map<String, Invitation> invitees, List<StaffingRequirement> staffing) {
    public EventPeople() {
        this(new LinkedHashMap<>(), new LinkedHashMap<>(), new ArrayList<>());
    }

    /** {@code instrumentId} is null for who is invited without an instrument. */
    public record Invitation(Long userId, Long instrumentId) {
    }
}
