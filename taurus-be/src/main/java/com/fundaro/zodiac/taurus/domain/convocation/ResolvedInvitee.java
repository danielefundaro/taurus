package com.fundaro.zodiac.taurus.domain.convocation;

/** A member the criteria invite; {@code instrumentId} is the instrument they are invited for, null when they play none. */
public record ResolvedInvitee(ConvocationMember member, Long instrumentId, InviteeOrigin origin) {
    public Long userId() {
        return member.userId();
    }
}
