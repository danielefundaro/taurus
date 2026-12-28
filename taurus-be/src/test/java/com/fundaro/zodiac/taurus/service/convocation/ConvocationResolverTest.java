package com.fundaro.zodiac.taurus.service.convocation;

import com.fundaro.zodiac.taurus.domain.convocation.ConvocationMember;
import com.fundaro.zodiac.taurus.domain.convocation.ConvocationRule;
import com.fundaro.zodiac.taurus.domain.convocation.InviteeOrigin;
import com.fundaro.zodiac.taurus.domain.convocation.ResolvedInvitee;
import com.fundaro.zodiac.taurus.domain.enumeration.StateEnum;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import static com.fundaro.zodiac.taurus.domain.convocation.ConvocationRule.excluded;
import static com.fundaro.zodiac.taurus.domain.convocation.ConvocationRule.instrument;
import static com.fundaro.zodiac.taurus.domain.convocation.ConvocationRule.user;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

class ConvocationResolverTest {
    private static final long TRUMPET = 10;
    private static final long CLARINET = 11;
    private static final long FLUTE = 12;

    private final ConvocationMember trumpet = member(1, true, true, false, TRUMPET);
    private final ConvocationMember both = member(2, true, true, false, FLUTE, CLARINET, TRUMPET);
    private final ConvocationMember external = member(3, true, false, true, TRUMPET);
    private final ConvocationMember inactive = member(4, false, true, false, TRUMPET);
    private final ConvocationMember manager = member(5, true, false, false, TRUMPET);
    private final ConvocationMember singer = member(6, true, true, false);
    private final List<ConvocationMember> members = List.of(trumpet, both, external, inactive, manager, singer);

    @Test
    void invitesTheSectionsWithTheFirstMatchingInstrumentOfEachProfile() {
        assertThat(ConvocationResolver.resolve(List.of(instrument(TRUMPET), instrument(CLARINET)), members, StateEnum.COMPLETE))
            .extracting(ResolvedInvitee::userId, ResolvedInvitee::instrumentId, ResolvedInvitee::origin)
            .containsExactly(tuple(1L, TRUMPET, InviteeOrigin.INSTRUMENT), tuple(2L, CLARINET, InviteeOrigin.INSTRUMENT));
    }

    @Test
    void addsTheNamedPeopleAndTakesOffTheExcludedOnes() {
        assertThat(ConvocationResolver.resolve(List.of(instrument(TRUMPET), user(6L), user(2L), excluded(1L)), members, StateEnum.COMPLETE))
            .extracting(ResolvedInvitee::userId, ResolvedInvitee::instrumentId, ResolvedInvitee::origin)
            // Named and in the section: the criterion of the instrument decides for which one.
            .containsExactly(tuple(2L, TRUMPET, InviteeOrigin.INSTRUMENT), tuple(6L, null, InviteeOrigin.USER));
        assertThat(ConvocationResolver.resolve(List.of(user(2L)), members, StateEnum.COMPLETE))
            .extracting(ResolvedInvitee::instrumentId, ResolvedInvitee::origin).containsExactly(tuple(FLUTE, InviteeOrigin.USER));
        assertThat(ConvocationResolver.resolve(List.of(user(1L), excluded(1L)), members, StateEnum.COMPLETE)).isEmpty();
    }

    @Test
    void theStateOfTheEventDecidesWhoCanTakePart() {
        List<ConvocationRule> rules = List.of(instrument(TRUMPET));
        assertThat(ConvocationResolver.resolve(rules, members, StateEnum.COMPLETE)).extracting(ResolvedInvitee::userId).containsExactly(1L, 2L);
        assertThat(ConvocationResolver.resolve(rules, members, StateEnum.PUBLIC)).extracting(ResolvedInvitee::userId).containsExactly(1L, 2L, 3L);
        assertThat(ConvocationResolver.resolve(rules, members, StateEnum.DRAFT)).extracting(ResolvedInvitee::userId).containsExactly(1L, 2L, 3L);
    }

    @Test
    void aNamedPersonWhoWouldNotSeeTheEventIsAnErrorOnlyOnceItIsVisible() {
        List<ConvocationRule> rules = List.of(user(3L), user(4L), user(5L), user(1L));
        assertThat(ConvocationResolver.incompatible(rules, members, StateEnum.DRAFT)).isEmpty();
        assertThat(ConvocationResolver.incompatible(rules, members, StateEnum.COMPLETE)).containsExactly(external, manager);
        assertThat(ConvocationResolver.incompatible(rules, members, StateEnum.PUBLIC)).containsExactly(manager);
        assertThat(ConvocationResolver.incompatible(List.of(user(3L), excluded(3L)), members, StateEnum.COMPLETE)).isEmpty();
        assertThat(ConvocationResolver.incompatible(List.of(instrument(TRUMPET)), members, StateEnum.COMPLETE)).isEmpty();
    }

    @Test
    void withoutCriteriaNobodyIsInvited() {
        assertThat(ConvocationResolver.resolve(List.of(), members, StateEnum.PUBLIC)).isEmpty();
    }

    private static ConvocationMember member(long id, boolean active, boolean internal, boolean external, long... instruments) {
        Map<Long, String> played = new LinkedHashMap<>();
        for (long instrument : instruments) played.put(instrument, "Strumento " + instrument);
        return new ConvocationMember(id, "user-" + id, "Nome " + id, "Cognome " + id, active, internal, external, played);
    }
}
