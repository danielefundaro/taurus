package com.fundaro.zodiac.taurus.service.convocation;

import com.fundaro.zodiac.taurus.domain.convocation.ConvocationMember;
import com.fundaro.zodiac.taurus.domain.convocation.ConvocationRule;
import com.fundaro.zodiac.taurus.domain.convocation.ConvocationRuleType;
import com.fundaro.zodiac.taurus.domain.convocation.InviteeOrigin;
import com.fundaro.zodiac.taurus.domain.convocation.ResolvedInvitee;
import com.fundaro.zodiac.taurus.domain.enumeration.StateEnum;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Turns the criteria into the list of the invitees. It reads nothing: the same criteria, members and state always give
 * the same list, whether it is saved, previewed or compared with the saved one.
 */
public final class ConvocationResolver {
    private ConvocationResolver() {
    }

    /**
     * The active members with an instrument among the criteria, plus the named ones, minus the excluded ones, limited to
     * who can take part in an event in this state. Who plays more than one of the instruments is invited for the first
     * of their profile; who is only named, for their first instrument.
     */
    public static List<ResolvedInvitee> resolve(Collection<ConvocationRule> rules, Collection<ConvocationMember> members, StateEnum state) {
        Set<Long> instruments = new LinkedHashSet<>();
        Set<Long> named = new HashSet<>();
        Set<Long> excluded = new HashSet<>();
        for (ConvocationRule rule : rules)
            switch (rule.type()) {
                case INSTRUMENT -> instruments.add(rule.instrumentId());
                case USER -> named.add(rule.userId());
                case EXCLUDED_USER -> excluded.add(rule.userId());
            }
        List<ResolvedInvitee> result = new ArrayList<>();
        for (ConvocationMember member : members) {
            if (!member.active() || excluded.contains(member.userId()) || !member.participates(state)) continue;
            Long matching = member.instruments().keySet().stream().filter(instruments::contains).findFirst().orElse(null);
            if (matching != null) result.add(new ResolvedInvitee(member, matching, InviteeOrigin.INSTRUMENT));
            else if (named.contains(member.userId())) result.add(new ResolvedInvitee(member, firstInstrument(member), InviteeOrigin.USER));
        }
        return result;
    }

    /**
     * The named people who would not see an event in this state: an external user on a complete event, or who manages the
     * tenant without taking part in its events. A draft accepts everyone, and its publication repeats the check. Who is
     * no longer active is not an error: they are simply not invited.
     */
    public static List<ConvocationMember> incompatible(Collection<ConvocationRule> rules, Collection<ConvocationMember> members, StateEnum state) {
        if (state == null || state == StateEnum.DRAFT) return List.of();
        Set<Long> named = new HashSet<>();
        Set<Long> excluded = new HashSet<>();
        for (ConvocationRule rule : rules) {
            if (rule.type() == ConvocationRuleType.USER) named.add(rule.userId());
            if (rule.type() == ConvocationRuleType.EXCLUDED_USER) excluded.add(rule.userId());
        }
        return members.stream()
            .filter(member -> member.active() && named.contains(member.userId()) && !excluded.contains(member.userId()) && !member.participates(state))
            .toList();
    }

    private static Long firstInstrument(ConvocationMember member) {
        return member.instruments().keySet().stream().findFirst().orElse(null);
    }
}
