package com.fundaro.zodiac.taurus.service.convocation;

import com.fundaro.zodiac.taurus.domain.convocation.ConvocationMember;
import com.fundaro.zodiac.taurus.domain.convocation.ConvocationMode;
import com.fundaro.zodiac.taurus.domain.convocation.EventAudience;
import com.fundaro.zodiac.taurus.domain.convocation.PastMember;
import com.fundaro.zodiac.taurus.domain.enumeration.RoleEnum;
import com.fundaro.zodiac.taurus.domain.enumeration.StateEnum;
import com.fundaro.zodiac.taurus.domain.enumeration.TenantFeature;
import com.fundaro.zodiac.taurus.multitenancy.TenantContext;
import com.fundaro.zodiac.taurus.repository.UsersRepository;
import com.fundaro.zodiac.taurus.repository.convocation.ConvocationRepository;
import com.fundaro.zodiac.taurus.repository.projection.UserRoleProjection;
import com.fundaro.zodiac.taurus.security.AuthoritiesConstants;
import com.fundaro.zodiac.taurus.service.TenantFeatureService;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EventAudienceResolverTest {
    private final UsersRepository users = mock(UsersRepository.class);
    private final TenantFeatureService features = mock(TenantFeatureService.class);
    private final ConvocationRepository convocations = mock(ConvocationRepository.class);
    private final EventAudienceResolver resolver = new EventAudienceResolver(users, features, convocations);

    @Test
    void aCompleteEventExpectsTheMembersAndAPublicOneTheExternalUsersToo() {
        List<UserRoleProjection> roles = List.of(role("member", RoleEnum.ROLE_USER), role("both", RoleEnum.ROLE_USER), role("both", RoleEnum.ROLE_USER_EXTERNAL),
            role("guest", RoleEnum.ROLE_USER_EXTERNAL));
        when(users.findActiveUserRoles(any())).thenReturn(roles);

        EventAudience audience = resolver.association();

        assertThat(audience.expected(StateEnum.COMPLETE)).containsExactlyInAnyOrder("member", "both");
        assertThat(audience.expected(StateEnum.PUBLIC)).containsExactlyInAnyOrder("member", "both", "guest");
        assertThat(audience.expected(StateEnum.DRAFT)).isEmpty();
        verify(users, times(1)).findActiveUserRoles(any());
    }

    @Test
    void theSameRuleAnswersForOnePersonFromTheirRoles() {
        assertThat(EventAudienceResolver.expectedStates(Set.of(AuthoritiesConstants.USER))).containsExactlyInAnyOrder(StateEnum.COMPLETE, StateEnum.PUBLIC);
        assertThat(EventAudienceResolver.expectedStates(Set.of(AuthoritiesConstants.USER_EXTERNAL))).containsExactly(StateEnum.PUBLIC);
        assertThat(EventAudienceResolver.expectedStates(Set.of(AuthoritiesConstants.ADMIN, AuthoritiesConstants.USER))).containsExactlyInAnyOrder(StateEnum.COMPLETE, StateEnum.PUBLIC);
        for (String manager : List.of(AuthoritiesConstants.SUPER_ADMIN, AuthoritiesConstants.ADMIN, AuthoritiesConstants.BOARD, AuthoritiesConstants.ARCHIVIST,
            AuthoritiesConstants.TREASURER))
            assertThat(EventAudienceResolver.expectedStates(Set.of(manager))).as(manager).isEmpty();
    }

    @Test
    void theSavedListDecidesOnlyForASelectiveEventAndWithTheFeatureOn() {
        assertThat(resolver.selective(ConvocationMode.SELECTED)).isFalse();
        when(features.isEnabled(TenantFeature.EVENT_CONVOCATIONS)).thenReturn(true);
        assertThat(resolver.selective(ConvocationMode.SELECTED)).isTrue();
        assertThat(resolver.selective(ConvocationMode.ALL)).isFalse();
        assertThat(resolver.selective(null)).isFalse();
    }

    @Test
    void aPastEventExpectsWhoBelongedToTheTenantWhenItStarted() {
        Instant start = Instant.parse("2026-05-10T19:00:00Z");
        ConvocationMember inactive = new ConvocationMember(1L, "member", "Anna", "Rossi", false, true, false, Map.of());

        assertThat(expected(inactive, start.minusSeconds(60), null)).as("entrato prima, oggi non attivo").isTrue();
        assertThat(expected(inactive, start, null)).as("entrato all'inizio").isTrue();
        assertThat(expected(inactive, start.plusSeconds(60), null)).as("entrato dopo").isFalse();
        assertThat(expected(inactive, start.minusSeconds(60), start.plusSeconds(60))).as("uscito dopo").isTrue();
        assertThat(expected(inactive, start.minusSeconds(60), start)).as("uscito all'inizio").isFalse();
        assertThat(expected(inactive, null, null)).as("mai entrato").isFalse();

        ConvocationMember guest = new ConvocationMember(2L, "guest", "Ester", "Verdi", true, false, true, Map.of());
        PastMember external = new PastMember(guest, start.minusSeconds(60), null);
        assertThat(external.expected(StateEnum.PUBLIC, start, false, false)).isTrue();
        assertThat(external.expected(StateEnum.COMPLETE, start, false, false)).isFalse();
        assertThat(external.expected(StateEnum.PUBLIC, start, true, false)).as("convocazione selettiva senza di loro").isFalse();
        assertThat(external.expected(StateEnum.PUBLIC, start, true, true)).isTrue();
        assertThat(new PastMember(guest, start.plusSeconds(60), null).expected(StateEnum.PUBLIC, start, true, true)).as("convocato ma entrato dopo").isFalse();
    }

    @Test
    void theTwoReadsStayApartAndTheSecondOneNamesTheTenant() {
        PastMember past = new PastMember(new ConvocationMember(1L, "member", "Anna", "Rossi", false, true, false, Map.of()), Instant.EPOCH, null);
        when(convocations.pastMembers("band")).thenReturn(List.of(past));
        when(convocations.pastMember("band", 1L)).thenReturn(Optional.of(past));
        when(convocations.pastMember("band", "member")).thenReturn(Optional.of(past));

        TenantContext.run("band", () -> {
            assertThat(resolver.pastMembers()).containsExactly(past);
            assertThat(resolver.pastMember(1L)).contains(past);
            assertThat(resolver.pastMember("member")).contains(past);
            verify(users, never()).findActiveUserRoles(any());

            assertThat(resolver.association().everyone()).as("chi non è attivo resta fuori dalla lettura di dashboard e preparazione").isEmpty();
        });
        assertThatThrownBy(resolver::pastMembers).isInstanceOf(IllegalStateException.class);
    }

    private static boolean expected(ConvocationMember member, Instant joinedAt, Instant leftAt) {
        return new PastMember(member, joinedAt, leftAt).expected(StateEnum.COMPLETE, Instant.parse("2026-05-10T19:00:00Z"), false, false);
    }

    private static UserRoleProjection role(String keycloakId, RoleEnum role) {
        UserRoleProjection projection = mock(UserRoleProjection.class);
        when(projection.getKeycloakId()).thenReturn(keycloakId);
        when(projection.getRole()).thenReturn(role);
        return projection;
    }
}
