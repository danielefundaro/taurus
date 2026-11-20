package com.fundaro.zodiac.taurus.service.impl;

import com.fundaro.zodiac.taurus.IntegrationTest;
import com.fundaro.zodiac.taurus.domain.CalendarEventPresence;
import com.fundaro.zodiac.taurus.domain.CalendarEvents;
import com.fundaro.zodiac.taurus.domain.EventCost;
import com.fundaro.zodiac.taurus.domain.Tenants;
import com.fundaro.zodiac.taurus.domain.UserIdentity;
import com.fundaro.zodiac.taurus.domain.Users;
import com.fundaro.zodiac.taurus.domain.criteria.UserCalendarEventsCriteria;
import com.fundaro.zodiac.taurus.domain.enumeration.RoleEnum;
import com.fundaro.zodiac.taurus.domain.enumeration.StateEnum;
import com.fundaro.zodiac.taurus.multitenancy.TenantSchemaProvisioningService;
import com.fundaro.zodiac.taurus.multitenancy.TenantTransactionExecutor;
import com.fundaro.zodiac.taurus.repository.CalendarEventsRepository;
import com.fundaro.zodiac.taurus.repository.TenantsRepository;
import com.fundaro.zodiac.taurus.repository.UserIdentityRepository;
import com.fundaro.zodiac.taurus.repository.UsersRepository;
import com.fundaro.zodiac.taurus.service.UsersService;
import com.fundaro.zodiac.taurus.service.dto.CalendarEventsDTO;
import com.fundaro.zodiac.taurus.service.dto.EventPresentUserDTO;
import com.fundaro.zodiac.taurus.test.DockerRequirement;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * What the calendar gives who does not manage it. The own events of {@code GET /api/users/me/calendar-events} reach every
 * authenticated user: they carry neither fee, costs nor notes on presences, and an external member receives neither the
 * events that only members see nor the other participants. The archivist reads the management calendar with the same
 * view of the participants.
 */
@IntegrationTest
@TestPropertySource(
    properties = {
        "spring.liquibase.contexts=test",
        "spring.security.oauth2.client.registration.oidc.client-id=test",
        "spring.security.oauth2.client.registration.oidc.client-secret=test",
    }
)
class OwnCalendarEventsIT {

    @MockitoBean
    private ClientRegistrationRepository clientRegistrationRepository;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    private static final String MANAGER_NOTE = "Uscito prima per motivi personali";

    private final String tenant = "own-events-" + UUID.randomUUID();

    @Autowired
    private TenantSchemaProvisioningService provisioningService;

    @Autowired
    private TenantTransactionExecutor transactions;

    @Autowired
    private TenantsRepository tenantsRegistry;

    @Autowired
    private UserIdentityRepository identities;

    @Autowired
    private UsersRepository users;

    @Autowired
    private CalendarEventsRepository events;

    @Autowired
    private UsersService usersService;

    @Autowired
    private com.fundaro.zodiac.taurus.service.CalendarEventsService calendarEvents;

    @BeforeAll
    static void requireDocker() {
        DockerRequirement.required();
    }

    @BeforeEach
    void provisionTenant() {
        Date now = new Date();
        Tenants row = new Tenants();
        row.setName(tenant);
        row.setCode(tenant);
        row.setActive(true);
        row.setFinanceEnabled(true);
        row.setCalendarEnabled(true);
        row.setDeleted(false);
        row.setInsertBy("admin-1");
        row.setInsertDate(now);
        row.setEditBy("admin-1");
        row.setEditDate(now);
        row.setEntityVersion(0L);
        tenantsRegistry.save(row);
        provisioningService.provision(tenant);
    }

    @AfterEach
    void dropTenant() {
        try {
            provisioningService.dropSchema(tenant);
        } finally {
            tenantsRegistry.findByCodeAndDeletedFalse(tenant).ifPresent(tenantsRegistry::delete);
        }
    }

    @Test
    void membersReadTheirOwnEventsWithoutFeeCostsNotesAndOtherIdentifiers() {
        String memberKeycloakId = "member-" + UUID.randomUUID();
        long member = createUser(memberKeycloakId, RoleEnum.ROLE_USER);
        long colleague = createUser("colleague-" + UUID.randomUUID(), RoleEnum.ROLE_USER);
        createEvent("Concerto di primavera", StateEnum.COMPLETE, member, colleague);

        Page<CalendarEventsDTO> own = transactions.execute(tenant, () ->
            usersService.getCurrentUserCalendarEvents(new UserCalendarEventsCriteria(), PageRequest.of(0, 20), authentication(memberKeycloakId, RoleEnum.ROLE_USER))
        );

        assertThat(own.getContent()).singleElement().satisfies(event -> {
            assertThat(event.getName()).isEqualTo("Concerto di primavera");
            assertThat(event.getFee()).isNull();
            assertThat(event.getCosts()).isNull();
            assertThat(event.getPresentUsers()).extracting(EventPresentUserDTO::getIndex).containsExactlyInAnyOrder(member, null);
            assertThat(event.getPresentUsers()).extracting(EventPresentUserDTO::getNote).containsOnlyNulls();
        });

        Page<CalendarEventsDTO> managed = transactions.execute(tenant, () ->
            usersService.getUserCalendarEvents(member, new UserCalendarEventsCriteria(), PageRequest.of(0, 20), authentication("admin-1", RoleEnum.ROLE_ADMIN))
        );

        assertThat(managed.getContent()).singleElement().satisfies(event -> {
            assertThat(event.getFee()).isEqualByComparingTo("350");
            assertThat(event.getCosts()).hasSize(1);
            assertThat(event.getPresentUsers()).extracting(EventPresentUserDTO::getIndex).containsExactlyInAnyOrder(member, colleague);
            assertThat(event.getPresentUsers()).extracting(EventPresentUserDTO::getNote).containsOnly(MANAGER_NOTE);
        });
    }

    @Test
    void externalMembersReadOnlyTheirOwnPublicEventsAndPresence() {
        String externalKeycloakId = "external-" + UUID.randomUUID();
        long external = createUser(externalKeycloakId, RoleEnum.ROLE_USER_EXTERNAL);
        long member = createUser("member-" + UUID.randomUUID(), RoleEnum.ROLE_USER);
        createEvent("Prova interna", StateEnum.COMPLETE, external);
        createEvent("Concerto in piazza", StateEnum.PUBLIC, external, member);

        Page<CalendarEventsDTO> own = transactions.execute(tenant, () ->
            usersService.getCurrentUserCalendarEvents(
                new UserCalendarEventsCriteria(),
                PageRequest.of(0, 20),
                authentication(externalKeycloakId, RoleEnum.ROLE_USER_EXTERNAL)
            )
        );

        assertThat(own.getContent()).singleElement().satisfies(event -> {
            assertThat(event.getName()).isEqualTo("Concerto in piazza");
            assertThat(event.getFee()).isNull();
            assertThat(event.getCosts()).isNull();
            assertThat(event.getPresentUsers()).extracting(EventPresentUserDTO::getIndex).containsExactly(external);
        });
    }

    @Test
    void theArchivistReadsTheDraftsWithTheMemberViewOfTheParticipants() {
        String archivistKeycloakId = "archivist-" + UUID.randomUUID();
        createUser(archivistKeycloakId, RoleEnum.ROLE_ARCHIVIST);
        long member = createUser("member-" + UUID.randomUUID(), RoleEnum.ROLE_USER);
        long draft = createEvent("Programma in preparazione", StateEnum.DRAFT, member);

        CalendarEventsDTO event = transactions.execute(tenant, () ->
            calendarEvents.findOne(draft, authentication(archivistKeycloakId, RoleEnum.ROLE_ARCHIVIST)).orElseThrow()
        );

        assertThat(event.getFee()).isNull();
        assertThat(event.getCosts()).isNull();
        assertThat(event.getPresentUsers()).singleElement().satisfies(presence -> {
            assertThat(presence.getName()).isEqualTo("Socio");
            assertThat(presence.getIndex()).isNull();
            assertThat(presence.getNote()).isNull();
        });
    }

    private long createUser(String keycloakId, RoleEnum role) {
        // user_identity vive nello schema public: è condivisa tra i tenant.
        UserIdentity identity = transactions.execute(null, () -> {
            UserIdentity created = new UserIdentity();
            created.setKeycloakId(keycloakId);
            created.initializeAudit(keycloakId);
            return identities.save(created);
        });
        return transactions.execute(tenant, () -> {
            Users user = new Users();
            user.setUserIdentity(identity);
            user.setKeycloakId(keycloakId);
            user.setName("Socio");
            user.setLastName(keycloakId);
            user.setActive(true);
            user.setDeleted(false);
            user.getRoles().add(role);
            Date now = new Date();
            user.setInsertBy(keycloakId);
            user.setInsertDate(now);
            user.setEditBy(keycloakId);
            user.setEditDate(now);
            return users.save(user).getId();
        });
    }

    private long createEvent(String name, StateEnum state, long... presentUserIds) {
        return transactions.execute(tenant, () -> {
            Instant start = Instant.now().minus(7, ChronoUnit.DAYS);
            CalendarEvents event = new CalendarEvents();
            event.setName(name);
            event.setLocation("Auditorium");
            event.setState(state);
            event.setDeleted(false);
            event.setSeriesExcluded(false);
            event.setStartDate(Date.from(start));
            event.setEndDate(Date.from(start.plus(2, ChronoUnit.HOURS)));
            event.setFee(new BigDecimal("350"));
            EventCost cost = new EventCost();
            cost.setOrder(0L);
            cost.setDescription("Trasporto");
            cost.setAmount(new BigDecimal("80"));
            event.getCosts().add(cost);
            for (long userId : presentUserIds) {
                CalendarEventPresence presence = new CalendarEventPresence();
                presence.setUser(users.getReferenceById(userId));
                presence.setArrivalTime(Date.from(start));
                presence.setNote(MANAGER_NOTE);
                event.getPresences().add(presence);
            }
            Date now = new Date();
            event.setInsertBy("admin-1");
            event.setInsertDate(now);
            event.setEditBy("admin-1");
            event.setEditDate(now);
            return events.save(event).getId();
        });
    }

    private JwtAuthenticationToken authentication(String subject, RoleEnum role) {
        Instant now = Instant.now();
        Jwt jwt = Jwt.withTokenValue("token")
            .header("alg", "none")
            .subject(subject)
            .claim("tenant", tenant)
            .issuedAt(now)
            .expiresAt(now.plusSeconds(300))
            .build();
        return new JwtAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority(role.toString())));
    }
}
