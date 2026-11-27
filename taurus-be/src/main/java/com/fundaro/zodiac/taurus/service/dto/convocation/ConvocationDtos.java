package com.fundaro.zodiac.taurus.service.dto.convocation;

import com.fundaro.zodiac.taurus.domain.convocation.ConvocationMode;
import com.fundaro.zodiac.taurus.domain.convocation.ConvocationRuleType;
import com.fundaro.zodiac.taurus.domain.convocation.InviteeOrigin;
import com.fundaro.zodiac.taurus.domain.enumeration.StateEnum;
import com.fundaro.zodiac.taurus.domain.CalendarEventAvailability.Availability;

import java.time.Instant;
import java.util.List;

/** Requests and views of the convocations of the events and of their series. */
public final class ConvocationDtos {
    /** Criteria an event or a series may have. */
    public static final int MAX_RULES = 200;
    /** Instruments a staffing may list. */
    public static final int MAX_STAFFING = 100;
    /** People required for one instrument. */
    public static final int MAX_REQUIRED = 99;

    private ConvocationDtos() {
    }

    /** {@code type} is text so that an unknown one is refused with the key of the convocations. */
    public record RuleRequest(String type, Long instrumentId, Long userId) {
    }

    public record StaffingRequest(Long instrumentId, Integer requiredCount) {
    }

    /**
     * The convocation of an event. An absent list keeps the saved one, an empty one clears it. {@code version} is
     * required when the convocation exists, and absent in the creation of an event or of a series.
     */
    public record ConvocationRequest(Long version, String mode, List<RuleRequest> rules, List<StaffingRequest> staffing) {
    }

    /** With {@code sourceOccurrenceId} the change holds from that occurrence on, otherwise for the future ones. */
    public record SeriesConvocationRequest(Long version, String mode, List<RuleRequest> rules, List<StaffingRequest> staffing, Long sourceOccurrenceId) {
    }

    /** Criteria not saved yet, resolved for an event in {@code state}. */
    public record PreviewRequest(StateEnum state, List<RuleRequest> rules) {
    }

    public record InviteRequest(Long userId) {
    }

    /** Null gives the choice of the instrument back to the criteria. */
    public record InstrumentRequest(Long instrumentId) {
    }

    public record Rule(ConvocationRuleType type, Long instrumentId, String instrumentName, Long userId, String name, String lastName) {
    }

    public record Person(Long userId, String name, String lastName, Long instrumentId, String instrumentName) {
    }

    /** {@code active} is false for who left the association and is still in the saved list. */
    public record Invitee(Long userId, String name, String lastName, Long instrumentId, String instrumentName, boolean instrumentOverridden,
                          InviteeOrigin origin, boolean active, Availability answer, Instant respondedAt, boolean present, Instant invitedAt, Instant notifiedAt) {
    }

    /** {@code missing} has not answered; {@code present} is null until the event starts. */
    public record Staffing(Long instrumentId, String instrumentName, int required, int available, int unavailable, int missing, Integer present) {
    }

    /**
     * @param availableNotInvited   who declared themselves available without being invited
     * @param matchingNotInvited    who matches the criteria today and is not invited
     * @param invitedNotMatching    who is invited and no longer matches them
     */
    public record View(
        long version,
        ConvocationMode mode,
        List<Rule> rules,
        List<Invitee> invitees,
        List<Person> availableNotInvited,
        List<Person> matchingNotInvited,
        List<Person> invitedNotMatching,
        List<Staffing> staffing
    ) {
    }

    /** {@code updatedCount} and {@code keptExceptionCount} are set by a change, and absent when the series is read. */
    public record SeriesView(long version, ConvocationMode mode, List<Rule> rules, List<Staffing> staffing, Integer updatedCount, Integer keptExceptionCount) {
    }

    /** {@code incompatible} are the named people who would not see an event in the requested state. */
    public record Preview(int count, List<Person> invitees, List<Person> incompatible) {
    }
}
