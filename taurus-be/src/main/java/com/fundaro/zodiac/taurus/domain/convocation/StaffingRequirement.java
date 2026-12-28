package com.fundaro.zodiac.taurus.domain.convocation;

/** How many players of an instrument an event requires. */
public record StaffingRequirement(Long instrumentId, String instrumentName, int required) {
}
