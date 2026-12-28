package com.fundaro.zodiac.taurus.domain.convocation;

import com.fundaro.zodiac.taurus.domain.enumeration.StateEnum;

import java.time.Instant;

/**
 * A user of the tenant, active or not, with the period in which they belonged to it: whom a past event expected. The
 * roles are the current ones, because they have no history. Each user has a single period, and a return replaces it.
 *
 * @param joinedAt when they were created in Taurus or imported; null for who never belonged to the tenant
 * @param leftAt   when they left the tenant, null while they belong to it
 */
public record PastMember(ConvocationMember member, Instant joinedAt, Instant leftAt) {
    public boolean belongedAt(Instant start) {
        return joinedAt != null && !joinedAt.isAfter(start) && (leftAt == null || leftAt.isAfter(start));
    }

    /**
     * Whether an event expected them: by the rule of the whole association, or because they were invited when the
     * convocation was selective.
     */
    public boolean expected(StateEnum state, Instant start, boolean selective, boolean invited) {
        return belongedAt(start) && (selective ? invited : EventAudience.expects(state, member.internal(), member.external()));
    }
}
