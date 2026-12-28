package com.fundaro.zodiac.taurus.domain.convocation;

import com.fundaro.zodiac.taurus.domain.enumeration.StateEnum;

import java.util.Map;

/**
 * A user of the tenant as the convocations read them.
 *
 * @param internal    has {@code ROLE_USER}
 * @param external    has {@code ROLE_USER_EXTERNAL}
 * @param instruments the instruments they play, by id, in the order of their profile
 */
public record ConvocationMember(
    Long userId,
    String keycloakId,
    String name,
    String lastName,
    boolean active,
    boolean internal,
    boolean external,
    Map<Long, String> instruments
) {
    /** Whether they can take part in an event in this state; a draft may still be published to anyone. */
    public boolean participates(StateEnum state) {
        if (state == StateEnum.DRAFT || state == null) return internal || external;
        return EventAudience.expects(state, internal, external);
    }
}
