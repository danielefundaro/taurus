package com.fundaro.zodiac.taurus.service.user.impl;

import com.fundaro.zodiac.taurus.domain.criteria.CalendarEventsCriteria;
import com.fundaro.zodiac.taurus.domain.enumeration.StateEnum;
import com.fundaro.zodiac.taurus.service.CalendarEventsService;
import com.fundaro.zodiac.taurus.service.dto.CalendarEventsDTO;
import com.fundaro.zodiac.taurus.service.dto.EventCostDTO;
import com.fundaro.zodiac.taurus.service.dto.EventPresentUserDTO;
import com.fundaro.zodiac.taurus.service.dto.EventUserEntryDTO;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * What the facades of members and external members add to the member view of the management service: the states their
 * role may see, no fee or costs, and for the external members only their own answer and presence.
 */
class CalendarEventsServiceImplTest {

    private final CalendarEventsService delegate = mock(CalendarEventsService.class);
    private final JwtAuthenticationToken token = token();

    @Test
    void membersSeeCompleteAndPublicEventsWithTheOtherParticipants() {
        CalendarEventsDTO event = memberView();
        when(delegate.findEntitiesByCriteria(any(CalendarEventsCriteria.class), any(Pageable.class), any())).thenReturn(new PageImpl<>(List.of(event)));
        CalendarEventsCriteria criteria = new CalendarEventsCriteria();

        new CalendarEventsServiceImpl(delegate).findEntitiesByCriteria(criteria, Pageable.ofSize(20), token);

        assertThat(criteria.getState().getIn()).containsExactlyInAnyOrder(StateEnum.COMPLETE, StateEnum.PUBLIC);
        assertThat(event.getFee()).isNull();
        assertThat(event.getCosts()).isNull();
        assertThat(event.getAvailableUsers()).extracting(EventUserEntryDTO::getName).containsExactly("Anna", "Bruno");
        assertThat(event.getUnavailableUsers()).extracting(EventUserEntryDTO::getName).containsExactly("Carla");
        assertThat(event.getPresentUsers()).extracting(EventPresentUserDTO::getName).containsExactly("Anna", "Bruno");
    }

    @Test
    void externalMembersSeePublicEventsWithOnlyTheirOwnAnswerAndPresence() {
        CalendarEventsDTO event = memberView();
        when(delegate.findEntitiesByCriteria(any(CalendarEventsCriteria.class), any(Pageable.class), any())).thenReturn(new PageImpl<>(List.of(event)));
        CalendarEventsCriteria criteria = new CalendarEventsCriteria();

        new com.fundaro.zodiac.taurus.service.user.external.impl.CalendarEventsServiceImpl(delegate).findEntitiesByCriteria(criteria, Pageable.ofSize(20), token);

        assertThat(criteria.getState().getIn()).containsExactly(StateEnum.PUBLIC);
        assertThat(event.getFee()).isNull();
        assertThat(event.getCosts()).isNull();
        assertThat(event.getAvailableUsers()).extracting(EventUserEntryDTO::getName).containsExactly("Anna");
        assertThat(event.getUnavailableUsers()).isEmpty();
        assertThat(event.getPresentUsers()).extracting(EventPresentUserDTO::getName).containsExactly("Anna");
    }

    @Test
    void theAnswerOfAnExternalMemberComesBackWithTheSameRestrictions() {
        CalendarEventsDTO event = memberView();
        when(delegate.setAvailability(3L, true, token)).thenReturn(event);

        new com.fundaro.zodiac.taurus.service.user.external.impl.CalendarEventsServiceImpl(delegate).setAvailability(3L, true, token);

        assertThat(event.getAvailableUsers()).extracting(EventUserEntryDTO::getIndex).containsExactly(7L);
        assertThat(event.getPresentUsers()).extracting(EventPresentUserDTO::getIndex).containsExactly(7L);
    }

    /** The event as the management service gives it to who does not manage the calendar: only the own entry keeps its identifier. */
    private static CalendarEventsDTO memberView() {
        CalendarEventsDTO event = new CalendarEventsDTO();
        event.setFee(new BigDecimal("350.00"));
        event.setCosts(List.of(new EventCostDTO()));
        event.setAvailableUsers(List.of(entry(7L, "Anna"), entry(null, "Bruno")));
        event.setUnavailableUsers(List.of(entry(null, "Carla")));
        event.setPresentUsers(List.of(presence(7L, "Anna"), presence(null, "Bruno")));
        return event;
    }

    private static EventUserEntryDTO entry(Long id, String name) {
        EventUserEntryDTO entry = new EventUserEntryDTO();
        entry.setIndex(id);
        entry.setName(name);
        return entry;
    }

    private static EventPresentUserDTO presence(Long id, String name) {
        EventPresentUserDTO presence = new EventPresentUserDTO();
        presence.setIndex(id);
        presence.setName(name);
        return presence;
    }

    private static JwtAuthenticationToken token() {
        Instant now = Instant.now();
        Jwt jwt = Jwt.withTokenValue("token")
            .header("alg", "none")
            .subject("member")
            .claim("tenant", "BMCDG")
            .issuedAt(now)
            .expiresAt(now.plusSeconds(300))
            .build();
        return new JwtAuthenticationToken(jwt);
    }
}
