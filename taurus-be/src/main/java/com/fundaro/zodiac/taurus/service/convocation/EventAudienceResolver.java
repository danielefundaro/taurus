package com.fundaro.zodiac.taurus.service.convocation;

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

import java.util.Collection;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.springframework.stereotype.Component;

/**
 * Reads who is expected to answer the events and whether the tenant uses the convocations. Dashboard, preparation and
 * calendar ask here for the active members, so they count the same people; the statistics ask here for whoever belonged to
 * the tenant when a past event took place.
 */
@Component
public class EventAudienceResolver {
    private static final List<RoleEnum> PARTICIPANT_ROLES = List.of(RoleEnum.ROLE_USER, RoleEnum.ROLE_USER_EXTERNAL);

    private final UsersRepository users;
    private final TenantFeatureService tenantFeatures;
    private final ConvocationRepository convocations;

    public EventAudienceResolver(UsersRepository users, TenantFeatureService tenantFeatures, ConvocationRepository convocations) {
        this.users = users;
        this.tenantFeatures = tenantFeatures;
        this.convocations = convocations;
    }

    /** The audience of the events that address the whole association, read with one query. */
    public EventAudience association() {
        Set<String> internal = new HashSet<>();
        Set<String> external = new HashSet<>();
        for (UserRoleProjection entry : users.findActiveUserRoles(PARTICIPANT_ROLES)) {
            if (entry.getRole() == RoleEnum.ROLE_USER) internal.add(entry.getKeycloakId());
            if (entry.getRole() == RoleEnum.ROLE_USER_EXTERNAL) external.add(entry.getKeycloakId());
        }
        return EventAudience.of(internal, external);
    }

    /** Everyone a past event may have expected, active today or not, read with one query. */
    public List<PastMember> pastMembers() {
        return convocations.pastMembers(tenantCode());
    }

    public Optional<PastMember> pastMember(Long userId) {
        return convocations.pastMember(tenantCode(), userId);
    }

    public Optional<PastMember> pastMember(String keycloakId) {
        return convocations.pastMember(tenantCode(), keycloakId);
    }

    /** Off, every event addresses the whole association, whatever mode it has saved. */
    public boolean convocationsEnabled() {
        return tenantFeatures.isEnabled(TenantFeature.EVENT_CONVOCATIONS);
    }

    /** Whether the saved list of the invitees decides who is expected. */
    public boolean selective(ConvocationMode mode) {
        return mode == ConvocationMode.SELECTED && convocationsEnabled();
    }

    /** The states in which an event of the whole association expects an answer from who has these authorities. */
    public static Set<StateEnum> expectedStates(Collection<String> authorities) {
        boolean internal = authorities.contains(AuthoritiesConstants.USER);
        boolean external = authorities.contains(AuthoritiesConstants.USER_EXTERNAL);
        Set<StateEnum> states = EnumSet.noneOf(StateEnum.class);
        for (StateEnum state : StateEnum.values()) if (EventAudience.expects(state, internal, external)) states.add(state);
        return states;
    }

    private static String tenantCode() {
        return TenantContext.getTenantCode().orElseThrow(() -> new IllegalStateException("Tenant context is required to read the members"));
    }
}
