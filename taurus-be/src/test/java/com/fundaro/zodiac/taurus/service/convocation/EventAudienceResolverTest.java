package com.fundaro.zodiac.taurus.service.convocation;

import com.fundaro.zodiac.taurus.domain.convocation.ConvocationMode;
import com.fundaro.zodiac.taurus.domain.convocation.EventAudience;
import com.fundaro.zodiac.taurus.domain.enumeration.RoleEnum;
import com.fundaro.zodiac.taurus.domain.enumeration.StateEnum;
import com.fundaro.zodiac.taurus.domain.enumeration.TenantFeature;
import com.fundaro.zodiac.taurus.repository.UsersRepository;
import com.fundaro.zodiac.taurus.repository.projection.UserRoleProjection;
import com.fundaro.zodiac.taurus.security.AuthoritiesConstants;
import com.fundaro.zodiac.taurus.service.TenantFeatureService;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EventAudienceResolverTest {
    private final UsersRepository users = mock(UsersRepository.class);
    private final TenantFeatureService features = mock(TenantFeatureService.class);
    private final EventAudienceResolver resolver = new EventAudienceResolver(users, features);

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

    private static UserRoleProjection role(String keycloakId, RoleEnum role) {
        UserRoleProjection projection = mock(UserRoleProjection.class);
        when(projection.getKeycloakId()).thenReturn(keycloakId);
        when(projection.getRole()).thenReturn(role);
        return projection;
    }
}
