package com.fundaro.zodiac.taurus.service.impl;

import com.fundaro.zodiac.taurus.domain.CalendarEventAvailability;
import com.fundaro.zodiac.taurus.domain.CalendarEventPresence;
import com.fundaro.zodiac.taurus.domain.CalendarEvents;
import com.fundaro.zodiac.taurus.domain.Users;
import com.fundaro.zodiac.taurus.domain.convocation.CalendarEventInvitee;
import com.fundaro.zodiac.taurus.domain.convocation.ConvocationMode;
import com.fundaro.zodiac.taurus.domain.criteria.CalendarEventsCriteria;
import com.fundaro.zodiac.taurus.domain.criteria.CalendarEventsCriteria.ConvokedAudience;
import com.fundaro.zodiac.taurus.domain.enumeration.StateEnum;
import com.fundaro.zodiac.taurus.domain.enumeration.TenantFeature;
import com.fundaro.zodiac.taurus.rabbitmq.EventReminderProducer;
import com.fundaro.zodiac.taurus.repository.CalendarEventsRepository;
import com.fundaro.zodiac.taurus.repository.UsersRepository;
import com.fundaro.zodiac.taurus.repository.convocation.ConvocationRepository.OwnInvitation;
import com.fundaro.zodiac.taurus.security.RoleGroups;
import com.fundaro.zodiac.taurus.security.SecurityUtils;
import com.fundaro.zodiac.taurus.service.CalendarEventsService;
import com.fundaro.zodiac.taurus.service.TenantFeatureService;
import com.fundaro.zodiac.taurus.service.convocation.ConvocationService;
import com.fundaro.zodiac.taurus.service.convocation.EventAudienceResolver;
import com.fundaro.zodiac.taurus.service.dto.CalendarEventsDTO;
import com.fundaro.zodiac.taurus.service.dto.EventPresentUserDTO;
import com.fundaro.zodiac.taurus.service.dto.EventUserEntryDTO;
import com.fundaro.zodiac.taurus.service.dto.BulkAvailabilityResultDTO;
import com.fundaro.zodiac.taurus.service.mapper.CalendarEventsMapper;
import com.fundaro.zodiac.taurus.web.rest.errors.RequestAlertException;

import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tech.jhipster.service.filter.LongFilter;
import org.springframework.beans.factory.annotation.Autowired;
import com.fundaro.zodiac.taurus.service.calendarfeed.CalendarFeedEventLifecycle;

@Service
@Transactional
public class CalendarEventsServiceImpl
    extends CommonOpenSearchServiceImpl<CalendarEvents, CalendarEventsDTO, CalendarEventsCriteria, CalendarEventsMapper, CalendarEventsRepository>
    implements CalendarEventsService {

    private final UsersRepository usersRepository;
    private final EventReminderProducer reminderProducer;
    private final TenantFeatureService tenantFeatureService;
    private CalendarFeedEventLifecycle calendarFeedLifecycle;
    private ConvocationService convocations;

    public CalendarEventsServiceImpl(
        CalendarEventsRepository repository,
        CalendarEventsMapper mapper,
        UsersRepository usersRepository,
        EventReminderProducer reminderProducer,
        TenantFeatureService tenantFeatureService
    ) {
        super(repository, mapper, CalendarEventsService.class, CalendarEvents.class);
        this.usersRepository = usersRepository;
        this.reminderProducer = reminderProducer;
        this.tenantFeatureService = tenantFeatureService;
    }

    @Autowired
    void setCalendarFeedLifecycle(CalendarFeedEventLifecycle value) {
        this.calendarFeedLifecycle = value;
    }

    @Autowired
    void setConvocations(ConvocationService value) {
        this.convocations = value;
    }

    @Override
    public CalendarEventsDTO save(CalendarEventsDTO dto, AbstractAuthenticationToken token) {
        applyDefaultEndDate(dto);
        if (!financeEnabled()) {
            dto.setFee(null);
            dto.setCosts(List.of());
        }
        CalendarEvents entity = getMapper().toEntity(dto);
        entity.setAvailabilities(new ArrayList<>());
        entity.setPresences(new ArrayList<>());
        if (calendarFeedLifecycle != null) calendarFeedLifecycle.apply(entity, null);
        CalendarEventsDTO result = saveEntity(entity, token, true);
        if (dto.getConvocation() != null && convocations != null) {
            convocations.initialize(entity, dto.getConvocation(), token);
            result.setConvocationMode(entity.getConvocationMode());
        }
        return featureSafe(personal(result, audienceOf(token)));
    }

    @Override
    public CalendarEventsDTO update(Long id, CalendarEventsDTO dto, AbstractAuthenticationToken token) {
        applyDefaultEndDate(dto);
        CalendarEvents entity = findEntity(id);
        StateEnum previousState = entity.getState();
        CalendarFeedEventLifecycle.Snapshot feedBefore = calendarFeedLifecycle == null ? null : calendarFeedLifecycle.snapshot(entity);
        boolean financeEnabled = financeEnabled();
        java.math.BigDecimal persistedFee = entity.getFee();
        CalendarEvents values = getMapper().toEntity(dto);
        getMapper().partialUpdate(entity, dto);
        if (!financeEnabled) entity.setFee(persistedFee);
        if (entity.getSeries() != null) entity.setSeriesException(true);
        if (financeEnabled) {
            entity.getCosts().clear();
            if (values.getCosts() != null) entity.getCosts().addAll(values.getCosts());
        }
        if (calendarFeedLifecycle != null) calendarFeedLifecycle.apply(entity, feedBefore);
        CalendarEventsDTO result = featureSafe(saveEntity(entity, token, false));
        reminderProducer.rescheduleForAvailableUsers(result, availableUsers(entity));
        // After the reminders: whoever leaves the invitees with the new state loses the one just planned again.
        if (convocations != null) convocations.stateChanged(entity, previousState, token);
        return personal(result, audienceOf(token));
    }

    @Override
    public CalendarEventsDTO partialUpdate(Long id, CalendarEventsDTO dto, AbstractAuthenticationToken token) {
        return update(id, dto, token);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<CalendarEventsDTO> findOne(Long id, AbstractAuthenticationToken token) {
        Audience audience = audienceOf(token);
        return super.findOne(id, token).map(dto -> visibleTo(dto, audience));
    }

    @Override
    @Transactional(readOnly = true)
    public Page<CalendarEventsDTO> findEntitiesByCriteria(
        CalendarEventsCriteria criteria,
        Pageable pageable,
        AbstractAuthenticationToken token
    ) {
        Audience audience = audienceOf(token);
        if (!audience.manager() && criteria.getPresentUserId() != null) {
            // The presences of another member are not a search key: the filter can only mean the caller's own.
            if (audience.ownId() == null) return Page.empty(pageable);
            LongFilter own = new LongFilter();
            own.setEquals(audience.ownId());
            criteria.setPresentUserId(own);
        }
        criteria.convokedFor(Boolean.TRUE.equals(criteria.getConvokedOnly()) ? new ConvokedAudience(audience.subject(), audience.expectedStates(), audience.convocations()) : null);
        Page<CalendarEventsDTO> page = super.findEntitiesByCriteria(criteria, pageable, token);
        // The invitations of the page are read together, before each event is adapted to the caller.
        personal(page.getContent(), audience);
        return page.map(dto -> withoutOthersData(dto, audience));
    }

    @Override
    protected Specification<CalendarEvents> buildSpecification(CalendarEventsCriteria criteria) {
        return super.buildSpecification(criteria).and((root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (criteria == null) return cb.conjunction();
            addRangeFilter(predicates, cb, root.get("startDate"), criteria.getStartDate());
            addRangeFilter(predicates, cb, root.get("endDate"), criteria.getEndDate());
            addStringFilter(predicates, cb, root.get("location"), criteria.getLocation());
            addFilter(predicates, cb, root.get("state"), criteria.getState());
            if (criteria.getPresentUserId() != null) {
                query.distinct(true);
                addFilter(predicates, cb, root.join("presences").join("user").get("id"), criteria.getPresentUserId());
            }
            criteria.optionalConvokedAudience().ifPresent(audience -> {
                Predicate expected = audience.expectedStates().isEmpty() ? cb.disjunction() : root.get("state").in(audience.expectedStates());
                if (!audience.selective()) {
                    predicates.add(expected);
                    return;
                }
                Subquery<Long> invited = query.subquery(Long.class);
                Root<CalendarEventInvitee> invitee = invited.from(CalendarEventInvitee.class);
                Root<Users> person = invited.from(Users.class);
                invited.select(invitee.get("id")).where(
                    cb.equal(invitee.get("eventId"), root.get("id")),
                    cb.isFalse(invitee.get("deleted")),
                    cb.equal(person.get("id"), invitee.get("userId")),
                    cb.equal(person.get("keycloakId"), audience.subject())
                );
                predicates.add(cb.or(
                    cb.and(cb.equal(root.get("convocationMode"), ConvocationMode.ALL), expected),
                    cb.and(cb.equal(root.get("convocationMode"), ConvocationMode.SELECTED), cb.exists(invited))
                ));
            });
            return cb.and(predicates.toArray(Predicate[]::new));
        });
    }

    @Override
    public CalendarEventsDTO setAvailability(Long eventId, boolean available, AbstractAuthenticationToken token) {
        CalendarEvents event = findEntity(eventId);
        Users user = currentUser(token);
        CalendarEventAvailability response = event.getAvailabilities().stream()
            .filter(entry -> entry.getUser().getId().equals(user.getId()))
            .findFirst()
            .orElseGet(() -> {
                CalendarEventAvailability newResponse = new CalendarEventAvailability();
                newResponse.setUser(user);
                event.getAvailabilities().add(newResponse);
                return newResponse;
            });
        response.setAvailability(available
            ? CalendarEventAvailability.Availability.AVAILABLE
            : CalendarEventAvailability.Availability.UNAVAILABLE);
        response.setResponseDate(new Date());
        CalendarEventsDTO result = saveEntity(event, token, false);
        if (available) {
            reminderProducer.scheduleIfNeeded(result, user.getKeycloakId(), response.getReminderMinutes());
        } else {
            reminderProducer.cancelPending(eventId, user.getKeycloakId());
        }
        return visibleTo(result, audienceOf(token, user));
    }

    @Override
    public CalendarEventsDTO cancelAvailability(Long eventId, AbstractAuthenticationToken token) {
        CalendarEvents event = findEntity(eventId);
        Users user = currentUser(token);
        event.getAvailabilities().removeIf(entry -> entry.getUser().getId().equals(user.getId()));
        CalendarEventsDTO result = saveEntity(event, token, false);
        reminderProducer.cancelPending(eventId, user.getKeycloakId());
        return visibleTo(result, audienceOf(token, user));
    }

    @Override
    public CalendarEventsDTO setReminderMinutes(Long eventId, Integer minutes, AbstractAuthenticationToken token) {
        if (minutes != null && (minutes < 0 || minutes > 1440)) {
            throw new RequestAlertException(HttpStatus.BAD_REQUEST, "Reminder must be between 0 and 1440 minutes", getEntityName(), "calendar.reminder.invalid").with("maximum", 1440);
        }
        CalendarEvents event = findEntity(eventId);
        Users user = currentUser(token);
        CalendarEventAvailability response = event.getAvailabilities().stream()
            .filter(entry -> entry.getUser().getId().equals(user.getId()))
            .filter(entry -> entry.getAvailability() == CalendarEventAvailability.Availability.AVAILABLE)
            .findFirst()
            .orElseThrow(() ->
                new RequestAlertException(HttpStatus.CONFLICT, "Availability must be confirmed before setting a reminder", getEntityName(), "calendar.reminder.availabilityMissing")
            );
        response.setReminderMinutes(minutes);
        CalendarEventsDTO result = saveEntity(event, token, false);
        reminderProducer.scheduleIfNeeded(result, user.getKeycloakId(), minutes);
        return visibleTo(result, audienceOf(token, user));
    }

    @Override
    @Transactional(readOnly = true)
    public Integer findReminderMinutes(Long eventId, AbstractAuthenticationToken token) {
        CalendarEvents event = findEntity(eventId);
        Users user = currentUser(token);
        return event.getAvailabilities().stream()
            .filter(entry -> entry.getUser().getId().equals(user.getId()))
            .findFirst()
            .map(CalendarEventAvailability::getReminderMinutes)
            .orElse(null);
    }

    @Override
    public CalendarEventsDTO setPresentUsers(Long eventId, List<EventPresentUserDTO> presentUsers, AbstractAuthenticationToken token) {
        CalendarEvents event = findEntity(eventId);
        event.getPresences().clear();
        // Flush orphan removals before inserting the replacement rows. Otherwise
        // Hibernate can insert first and violate the unique (event_id, user_id) constraint.
        getRepository().flush();
        if (presentUsers != null) {
            presentUsers.forEach(dto -> {
                CalendarEventPresence presence = new CalendarEventPresence();
                presence.setUser(usersRepository.getReferenceById(dto.getIndex()));
                presence.setArrivalTime(dto.getArrivalTime());
                presence.setNote(dto.getNote());
                event.getPresences().add(presence);
            });
        }
        return featureSafe(personal(saveEntity(event, token, false), audienceOf(token)));
    }

    @Override
    public BulkAvailabilityResultDTO setSeriesAvailability(
        Long seriesId,
        Boolean available,
        List<StateEnum> visibleStates,
        AbstractAuthenticationToken token
    ) {
        Users user = currentUser(token);
        Date now = new Date();
        List<CalendarEvents> events = getRepository().findAllBySeries_IdOrderByOriginalStartDateAsc(seriesId).stream()
            .filter(event -> !event.getDeleted())
            .filter(event -> event.getStartDate() != null && !event.getStartDate().before(now))
            .filter(event -> visibleStates == null || visibleStates.contains(event.getState()))
            .toList();
        for (CalendarEvents event : events) {
            if (available == null) {
                event.getAvailabilities().removeIf(entry -> entry.getUser().getId().equals(user.getId()));
                reminderProducer.cancelPending(event.getId(), user.getKeycloakId());
                continue;
            }
            CalendarEventAvailability response = event.getAvailabilities().stream()
                .filter(entry -> entry.getUser().getId().equals(user.getId()))
                .findFirst()
                .orElseGet(() -> {
                    CalendarEventAvailability newResponse = new CalendarEventAvailability();
                    newResponse.setUser(user);
                    event.getAvailabilities().add(newResponse);
                    return newResponse;
                });
            response.setAvailability(available
                ? CalendarEventAvailability.Availability.AVAILABLE
                : CalendarEventAvailability.Availability.UNAVAILABLE);
            response.setResponseDate(now);
        }
        getRepository().saveAll(events);
        getRepository().flush();
        if (available != null && available) {
            events.forEach(event ->
                reminderProducer.scheduleIfNeeded(
                    getMapper().toDto(event),
                    user.getKeycloakId(),
                    event.getAvailabilities().stream()
                        .filter(entry -> entry.getUser().getId().equals(user.getId()))
                        .findFirst()
                        .map(CalendarEventAvailability::getReminderMinutes)
                        .orElse(null)
                )
            );
        } else {
            events.forEach(event -> reminderProducer.cancelPending(event.getId(), user.getKeycloakId()));
        }
        return new BulkAvailabilityResultDTO(seriesId, events.size());
    }

    @Override
    public CalendarEventsDTO delete(Long id, AbstractAuthenticationToken token) {
        CalendarEvents event = findEntity(id);
        CalendarFeedEventLifecycle.Snapshot feedBefore = calendarFeedLifecycle == null ? null : calendarFeedLifecycle.snapshot(event);
        if (event.getSeries() != null) event.setSeriesExcluded(true);
        event.setDeleted(true);
        event.setEditBy(SecurityUtils.getUserIdFromAuthentication(token));
        event.setEditDate(new Date());
        if (calendarFeedLifecycle != null) calendarFeedLifecycle.apply(event, feedBefore);
        CalendarEventsDTO result = getMapper().toDto(getRepository().save(event));
        reminderProducer.cancelAllPending(id);
        return featureSafe(personal(result, audienceOf(token)));
    }

    private CalendarEvents findEntity(Long id) {
        return getRepository().findByIdAndDeletedFalse(id)
            .orElseThrow(() -> new RequestAlertException(HttpStatus.NOT_FOUND, "Entity not found", getEntityName(), "id.notFound"));
    }

    private Users currentUser(AbstractAuthenticationToken token) {
        return usersRepository.findByKeycloakIdAndDeletedFalse(SecurityUtils.getUserIdFromAuthentication(token))
            .orElseThrow(() -> new RequestAlertException(HttpStatus.FORBIDDEN, "Current user not found", "Users", "auth.user.inactive"));
    }

    private void applyDefaultEndDate(CalendarEventsDTO dto) {
        if (dto.getEndDate() == null && dto.getStartDate() != null) {
            dto.setEndDate(new Date(dto.getStartDate().getTime() + 3_600_000L));
        }
    }

    private Map<String, Integer> availableUsers(CalendarEvents event) {
        Map<String, Integer> result = new LinkedHashMap<>();
        event.getAvailabilities().stream()
            .filter(value -> value.getAvailability() == CalendarEventAvailability.Availability.AVAILABLE)
            .forEach(value -> result.put(value.getUser().getKeycloakId(), value.getReminderMinutes()));
        return result;
    }

    private boolean financeEnabled() {
        return tenantFeatureService.isEnabled(TenantFeature.FINANCE);
    }

    private CalendarEventsDTO featureSafe(CalendarEventsDTO dto) {
        if (!financeEnabled()) {
            dto.setFee(null);
            dto.setCosts(List.of());
        }
        return dto;
    }

    /**
     * Who reads an event. The managers of the tenant receive it whole; anyone else, the archivist and the members who
     * read through the facades of {@code service.user}, receives the member view: no fee or costs, the names of the
     * other participants without their identifiers, and no notes on presences. Their own identifier stays, so the
     * client can find its own answer, and the facade of the external members can keep only that.
     */
    private record Audience(boolean manager, Long ownId, String subject, Set<StateEnum> expectedStates, boolean convocations) {
        boolean owns(Long userId) {
            return ownId != null && Objects.equals(userId, ownId);
        }
    }

    private Audience audienceOf(AbstractAuthenticationToken token) {
        boolean manager = RoleGroups.isTenantManager(token);
        String keycloakId = token == null ? null : SecurityUtils.getUserIdFromAuthentication(token);
        Long ownId = manager || keycloakId == null ? null : usersRepository.findByKeycloakIdAndDeletedFalse(keycloakId).map(Users::getId).orElse(null);
        return audience(token, manager, ownId, keycloakId);
    }

    private Audience audienceOf(AbstractAuthenticationToken token, Users caller) {
        return audience(token, RoleGroups.isTenantManager(token), caller.getId(), caller.getKeycloakId());
    }

    private Audience audience(AbstractAuthenticationToken token, boolean manager, Long ownId, String subject) {
        Set<String> authorities = token == null ? Set.of() : token.getAuthorities().stream().map(GrantedAuthority::getAuthority).collect(Collectors.toUnmodifiableSet());
        return new Audience(manager, ownId, subject, EventAudienceResolver.expectedStates(authorities), convocations != null && convocations.enabled());
    }

    private CalendarEventsDTO personal(CalendarEventsDTO dto, Audience audience) {
        personal(List.of(dto), audience);
        return dto;
    }

    /**
     * What the events ask of the caller: whether an answer is expected and, with a selective convocation, whether they
     * are invited and for which instrument. Nobody learns here who else is invited.
     */
    private void personal(List<CalendarEventsDTO> events, Audience audience) {
        List<Long> selective = !audience.convocations() ? List.of()
            : events.stream().filter(dto -> dto.getConvocationMode() == ConvocationMode.SELECTED).map(CalendarEventsDTO::getId).toList();
        Map<Long, OwnInvitation> own = selective.isEmpty() ? Map.of() : convocations.ownInvitations(selective, audience.subject());
        for (CalendarEventsDTO dto : events) {
            if (!audience.convocations()) dto.setConvocationMode(null);
            if (dto.getConvocationMode() != ConvocationMode.SELECTED) {
                dto.setExpectedToRespond(audience.expectedStates().contains(dto.getState()));
                continue;
            }
            OwnInvitation invitation = own.get(dto.getId());
            dto.setConvoked(invitation != null);
            // A draft is invisible to its invitees: nobody can answer it yet.
            dto.setExpectedToRespond(invitation != null && (dto.getState() == StateEnum.COMPLETE || dto.getState() == StateEnum.PUBLIC));
            if (invitation != null) {
                dto.setConvocationInstrumentId(invitation.instrumentId());
                dto.setConvocationInstrumentName(invitation.instrumentName());
            }
        }
    }

    private CalendarEventsDTO visibleTo(CalendarEventsDTO dto, Audience audience) {
        return withoutOthersData(personal(dto, audience), audience);
    }

    private CalendarEventsDTO withoutOthersData(CalendarEventsDTO dto, Audience audience) {
        featureSafe(dto);
        if (audience.manager()) return dto;
        dto.setFee(null);
        dto.setCosts(null);
        if (dto.getAvailableUsers() != null) dto.setAvailableUsers(dto.getAvailableUsers().stream().map(entry -> withoutOtherIdentifier(entry, audience)).toList());
        if (dto.getUnavailableUsers() != null) dto.setUnavailableUsers(dto.getUnavailableUsers().stream().map(entry -> withoutOtherIdentifier(entry, audience)).toList());
        if (dto.getPresentUsers() != null) {
            dto.setPresentUsers(dto.getPresentUsers().stream().map(entry -> {
                if (!audience.owns(entry.getIndex())) entry.setIndex(null);
                entry.setNote(null);
                return entry;
            }).toList());
        }
        return dto;
    }

    private static EventUserEntryDTO withoutOtherIdentifier(EventUserEntryDTO entry, Audience audience) {
        if (!audience.owns(entry.getIndex())) entry.setIndex(null);
        return entry;
    }
}
