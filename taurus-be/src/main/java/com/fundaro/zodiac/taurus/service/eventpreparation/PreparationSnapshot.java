package com.fundaro.zodiac.taurus.service.eventpreparation;

import com.fundaro.zodiac.taurus.domain.CalendarEvents;
import com.fundaro.zodiac.taurus.domain.eventpreparation.CalendarEventMaterial;
import com.fundaro.zodiac.taurus.domain.eventpreparation.CalendarEventPreparation;
import com.fundaro.zodiac.taurus.domain.eventpreparation.CalendarEventProgramEntry;
import com.fundaro.zodiac.taurus.domain.finance.FinancialMovement;
import com.fundaro.zodiac.taurus.domain.convocation.EventAudience;
import com.fundaro.zodiac.taurus.domain.convocation.EventPeople.Invitation;
import com.fundaro.zodiac.taurus.service.convocation.StaffingCoverage;
import com.fundaro.zodiac.taurus.domain.CalendarEventAvailability.Availability;
import com.fundaro.zodiac.taurus.domain.convocation.StaffingRequirement;

import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Everything the evaluation of one event reads. {@link EventPreparationLoader} builds the snapshots of many events
 * with the same queries, so the single view and the dashboard evaluate the same data in the same way.
 */
record PreparationSnapshot(
    CalendarEvents event,
    CalendarEventPreparation preparation,
    List<CalendarEventProgramEntry> program,
    Map<Long, List<Score>> scoresByTrack,
    List<MaterialRow> materials,
    Map<String, Availability> responses,
    Participants participants,
    Convocation convocation,
    List<FinancialMovement> movements,
    List<Presence> presences
) {
    /** Who the event expects: its invitees with a selective convocation, otherwise the association. */
    Set<String> expected() {
        return convocation.selective() ? convocation.invitees().keySet() : participants.audience().expected(event.getState());
    }

    /** The required staffing against the expected people, by the instrument each one counts for. */
    List<StaffingCoverage.Row> staffing() {
        if (convocation.staffing().isEmpty()) return List.of();
        Set<Long> required = convocation.staffing().stream().map(StaffingRequirement::instrumentId).collect(Collectors.toSet());
        Set<Long> present = presences.stream().map(Presence::userId).collect(Collectors.toSet());
        Function<String, Invitation> invitation = subject -> convocation.invitees().get(subject);
        return StaffingCoverage.compute(
            convocation.staffing(),
            expected(),
            subject -> convocation.selective() ? invitation.apply(subject).instrumentId()
                : StaffingCoverage.firstRequired(participants.instrumentsOf(subject).keySet(), required),
            responses::get,
            subject -> present.contains(convocation.selective() ? invitation.apply(subject).userId() : participants.userIds().get(subject))
        );
    }

    List<Score> scores(Long trackId) {
        return scoresByTrack.getOrDefault(trackId, List.of());
    }

    /** A part of a track with its instruments, by id and name, and its ready files. */
    /** {@code unengraved}: a part with a version and without pages, written or derived and still to engrave. */
    record Score(Long id, String description, boolean needsReview, boolean unengraved, Map<Long, String> instruments, List<File> readyFiles) {
        boolean ready() {
            return !needsReview && !instruments.isEmpty() && !readyFiles.isEmpty();
        }
    }

    record File(Long mediaId, String fileName) {
    }

    record MaterialRow(CalendarEventMaterial row, boolean unsafeIssueOpen) {
    }

    record Presence(Long userId, Date arrivalTime, String note) {
    }

    /**
     * Active users with a participant role, by Keycloak id, with the instruments they play in the order of the profile
     * and their identifiers.
     */
    record Participants(EventAudience audience, Map<String, Map<Long, String>> instruments, Map<String, Long> userIds) {
        static final Participants NONE = new Participants(EventAudience.NONE, Map.of(), Map.of());

        Map<Long, String> instrumentsOf(String keycloakId) {
            return instruments.getOrDefault(keycloakId, Map.of());
        }
    }

    /** Invitees and staffing of the event; {@code selective} false when it addresses the whole association. */
    record Convocation(boolean selective, Map<String, Invitation> invitees, List<StaffingRequirement> staffing) {
        static final Convocation NONE = new Convocation(false, Map.of(), List.of());
    }
}
