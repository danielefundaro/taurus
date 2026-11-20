package com.fundaro.zodiac.taurus.service.user.impl;

import com.fundaro.zodiac.taurus.domain.criteria.CalendarEventsCriteria;
import com.fundaro.zodiac.taurus.domain.criteria.filter.StateFilter;
import com.fundaro.zodiac.taurus.domain.enumeration.StateEnum;
import com.fundaro.zodiac.taurus.service.dto.CalendarEventsDTO;
import com.fundaro.zodiac.taurus.service.dto.BulkAvailabilityResultDTO;
import com.fundaro.zodiac.taurus.service.user.CalendarEventsService;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.stereotype.Service;

/**
 * The calendar of members. The management service already gives every caller who does not manage the tenant the member
 * view of the participants, with only their own identifier; this facade narrows the states and, for the external
 * members, the participants to the caller alone.
 */
@Service("LowPermissionsCalendarEventsService")
public class CalendarEventsServiceImpl implements CalendarEventsService {
    private final com.fundaro.zodiac.taurus.service.CalendarEventsService delegate;

    public CalendarEventsServiceImpl(com.fundaro.zodiac.taurus.service.CalendarEventsService delegate) {
        this.delegate = delegate;
    }

    protected List<StateEnum> getVisibleStates() {
        return List.of(StateEnum.COMPLETE, StateEnum.PUBLIC);
    }

    /** Whether the caller receives the answers and presences of the other participants, or only their own. */
    protected boolean showsOtherParticipants() {
        return true;
    }

    public Optional<CalendarEventsDTO> findOne(Long id, AbstractAuthenticationToken token) {
        return delegate.findOne(id, token).filter(dto -> getVisibleStates().contains(dto.getState())).map(this::mask);
    }

    public Page<CalendarEventsDTO> findEntitiesByCriteria(CalendarEventsCriteria criteria, Pageable pageable, AbstractAuthenticationToken token) {
        StateFilter state = new StateFilter();
        state.setIn(getVisibleStates());
        criteria.setState(state);
        return delegate.findEntitiesByCriteria(criteria, pageable, token).map(this::mask);
    }

    public CalendarEventsDTO setAvailability(Long eventId, boolean available, AbstractAuthenticationToken token) {
        return mask(delegate.setAvailability(eventId, available, token));
    }

    public CalendarEventsDTO cancelAvailability(Long eventId, AbstractAuthenticationToken token) {
        return mask(delegate.cancelAvailability(eventId, token));
    }

    public CalendarEventsDTO setReminderMinutes(Long eventId, Integer minutes, AbstractAuthenticationToken token) {
        return mask(delegate.setReminderMinutes(eventId, minutes, token));
    }

    public Integer findReminderMinutes(Long eventId, AbstractAuthenticationToken token) {
        return delegate.findReminderMinutes(eventId, token);
    }

    public BulkAvailabilityResultDTO setSeriesAvailability(Long seriesId, Boolean available, AbstractAuthenticationToken token) {
        return delegate.setSeriesAvailability(seriesId, available, getVisibleStates(), token);
    }

    private CalendarEventsDTO mask(CalendarEventsDTO dto) {
        dto.setFee(null);
        dto.setCosts(null);
        if (!showsOtherParticipants()) {
            // The entries of the others come without an identifier: what keeps one is the caller's own.
            if (dto.getAvailableUsers() != null) dto.setAvailableUsers(dto.getAvailableUsers().stream().filter(entry -> Objects.nonNull(entry.getIndex())).toList());
            if (dto.getUnavailableUsers() != null) dto.setUnavailableUsers(dto.getUnavailableUsers().stream().filter(entry -> Objects.nonNull(entry.getIndex())).toList());
            if (dto.getPresentUsers() != null) dto.setPresentUsers(dto.getPresentUsers().stream().filter(entry -> Objects.nonNull(entry.getIndex())).toList());
        }
        return dto;
    }
}
