package com.fundaro.zodiac.taurus.service.impl;

import com.fundaro.zodiac.taurus.domain.*;
import com.fundaro.zodiac.taurus.domain.criteria.CalendarEventsCriteria;
import com.fundaro.zodiac.taurus.rabbitmq.EventReminderProducer;
import com.fundaro.zodiac.taurus.repository.CalendarEventsRepository;
import com.fundaro.zodiac.taurus.repository.UsersRepository;
import com.fundaro.zodiac.taurus.service.dto.CalendarEventsDTO;
import com.fundaro.zodiac.taurus.service.dto.EventCostDTO;
import com.fundaro.zodiac.taurus.service.dto.EventPresentUserDTO;
import com.fundaro.zodiac.taurus.service.dto.EventUserEntryDTO;
import com.fundaro.zodiac.taurus.service.mapper.CalendarEventsMapper;
import com.fundaro.zodiac.taurus.web.rest.errors.RequestAlertException;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import tech.jhipster.service.filter.LongFilter;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CalendarEventsServiceImplTest {

    @Test
    void changesExistingAvailabilityWithoutCreatingAnotherResponse() {
        Users user = user();
        CalendarEvents event = event();
        CalendarEventAvailability response = new CalendarEventAvailability();
        response.setId(10L);
        response.setUser(user);
        response.setAvailability(CalendarEventAvailability.Availability.AVAILABLE);
        response.setResponseDate(new Date(1L));
        event.getAvailabilities().add(response);
        RecordingReminderProducer reminderProducer = new RecordingReminderProducer();
        CalendarEventsServiceImpl service = service(event, user, reminderProducer);

        service.setAvailability(event.getId(), false, authentication());

        assertThat(event.getAvailabilities()).containsExactly(response);
        assertThat(response.getId()).isEqualTo(10L);
        assertThat(response.getAvailability()).isEqualTo(CalendarEventAvailability.Availability.UNAVAILABLE);
        assertThat(response.getResponseDate()).isAfter(new Date(1L));
        assertThat(reminderProducer.cancelled).isEqualTo(1);
        assertThat(reminderProducer.scheduled).isZero();

        service.setAvailability(event.getId(), true, authentication());

        assertThat(event.getAvailabilities()).containsExactly(response);
        assertThat(response.getId()).isEqualTo(10L);
        assertThat(response.getAvailability()).isEqualTo(CalendarEventAvailability.Availability.AVAILABLE);
        assertThat(reminderProducer.scheduled).isEqualTo(1);
    }

    @Test
    void createsAvailabilityWhenUserHasNotAnsweredYet() {
        Users user = user();
        CalendarEvents event = event();
        RecordingReminderProducer reminderProducer = new RecordingReminderProducer();
        CalendarEventsServiceImpl service = service(event, user, reminderProducer);

        service.setAvailability(event.getId(), true, authentication());

        assertThat(event.getAvailabilities()).hasSize(1);
        assertThat(event.getAvailabilities().get(0).getUser()).isSameAs(user);
        assertThat(event.getAvailabilities().get(0).getAvailability()).isEqualTo(CalendarEventAvailability.Availability.AVAILABLE);
        assertThat(reminderProducer.scheduled).isEqualTo(1);
    }

    @Test
    void cancellingAvailabilityAlsoCancelsPendingReminder() {
        Users user = user();
        CalendarEvents event = event();
        CalendarEventAvailability response = new CalendarEventAvailability();
        response.setUser(user);
        response.setAvailability(CalendarEventAvailability.Availability.AVAILABLE);
        response.setResponseDate(new Date());
        event.getAvailabilities().add(response);
        RecordingReminderProducer reminderProducer = new RecordingReminderProducer();
        CalendarEventsServiceImpl service = service(event, user, reminderProducer);

        service.cancelAvailability(event.getId(), authentication());

        assertThat(event.getAvailabilities()).isEmpty();
        assertThat(reminderProducer.cancelled).isEqualTo(1);
    }

    @Test
    void deletesExistingPresencesBeforeInsertingTheirReplacements() {
        Users user = user();
        CalendarEvents event = event();
        CalendarEventPresence existingPresence = new CalendarEventPresence();
        existingPresence.setId(10L);
        existingPresence.setUser(user);
        event.getPresences().add(existingPresence);
        AtomicBoolean flushedWithEmptyPresences = new AtomicBoolean();
        CalendarEventsServiceImpl service = service(
            event,
            user,
            new RecordingReminderProducer(),
            () -> flushedWithEmptyPresences.set(event.getPresences().isEmpty())
        );
        EventPresentUserDTO replacement = new EventPresentUserDTO();
        replacement.setIndex(user.getId());
        replacement.setArrivalTime(new Date());

        service.setPresentUsers(event.getId(), List.of(replacement), authentication());

        assertThat(flushedWithEmptyPresences).isTrue();
        assertThat(event.getPresences()).hasSize(1);
        assertThat(event.getPresences().get(0).getId()).isNull();
        assertThat(event.getPresences().get(0).getUser().getId()).isEqualTo(user.getId());
    }

    @Test
    void storesThePersonalReminderAndReschedulesOnlyForThatUser() {
        Users user = user();
        CalendarEvents event = event();
        CalendarEventAvailability response = new CalendarEventAvailability();
        response.setUser(user);
        response.setAvailability(CalendarEventAvailability.Availability.AVAILABLE);
        response.setResponseDate(new Date());
        event.getAvailabilities().add(response);
        RecordingReminderProducer reminderProducer = new RecordingReminderProducer();
        CalendarEventsServiceImpl service = service(event, user, reminderProducer);

        service.setReminderMinutes(event.getId(), 15, authentication());

        assertThat(response.getReminderMinutes()).isEqualTo(15);
        assertThat(reminderProducer.scheduled).isEqualTo(1);
        assertThat(reminderProducer.lastPersonalMinutes).isEqualTo(15);
        assertThat(service.findReminderMinutes(event.getId(), authentication())).isEqualTo(15);
    }

    @Test
    void refusesThePersonalReminderWithoutAConfirmedAvailability() {
        Users user = user();
        CalendarEvents event = event();
        CalendarEventAvailability response = new CalendarEventAvailability();
        response.setUser(user);
        response.setAvailability(CalendarEventAvailability.Availability.UNAVAILABLE);
        response.setResponseDate(new Date());
        event.getAvailabilities().add(response);
        CalendarEventsServiceImpl service = service(event, user, new RecordingReminderProducer());

        assertThatThrownBy(() -> service.setReminderMinutes(event.getId(), 15, authentication()))
            .isInstanceOf(RequestAlertException.class);
        assertThat(response.getReminderMinutes()).isNull();
    }

    @Test
    void refusesAReminderOutsideTheAllowedRange() {
        Users user = user();
        CalendarEvents event = event();
        CalendarEventsServiceImpl service = service(event, user, new RecordingReminderProducer());

        assertThatThrownBy(() -> service.setReminderMinutes(event.getId(), 2000, authentication()))
            .isInstanceOf(RequestAlertException.class);
    }

    @Test
    void preservesPersistedEconomicsWhenFinanceIsDisabled() {
        CalendarEvents event = event();
        event.setFee(new BigDecimal("250.00"));
        EventCost persistedCost = new EventCost();
        persistedCost.setDescription("Trasporto");
        persistedCost.setAmount(new BigDecimal("40.00"));
        event.getCosts().add(persistedCost);
        CalendarEventsDTO request = new CalendarEventsDTO();
        request.setId(event.getId());
        request.setName("Evento aggiornato");
        request.setStartDate(event.getStartDate());
        request.setFee(BigDecimal.ZERO);
        request.setCosts(List.of());

        CalendarEventsRepository repository = org.mockito.Mockito.mock(CalendarEventsRepository.class);
        CalendarEventsMapper mapper = org.mockito.Mockito.mock(CalendarEventsMapper.class);
        UsersRepository usersRepository = org.mockito.Mockito.mock(UsersRepository.class);
        EventReminderProducer reminderProducer = org.mockito.Mockito.mock(EventReminderProducer.class);
        com.fundaro.zodiac.taurus.service.TenantFeatureService features = org.mockito.Mockito.mock(com.fundaro.zodiac.taurus.service.TenantFeatureService.class);
        org.mockito.Mockito.when(repository.findByIdAndDeletedFalse(event.getId())).thenReturn(Optional.of(event));
        org.mockito.Mockito.when(repository.save(event)).thenReturn(event);
        CalendarEvents values = new CalendarEvents();
        values.setCosts(List.of());
        org.mockito.Mockito.when(mapper.toEntity(request)).thenReturn(values);
        org.mockito.Mockito.doAnswer(invocation -> {
            event.setName(request.getName());
            event.setFee(request.getFee());
            return null;
        }).when(mapper).partialUpdate(event, request);
        CalendarEventsDTO response = new CalendarEventsDTO();
        response.setFee(event.getFee());
        response.setCosts(List.of());
        org.mockito.Mockito.when(mapper.toDto(event)).thenReturn(response);
        org.mockito.Mockito.when(features.isEnabled(com.fundaro.zodiac.taurus.domain.enumeration.TenantFeature.FINANCE)).thenReturn(false);
        CalendarEventsServiceImpl service = new CalendarEventsServiceImpl(repository, mapper, usersRepository, reminderProducer, features);

        CalendarEventsDTO result = service.update(event.getId(), request, authentication());

        assertThat(event.getFee()).isEqualByComparingTo("250.00");
        assertThat(event.getCosts()).containsExactly(persistedCost);
        assertThat(result.getFee()).isNull();
        assertThat(result.getCosts()).isEmpty();
    }

    @Test
    void givesTheArchivistTheMemberViewOfTheParticipants() {
        Reading reading = reading(Optional.of(user()));

        CalendarEventsDTO result = reading.service().findOne(2L, authentication("ROLE_ARCHIVIST")).orElseThrow();

        assertThat(result.getFee()).isNull();
        assertThat(result.getCosts()).isNull();
        assertThat(result.getAvailableUsers()).extracting(EventUserEntryDTO::getName, EventUserEntryDTO::getIndex)
            .containsExactly(Tuple.tuple("Anna", 4L), Tuple.tuple("Bruno", null));
        assertThat(result.getUnavailableUsers()).extracting(EventUserEntryDTO::getIndex).containsOnlyNulls();
        assertThat(result.getPresentUsers()).extracting(EventPresentUserDTO::getName, EventPresentUserDTO::getIndex, EventPresentUserDTO::getNote)
            .containsExactly(Tuple.tuple("Anna", 4L, null), Tuple.tuple("Bruno", null, null));
    }

    @Test
    void givesTheManagersTheWholeEvent() {
        Reading reading = reading(Optional.of(user()));

        CalendarEventsDTO result = reading.service().findOne(2L, authentication("ROLE_BOARD")).orElseThrow();

        assertThat(result.getFee()).isEqualByComparingTo("350");
        assertThat(result.getCosts()).hasSize(1);
        assertThat(result.getAvailableUsers()).extracting(EventUserEntryDTO::getIndex).containsExactly(4L, 8L);
        assertThat(result.getPresentUsers()).extracting(EventPresentUserDTO::getNote).containsOnly(NOTE);
    }

    @Test
    void limitsTheFilterOnPresencesToTheCallerForWhoDoesNotManageTheCalendar() {
        Reading reading = reading(Optional.of(user()));
        CalendarEventsCriteria criteria = presentUser(8L);

        Page<CalendarEventsDTO> result = reading.service().findEntitiesByCriteria(criteria, PageRequest.of(0, 20), authentication("ROLE_ARCHIVIST"));

        assertThat(criteria.getPresentUserId().getEquals()).isEqualTo(4L);
        assertThat(result.getContent()).singleElement().satisfies(dto -> assertThat(dto.getPresentUsers()).extracting(EventPresentUserDTO::getNote).containsOnlyNulls());
    }

    @Test
    void findsNoPresencesForACallerWithoutAUserInTheTenant() {
        Reading reading = reading(Optional.empty());

        Page<CalendarEventsDTO> result = reading.service().findEntitiesByCriteria(presentUser(8L), PageRequest.of(0, 20), authentication("ROLE_ARCHIVIST"));

        assertThat(result).isEmpty();
        verify(reading.repository(), never()).findAll(any(Specification.class), any(Pageable.class));
    }

    @Test
    void keepsTheFilterOnPresencesOfTheManagers() {
        Reading reading = reading(Optional.of(user()));
        CalendarEventsCriteria criteria = presentUser(8L);

        reading.service().findEntitiesByCriteria(criteria, PageRequest.of(0, 20), authentication("ROLE_ADMIN"));

        assertThat(criteria.getPresentUserId().getEquals()).isEqualTo(8L);
    }

    private static final String NOTE = "Uscito prima per motivi personali";

    private record Reading(CalendarEventsServiceImpl service, CalendarEventsRepository repository) {}

    @SuppressWarnings("unchecked")
    private static Reading reading(Optional<Users> caller) {
        CalendarEvents event = event();
        CalendarEventsRepository repository = mock(CalendarEventsRepository.class);
        CalendarEventsMapper mapper = mock(CalendarEventsMapper.class);
        UsersRepository usersRepository = mock(UsersRepository.class);
        com.fundaro.zodiac.taurus.service.TenantFeatureService features = mock(com.fundaro.zodiac.taurus.service.TenantFeatureService.class);
        when(repository.findByIdAndDeletedFalse(event.getId())).thenReturn(Optional.of(event));
        when(repository.findAll(any(Specification.class), any(Pageable.class))).thenReturn(new PageImpl<>(List.of(event)));
        when(mapper.toDto(event)).thenAnswer(invocation -> eventWithParticipants());
        when(usersRepository.findByKeycloakIdAndDeletedFalse("user-1")).thenReturn(caller);
        when(features.isEnabled(com.fundaro.zodiac.taurus.domain.enumeration.TenantFeature.FINANCE)).thenReturn(true);
        return new Reading(new CalendarEventsServiceImpl(repository, mapper, usersRepository, mock(EventReminderProducer.class), features), repository);
    }

    private static CalendarEventsCriteria presentUser(long userId) {
        CalendarEventsCriteria criteria = new CalendarEventsCriteria();
        LongFilter filter = new LongFilter();
        filter.setEquals(userId);
        criteria.setPresentUserId(filter);
        return criteria;
    }

    private static CalendarEventsDTO eventWithParticipants() {
        CalendarEventsDTO dto = new CalendarEventsDTO();
        dto.setId(2L);
        dto.setFee(new BigDecimal("350"));
        dto.setCosts(List.of(new EventCostDTO()));
        dto.setAvailableUsers(List.of(entry(4L, "Anna"), entry(8L, "Bruno")));
        dto.setUnavailableUsers(List.of(entry(9L, "Carla")));
        dto.setPresentUsers(List.of(presence(4L, "Anna"), presence(8L, "Bruno")));
        return dto;
    }

    private static EventUserEntryDTO entry(long id, String name) {
        EventUserEntryDTO entry = new EventUserEntryDTO();
        entry.setIndex(id);
        entry.setName(name);
        return entry;
    }

    private static EventPresentUserDTO presence(long id, String name) {
        EventPresentUserDTO presence = new EventPresentUserDTO();
        presence.setIndex(id);
        presence.setName(name);
        presence.setNote(NOTE);
        return presence;
    }

    private static AbstractAuthenticationToken authentication(String authority) {
        Instant now = Instant.now();
        Jwt jwt = Jwt.withTokenValue("token").header("alg", "none").subject("user-1").issuedAt(now).expiresAt(now.plusSeconds(300)).build();
        return new JwtAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority(authority)));
    }

    private static CalendarEventsServiceImpl service(CalendarEvents event, Users user, EventReminderProducer reminderProducer) {
        return service(event, user, reminderProducer, () -> {
        });
    }

    private static CalendarEventsServiceImpl service(
        CalendarEvents event,
        Users user,
        EventReminderProducer reminderProducer,
        Runnable onFlush
    ) {
        CalendarEventsRepository eventsRepository = proxy(
            CalendarEventsRepository.class,
            (methodName, args) -> switch (methodName) {
                case "findByIdAndDeletedFalse" -> Optional.of(event);
                case "save" -> args[0];
                case "flush" -> {
                    onFlush.run();
                    yield null;
                }
                default -> null;
            }
        );
        UsersRepository usersRepository = proxy(
            UsersRepository.class,
            (methodName, args) -> switch (methodName) {
                case "findByKeycloakIdAndDeletedFalse" -> Optional.of(user);
                case "getReferenceById" -> {
                    Users referencedUser = new Users();
                    referencedUser.setId((Long) args[0]);
                    yield referencedUser;
                }
                default -> null;
            }
        );
        CalendarEventsMapper mapper = proxy(
            CalendarEventsMapper.class,
            (methodName, args) -> {
                if (!"toDto".equals(methodName) || !(args[0] instanceof CalendarEvents source)) return null;
                CalendarEventsDTO dto = new CalendarEventsDTO();
                dto.setId(source.getId());
                dto.setName(source.getName());
                dto.setStartDate(source.getStartDate());
                dto.setReminderMinutes(source.getReminderMinutes());
                return dto;
            }
        );
        com.fundaro.zodiac.taurus.service.TenantFeatureService tenantFeatureService = org.mockito.Mockito.mock(com.fundaro.zodiac.taurus.service.TenantFeatureService.class);
        org.mockito.Mockito.lenient().when(tenantFeatureService.isEnabled(com.fundaro.zodiac.taurus.domain.enumeration.TenantFeature.FINANCE)).thenReturn(true);
        return new CalendarEventsServiceImpl(eventsRepository, mapper, usersRepository, reminderProducer, tenantFeatureService);
    }

    private static CalendarEvents event() {
        CalendarEvents event = new CalendarEvents();
        event.setId(2L);
        event.setName("Evento 2");
        event.setStartDate(Date.from(Instant.now().plusSeconds(7_200)));
        return event;
    }

    private static Users user() {
        Users user = new Users();
        user.setId(4L);
        user.setKeycloakId("user-1");
        return user;
    }

    private static AbstractAuthenticationToken authentication() {
        Instant now = Instant.now();
        Jwt jwt = Jwt.withTokenValue("token")
            .header("alg", "none")
            .subject("user-1")
            .issuedAt(now)
            .expiresAt(now.plusSeconds(300))
            .build();
        return new JwtAuthenticationToken(jwt);
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> type, Invocation invocation) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (instance, method, args) -> invocation.call(method.getName(), args));
    }

    @FunctionalInterface
    private interface Invocation {
        Object call(String methodName, Object[] args);
    }

    private static final class RecordingReminderProducer extends EventReminderProducer {

        private int scheduled;
        private int cancelled;
        private Integer lastPersonalMinutes;

        private RecordingReminderProducer() {
            super(null);
        }

        @Override
        public void scheduleIfNeeded(CalendarEventsDTO event, String userId, Integer personalMinutes) {
            scheduled++;
            lastPersonalMinutes = personalMinutes;
        }

        @Override
        public void cancelPending(Long eventId, String userId) {
            cancelled++;
        }
    }
}
