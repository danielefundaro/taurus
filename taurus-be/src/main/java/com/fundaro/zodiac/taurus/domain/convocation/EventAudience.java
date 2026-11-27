package com.fundaro.zodiac.taurus.domain.convocation;

import com.fundaro.zodiac.taurus.domain.enumeration.StateEnum;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

/**
 * The only rule of who is expected to answer an event that addresses the whole association: the active members with
 * {@code ROLE_USER} for the complete and the public events, the external ones too for the public events. A manager or an
 * archivist without {@code ROLE_USER} is not expected. With a selective convocation the expected ones are the invitees.
 *
 * @param internal identifiers of the active members with {@code ROLE_USER}
 * @param external identifiers of the active users with {@code ROLE_USER_EXTERNAL}
 * @param everyone both
 */
public record EventAudience(Set<String> internal, Set<String> external, Set<String> everyone) {
    public static final EventAudience NONE = EventAudience.of(Set.of(), Set.of());

    public static EventAudience of(Collection<String> internal, Collection<String> external) {
        Set<String> everyone = new HashSet<>(internal);
        everyone.addAll(external);
        return new EventAudience(Set.copyOf(internal), Set.copyOf(external), Set.copyOf(everyone));
    }

    public Set<String> expected(StateEnum state) {
        if (state == StateEnum.PUBLIC) return everyone;
        return state == StateEnum.COMPLETE ? internal : Set.of();
    }

    /** The same rule for one person, from their roles. */
    public static boolean expects(StateEnum state, boolean internal, boolean external) {
        if (state == StateEnum.PUBLIC) return internal || external;
        return state == StateEnum.COMPLETE && internal;
    }
}
