package com.fundaro.zodiac.taurus.service.convocation;

import com.fundaro.zodiac.taurus.IntegrationTest;
import com.fundaro.zodiac.taurus.domain.CalendarEventAvailability.Availability;
import com.fundaro.zodiac.taurus.domain.Tenants;
import com.fundaro.zodiac.taurus.domain.Users;
import com.fundaro.zodiac.taurus.domain.convocation.ConvocationMode;
import com.fundaro.zodiac.taurus.domain.convocation.InviteeOrigin;
import com.fundaro.zodiac.taurus.domain.criteria.CalendarEventsCriteria;
import com.fundaro.zodiac.taurus.domain.enumeration.StateEnum;
import com.fundaro.zodiac.taurus.multitenancy.TenantContext;
import com.fundaro.zodiac.taurus.multitenancy.TenantSchemaProvisioningService;
import com.fundaro.zodiac.taurus.multitenancy.TenantTransactionExecutor;
import com.fundaro.zodiac.taurus.repository.TenantsRepository;
import com.fundaro.zodiac.taurus.repository.convocation.ConvocationRepository;
import com.fundaro.zodiac.taurus.security.AuthoritiesConstants;
import com.fundaro.zodiac.taurus.service.CalendarEventsService;
import com.fundaro.zodiac.taurus.service.OperationalDashboardService;
import com.fundaro.zodiac.taurus.service.dto.CalendarEventsDTO;
import com.fundaro.zodiac.taurus.service.dto.EventPresentUserDTO;
import com.fundaro.zodiac.taurus.service.dto.convocation.ConvocationDtos.ConvocationRequest;
import com.fundaro.zodiac.taurus.service.dto.convocation.ConvocationDtos.InstrumentRequest;
import com.fundaro.zodiac.taurus.service.dto.convocation.ConvocationDtos.InviteRequest;
import com.fundaro.zodiac.taurus.service.dto.convocation.ConvocationDtos.Invitee;
import com.fundaro.zodiac.taurus.service.dto.convocation.ConvocationDtos.Person;
import com.fundaro.zodiac.taurus.service.dto.convocation.ConvocationDtos.PreviewRequest;
import com.fundaro.zodiac.taurus.service.dto.convocation.ConvocationDtos.RuleRequest;
import com.fundaro.zodiac.taurus.service.dto.convocation.ConvocationDtos.Staffing;
import com.fundaro.zodiac.taurus.service.dto.convocation.ConvocationDtos.StaffingRequest;
import com.fundaro.zodiac.taurus.service.dto.convocation.ConvocationDtos.View;
import com.fundaro.zodiac.taurus.service.dto.dashboard.DashboardOperationType;
import com.fundaro.zodiac.taurus.service.dto.dashboard.OperationalItemDTO;
import com.fundaro.zodiac.taurus.test.DockerRequirement;
import com.fundaro.zodiac.taurus.web.rest.errors.RequestAlertException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.stream.LongStream;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

/**
 * Le convocazioni su PostgreSQL vero: l'elenco salvato dei convocati, le notifiche alle sole persone aggiunte o tolte,
 * ciò che ne vedono soci ed esterni, la copertura dell'organico, i conflitti, i riferimenti estranei e la funzionalità
 * spenta. Le autorizzazioni per ruolo sono in {@code CalendarEventConvocationSecurityConfigurationTest}.
 */
@IntegrationTest
@TestPropertySource(
    properties = {
        "spring.liquibase.contexts=test",
        "spring.security.oauth2.client.registration.oidc.client-id=test",
        "spring.security.oauth2.client.registration.oidc.client-secret=test",
        "application.dashboard.enabled=true",
    }
)
// Ogni test prepara uno o due schemi tenant con Liquibase: il limite di progetto di 15 secondi non basta.
@Timeout(value = 2, unit = TimeUnit.MINUTES)
class ConvocationIT {

    @MockitoBean
    ClientRegistrationRepository clientRegistrationRepository;
    @MockitoBean
    JwtDecoder jwtDecoder;

    @Autowired
    TenantSchemaProvisioningService provisioningService;
    @Autowired
    TenantTransactionExecutor transactionExecutor;
    @Autowired
    TenantsRepository tenantsRegistry;
    @Autowired
    ConvocationService convocations;
    @Autowired
    ConvocationRepository repository;
    @Autowired
    ConvocationErasure erasure;
    @Autowired
    CalendarEventsService calendarEvents;
    @Autowired
    @Qualifier("ExternalPermissionsCalendarEventsService")
    com.fundaro.zodiac.taurus.service.user.CalendarEventsService externalCalendar;
    @Autowired
    @Qualifier("LowPermissionsCalendarEventsService")
    com.fundaro.zodiac.taurus.service.user.CalendarEventsService memberCalendar;
    @Autowired
    OperationalDashboardService dashboardService;
    @Autowired
    JdbcTemplate jdbcTemplate;
    @PersistenceContext
    EntityManager entityManager;

    private final String run = UUID.randomUUID().toString().substring(0, 8);
    private final List<String> tenants = new ArrayList<>();
    private final Set<String> identities = new LinkedHashSet<>();

    @BeforeAll
    static void requireDocker() {
        DockerRequirement.required();
    }

    @AfterEach
    @Timeout(value = 2, unit = TimeUnit.MINUTES)
    void dropTenantsAndIdentities() {
        try {
            for (String tenant : tenants) provisioningService.dropSchema(tenant);
        } finally {
            for (String tenant : tenants) tenantsRegistry.findByCodeAndDeletedFalse(tenant).ifPresent(tenantsRegistry::delete);
            // Le identità vivono nello schema public, condiviso: si tolgono dopo gli schemi che le referenziano.
            for (String subject : identities) jdbcTemplate.update("DELETE FROM public.user_identity WHERE keycloak_id = ?", subject);
        }
    }

    @Test
    void theInviteesAreASavedListAndOnlyWhoEntersOrLeavesIsTold() {
        Band band = band("conv-list");
        long event = event(band, "Prova di sezione", "COMPLETE", 48);

        View saved = replace(band, event, request(0, "SELECTED", instrument(band.trumpet), instrument(band.clarinet)));

        assertThat(saved.mode()).isEqualTo(ConvocationMode.SELECTED);
        assertThat(saved.version()).isEqualTo(1);
        assertThat(saved.invitees()).extracting(Invitee::userId, Invitee::instrumentName, Invitee::origin).containsExactlyInAnyOrder(
            tuple(band.anna, "Tromba", InviteeOrigin.INSTRUMENT),
            // Flauto e clarinetto nel profilo: vale il primo fra quelli dei criteri.
            tuple(band.bruno, "Clarinetto", InviteeOrigin.INSTRUMENT));
        assertThat(saved.invitees()).allSatisfy(invitee -> assertThat(invitee.notifiedAt()).isNotNull());
        assertThat(messages(band, "INVITED")).hasSize(2).anySatisfy(message -> assertThat(message).startsWith(subject("anna") + "|Sei convocato a “Prova di sezione” del ").endsWith(" per Tromba."));

        // Un nuovo trombettista corrisponde ai criteri, ma nessuno lo convoca finché il gestore non lo chiede.
        long dario = user(band.tenant, "dario", "ROLE_USER", band.trumpet);
        View before = get(band, event);
        assertThat(before.invitees()).hasSize(2);
        assertThat(before.matchingNotInvited()).extracting(Person::userId).containsExactly(dario);

        View refreshed = call(band.tenant, () -> convocations.refresh(event, band.admin));
        assertThat(refreshed.matchingNotInvited()).isEmpty();
        assertThat(refreshed.invitees()).hasSize(3);
        assertThat(messages(band, "INVITED")).hasSize(3);
        call(band.tenant, () -> convocations.refresh(event, band.admin));
        assertThat(messages(band, "INVITED")).as("un ricalcolo senza differenze non avvisa nessuno").hasSize(3);

        View narrowed = replace(band, event, request(get(band, event).version(), "SELECTED", instrument(band.trumpet), excluded(dario)));
        assertThat(narrowed.invitees()).extracting(Invitee::userId).containsExactly(band.anna);
        assertThat(messages(band, "CANCELLED")).hasSize(2).allSatisfy(message -> assertThat(message).contains("|Non sei più convocato a “Prova di sezione” del "));
        assertThat(messages(band, "INVITED")).hasSize(3);
    }

    @Test
    void theWholeAssociationKeepsTheCriteriaForALaterReturn() {
        Band band = band("conv-modes");
        long event = event(band, "Concerto", "COMPLETE", 48);
        replace(band, event, request(0, "SELECTED", instrument(band.trumpet)));

        View general = replace(band, event, new ConvocationRequest(1L, "ALL", null, null));
        assertThat(general.invitees()).isEmpty();
        assertThat(general.rules()).singleElement().satisfies(rule -> assertThat(rule.instrumentName()).isEqualTo("Tromba"));
        assertThat(messages(band, "CANCELLED")).as("restano attesi, come tutta l'associazione").isEmpty();

        View back = replace(band, event, new ConvocationRequest(2L, "SELECTED", null, null));
        assertThat(back.invitees()).extracting(Invitee::userId).containsExactly(band.anna);
    }

    @Test
    void anInstrumentChosenByHandSurvivesTheNextCalculation() {
        Band band = band("conv-instrument");
        long event = event(band, "Concerto", "COMPLETE", 48);
        replace(band, event, request(0, "SELECTED", instrument(band.clarinet)));

        View changed = call(band.tenant, () -> convocations.changeInstrument(event, band.bruno, new InstrumentRequest(band.trumpet), band.admin));
        assertThat(changed.invitees()).extracting(Invitee::instrumentName, Invitee::instrumentOverridden).containsExactly(tuple("Tromba", true));
        assertThat(call(band.tenant, () -> convocations.refresh(event, band.admin)).invitees()).extracting(Invitee::instrumentName).containsExactly("Tromba");

        View given = call(band.tenant, () -> convocations.changeInstrument(event, band.bruno, new InstrumentRequest(null), band.admin));
        assertThat(given.invitees()).extracting(Invitee::instrumentName, Invitee::instrumentOverridden).containsExactly(tuple("Clarinetto", false));

        refused(() -> call(band.tenant, () -> convocations.changeInstrument(event, band.anna, new InstrumentRequest(band.trumpet), band.admin)), 422, "calendar.convocation.notInvited");
        refused(() -> call(band.tenant, () -> convocations.changeInstrument(event, band.bruno, new InstrumentRequest(9_999_999L), band.admin)), 404, "calendar.convocation.referenceNotFound");
    }

    @Test
    void theAnswerOfWhoIsNotInvitedStaysApartUntilAManagerInvitesThem() {
        Band band = band("conv-answers");
        long event = event(band, "Prova", "COMPLETE", 48);
        View read = replace(band, event, request(0, "SELECTED", instrument(band.trumpet)));
        answer(band, event, band.bruno, Availability.AVAILABLE);
        answer(band, event, band.anna, Availability.UNAVAILABLE);

        // Una risposta fa avanzare la versione dell'evento, non quella della convocazione: chi la sta modificando salva.
        sql(band.tenant, "UPDATE calendar_event SET entity_version = entity_version + 1 WHERE id = " + event);
        View view = replace(band, event, request(read.version(), "SELECTED", instrument(band.trumpet)));
        assertThat(view.availableNotInvited()).extracting(Person::userId, Person::instrumentName).containsExactly(tuple(band.bruno, "Flauto"));
        assertThat(view.invitees()).singleElement().satisfies(invitee -> assertThat(invitee.answer()).isEqualTo(Availability.UNAVAILABLE));

        View invited = call(band.tenant, () -> convocations.invite(event, new InviteRequest(band.bruno), band.admin));
        assertThat(invited.availableNotInvited()).isEmpty();
        assertThat(invited.invitees()).filteredOn(invitee -> invitee.userId() == band.bruno).singleElement().satisfies(invitee -> {
            assertThat(invitee.origin()).isEqualTo(InviteeOrigin.USER);
            assertThat(invitee.answer()).isEqualTo(Availability.AVAILABLE);
        });
        assertThat(messages(band, "INVITED")).hasSize(2);

        // Tolto dai convocati: la risposta resta, il promemoria in attesa no.
        sql(band.tenant, "INSERT INTO push_reminders (event_id, event_name, user_id, send_at, event_start_at, status, reminder_origin, schedule_revision, attempts, deleted)"
            + " SELECT " + event + ", 'Prova', u.keycloak_id, now() + interval '1 day', now() + interval '2 days', 'PENDING', 'PERSONAL', 0, 0, FALSE FROM app_user u WHERE u.id IN (" + band.anna + ", " + band.bruno + ")");
        View removed = replace(band, event, request(invited.version(), "SELECTED", instrument(band.trumpet)));
        assertThat(removed.availableNotInvited()).extracting(Person::userId).containsExactly(band.bruno);
        assertThat(values(band.tenant, "SELECT user_id FROM push_reminders WHERE deleted = false AND status = 'PENDING'")).containsExactly(subject("anna"));
        assertThat(transactionExecutor.execute(band.tenant, () -> repository.uninvited(event, subject("bruno")))).isTrue();
        assertThat(transactionExecutor.execute(band.tenant, () -> repository.uninvited(event, subject("anna")))).isFalse();
    }

    @Test
    void whoLooksAtTheCalendarLearnsOnlyAboutTheirOwnInvitation() {
        Band band = band("conv-personal");
        long selective = event(band, "Prova di sezione", "PUBLIC", 24);
        long general = event(band, "Concerto", "PUBLIC", 48);
        long internal = event(band, "Assemblea", "COMPLETE", 72);
        replace(band, selective, request(0, "SELECTED", instrument(band.trumpet)));

        assertThat(call(band.tenant, () -> memberCalendar.findOne(selective, token(band, "anna", AuthoritiesConstants.USER))).orElseThrow()).satisfies(dto -> {
            assertThat(dto.getConvocationMode()).isEqualTo(ConvocationMode.SELECTED);
            assertThat(dto.getConvoked()).isTrue();
            assertThat(dto.getExpectedToRespond()).isTrue();
            assertThat(dto.getConvocationInstrumentName()).isEqualTo("Tromba");
        });
        assertThat(call(band.tenant, () -> memberCalendar.findOne(selective, token(band, "bruno", AuthoritiesConstants.USER))).orElseThrow()).satisfies(dto -> {
            assertThat(dto.getConvoked()).isFalse();
            assertThat(dto.getExpectedToRespond()).isFalse();
            assertThat(dto.getConvocationInstrumentName()).isNull();
        });
        assertThat(call(band.tenant, () -> memberCalendar.findOne(general, token(band, "bruno", AuthoritiesConstants.USER))).orElseThrow()).satisfies(dto -> {
            assertThat(dto.getConvoked()).isNull();
            assertThat(dto.getExpectedToRespond()).isTrue();
        });
        assertThat(call(band.tenant, () -> calendarEvents.findOne(internal, band.admin)).orElseThrow().getExpectedToRespond()).as("il gestore che non è socio").isFalse();

        assertThat(convokedOnly(band, memberCalendar, "anna", AuthoritiesConstants.USER)).containsExactlyInAnyOrder(selective, general, internal);
        assertThat(convokedOnly(band, memberCalendar, "bruno", AuthoritiesConstants.USER)).containsExactlyInAnyOrder(general, internal);
        // L'esterno suona la tromba ed è convocato: l'evento interno non lo riguarda.
        assertThat(convokedOnly(band, externalCalendar, "ester", AuthoritiesConstants.USER_EXTERNAL)).containsExactlyInAnyOrder(selective, general);
        CalendarEventsDTO external = call(band.tenant, () -> externalCalendar.findOne(selective, token(band, "ester", AuthoritiesConstants.USER_EXTERNAL))).orElseThrow();
        assertThat(external.getConvoked()).isTrue();
        assertThat(external.getAvailableUsers()).isNullOrEmpty();
    }

    @Test
    void withTheFeatureOffEveryEventAddressesTheAssociationAndNothingIsLost() {
        Band band = band("conv-off");
        long event = event(band, "Prova di sezione", "COMPLETE", 24);
        replace(band, event, request(0, "SELECTED", instrument(band.trumpet)));
        feature(band.tenant, false);

        CalendarEventsDTO seen = call(band.tenant, () -> memberCalendar.findOne(event, token(band, "bruno", AuthoritiesConstants.USER))).orElseThrow();
        assertThat(seen.getConvocationMode()).isNull();
        assertThat(seen.getConvoked()).isNull();
        assertThat(seen.getExpectedToRespond()).isTrue();
        assertThat(convokedOnly(band, memberCalendar, "bruno", AuthoritiesConstants.USER)).containsExactly(event);
        assertThat(operation(band, DashboardOperationType.CALENDAR_RESPONSES_MISSING).relatedCount()).isEqualTo(2);

        feature(band.tenant, true);
        assertThat(get(band, event).invitees()).extracting(Invitee::userId).containsExactly(band.anna);
        assertThat(operation(band, DashboardOperationType.CALENDAR_RESPONSES_MISSING).relatedCount()).isEqualTo(1);
    }

    @Test
    void anExternalUserNeverEntersAnInternalEvent() {
        Band band = band("conv-external");
        long visible = event(band, "Prova", "COMPLETE", 24);
        refused(() -> replace(band, visible, request(0, "SELECTED", person(band.ester))), 422, "calendar.convocation.audienceInvalid");
        refused(() -> replace(band, visible, request(0, "SELECTED", person(band.manager))), 422, "calendar.convocation.audienceInvalid");
        assertThat(get(band, visible).version()).as("il rifiuto annulla anche la versione").isZero();

        // La bozza li accetta, la pubblicazione come evento interno li rifiuta, quella pubblica li convoca.
        long draft = event(band, "Concerto", "DRAFT", 24);
        replace(band, draft, request(0, "SELECTED", person(band.ester), person(band.anna)));
        assertThat(messages(band, "INVITED")).as("una bozza non avvisa nessuno").isEmpty();
        refused(() -> state(band, draft, StateEnum.COMPLETE), 422, "calendar.convocation.audienceInvalid");
        assertThat(get(band, draft).invitees()).hasSize(2);

        state(band, draft, StateEnum.PUBLIC);
        assertThat(get(band, draft).invitees()).hasSize(2).allSatisfy(invitee -> assertThat(invitee.notifiedAt()).isNotNull());
        assertThat(messages(band, "INVITED")).as("la pubblicazione li avvisa già").isEmpty();
        assertThat(audiences(band, "Evento: pubblicato")).contains("EVENT_INVITEES:" + draft).doesNotContain("ALL_ACTIVE_USERS:*", "ROLE:ROLE_USER");
        assertThat(transactionExecutor.execute(band.tenant, () -> repository.activeInvitees(draft))).containsExactlyInAnyOrder(subject("anna"), subject("ester"));
    }

    @Test
    void aPublicEventThatBecomesInternalLosesItsExternalInvitees() {
        Band band = band("conv-narrow");
        long event = event(band, "Concerto", "PUBLIC", 24);
        replace(band, event, request(0, "SELECTED", instrument(band.trumpet)));
        assertThat(get(band, event).invitees()).extracting(Invitee::userId).containsExactlyInAnyOrder(band.anna, band.ester);

        state(band, event, StateEnum.COMPLETE);

        assertThat(get(band, event).invitees()).extracting(Invitee::userId).containsExactly(band.anna);
        assertThat(messages(band, "CANCELLED")).singleElement().satisfies(message -> assertThat(message).startsWith(subject("ester") + "|"));
    }

    @Test
    void theConvocationSentWithANewEventReachesOnlyItsInviteesAndTheManagers() {
        Band band = band("conv-create");
        CalendarEventsDTO request = new CalendarEventsDTO();
        request.setName("Prova di sezione");
        request.setState(StateEnum.COMPLETE);
        Instant start = Instant.now().plus(3, ChronoUnit.DAYS);
        request.setStartDate(Date.from(start));
        request.setEndDate(Date.from(start.plus(2, ChronoUnit.HOURS)));
        request.setConvocation(new ConvocationRequest(null, "SELECTED", List.of(instrument(band.trumpet)), List.of(new StaffingRequest(band.trumpet, 2))));

        CalendarEventsDTO created = call(band.tenant, () -> calendarEvents.save(request, band.admin));

        assertThat(created.getConvocationMode()).isEqualTo(ConvocationMode.SELECTED);
        assertThat(get(band, created.getId())).satisfies(view -> {
            assertThat(view.invitees()).extracting(Invitee::userId).containsExactly(band.anna);
            assertThat(view.staffing()).extracting(Staffing::required).containsExactly(2);
        });
        assertThat(messages(band, "INVITED")).isEmpty();
        assertThat(audiences(band, "Evento: creato")).containsExactlyInAnyOrder("EVENT_INVITEES:" + created.getId(), "ROLE:ROLE_ADMIN", "ROLE:ROLE_BOARD", "ROLE:ROLE_SUPER_ADMIN",
            "ROLE:ROLE_ARCHIVIST");

        feature(band.tenant, false);
        refused(() -> call(band.tenant, () -> calendarEvents.save(request, band.admin)), 403, "tenantFeature.eventConvocations.disabled");
    }

    @Test
    void theStaffingIsCoveredOnlyByWhoIsExpectedAndReachesTheDashboard() {
        Band band = band("conv-staffing");
        long event = event(band, "Concerto", "COMPLETE", 48);
        answer(band, event, band.anna, Availability.AVAILABLE);
        answer(band, event, band.bruno, Availability.AVAILABLE);

        // Convocazione generale: ognuno copre il primo strumento del profilo fra quelli richiesti.
        View general = replace(band, event, new ConvocationRequest(0L, "ALL", List.of(), List.of(new StaffingRequest(band.clarinet, 2), new StaffingRequest(band.trumpet, 1))));
        assertThat(general.staffing()).extracting(Staffing::instrumentName, Staffing::required, Staffing::available, Staffing::missing, Staffing::present)
            .containsExactlyInAnyOrder(tuple("Clarinetto", 2, 1, 0, null), tuple("Tromba", 1, 1, 0, null));
        assertThat(operation(band, DashboardOperationType.CALENDAR_STAFFING_INCOMPLETE)).satisfies(item -> {
            assertThat(item.count()).isEqualTo(1);
            assertThat(item.relatedCount()).isEqualTo(1);
            assertThat(item.description()).isEqualTo("Manca 1 disponibile; il primo evento è “Concerto”.");
        });

        // Selettiva: il clarinettista disponibile ma non convocato non copre più nulla.
        View selective = replace(band, event, request(1, "SELECTED", instrument(band.trumpet)));
        assertThat(selective.staffing()).extracting(Staffing::instrumentName, Staffing::available).containsExactlyInAnyOrder(tuple("Clarinetto", 0), tuple("Tromba", 1));
        assertThat(operation(band, DashboardOperationType.CALENDAR_STAFFING_INCOMPLETE).relatedCount()).isEqualTo(2);
        assertThat(call(band.tenant, () -> dashboardService.getAttentionEvents(band.admin, "staffing-incomplete"))).containsExactly(event);
        assertThat(operations(band)).extracting(OperationalItemDTO::type).as("l'unica convocata ha risposto").doesNotContain(DashboardOperationType.CALENDAR_RESPONSES_MISSING);

        View covered = replace(band, event, new ConvocationRequest(2L, "SELECTED", null, List.of(new StaffingRequest(band.trumpet, 1))));
        assertThat(covered.staffing()).singleElement().satisfies(row -> assertThat(row.available()).isEqualTo(1));
        assertThat(operations(band)).extracting(OperationalItemDTO::type).doesNotContain(DashboardOperationType.CALENDAR_STAFFING_INCOMPLETE);
    }

    @Test
    void afterTheStartTheStaffingMeetsThePresences() {
        Band band = band("conv-present");
        long event = event(band, "Concerto", "COMPLETE", -5);
        replace(band, event, new ConvocationRequest(0L, "SELECTED", List.of(instrument(band.trumpet)), List.of(new StaffingRequest(band.trumpet, 2))));
        EventPresentUserDTO anna = new EventPresentUserDTO();
        anna.setIndex(band.anna);
        EventPresentUserDTO bruno = new EventPresentUserDTO();
        bruno.setIndex(band.bruno);
        call(band.tenant, () -> calendarEvents.setPresentUsers(event, List.of(anna, bruno), band.admin));

        View view = get(band, event);
        assertThat(view.staffing()).extracting(Staffing::required, Staffing::present).containsExactly(tuple(2, 1));
        assertThat(view.invitees()).singleElement().satisfies(invitee -> assertThat(invitee.present()).isTrue());
        assertThat(messages(band, "INVITED")).as("un evento concluso non convoca nessuno").isEmpty();
    }

    @Test
    void invalidRequestsAreRefusedWithTheirCode() {
        Band band = band("conv-invalid");
        long event = event(band, "Concerto", "COMPLETE", 48);
        RuleRequest trumpet = instrument(band.trumpet);

        refused(() -> replace(band, event, request(0, "SOMEONE", trumpet)), 400, "calendar.convocation.invalid");
        refused(() -> replace(band, event, new ConvocationRequest(null, "ALL", null, null)), 400, "calendar.convocation.invalid");
        refused(() -> replace(band, event, request(0, "SELECTED")), 400, "calendar.convocation.invalid");
        refused(() -> replace(band, event, request(0, "SELECTED", excluded(band.anna))), 400, "calendar.convocation.invalid");
        refused(() -> replace(band, event, request(0, "SELECTED", trumpet, trumpet)), 400, "calendar.convocation.invalid");
        refused(() -> replace(band, event, request(0, "SELECTED", new RuleRequest("INSTRUMENT", null, band.anna))), 400, "calendar.convocation.invalid");
        refused(() -> replace(band, event, request(0, "SELECTED", LongStream.rangeClosed(1, 201).mapToObj(ConvocationIT::person).toArray(RuleRequest[]::new))), 400, "calendar.convocation.limit");
        refused(() -> replace(band, event, staffing(new StaffingRequest(band.trumpet, 0))), 400, "calendar.staffing.invalid");
        refused(() -> replace(band, event, staffing(new StaffingRequest(band.trumpet, 1), new StaffingRequest(band.trumpet, 2))), 400, "calendar.staffing.invalid");
        refused(() -> replace(band, event, staffing(LongStream.rangeClosed(1, 101).mapToObj(id -> new StaffingRequest(id, 1)).toArray(StaffingRequest[]::new))), 400, "calendar.staffing.limit");
        refused(() -> replace(band, event, request(0, "SELECTED", instrument(9_999_999))), 404, "calendar.convocation.referenceNotFound");
        refused(() -> replace(band, event, request(0, "SELECTED", person(9_999_999))), 404, "calendar.convocation.referenceNotFound");
        refused(() -> replace(band, event, staffing(new StaffingRequest(9_999_999L, 1))), 404, "calendar.convocation.referenceNotFound");
        refused(() -> call(band.tenant, () -> convocations.refresh(event, band.admin)), 400, "calendar.convocation.invalid");
        refused(() -> replace(band, 9_999_999, request(0, "SELECTED", trumpet)), 404, "id.notFound");

        replace(band, event, request(0, "SELECTED", trumpet));
        refused(() -> replace(band, event, request(0, "SELECTED", instrument(band.clarinet))), 409, "calendar.convocation.versionConflict");
        assertThat(get(band, event).invitees()).extracting(Invitee::userId).containsExactly(band.anna);
    }

    @Test
    void thePreviewResolvesWithoutSaving() {
        Band band = band("conv-preview");
        var preview = call(band.tenant, () -> convocations.preview(new PreviewRequest(StateEnum.COMPLETE, List.of(instrument(band.trumpet), person(band.ester)))));
        assertThat(preview.count()).isEqualTo(1);
        assertThat(preview.invitees()).extracting(Person::userId, Person::instrumentName).containsExactly(tuple(band.anna, "Tromba"));
        assertThat(preview.incompatible()).extracting(Person::userId).containsExactly(band.ester);
        assertThat(values(band.tenant, "SELECT id FROM calendar_event_invitee")).isEmpty();
    }

    @Test
    void anotherTenantNeitherReadsNorNamesWhatBelongsToTheFirst() {
        Band first = band("conv-first");
        Band second = band("conv-second");
        // Gli identificativi dei due schemi partono dallo stesso valore: un evento in più rende estraneo il suo.
        event(first, "Primo", "COMPLETE", 24);
        long event = event(first, "Riservato", "COMPLETE", 24);
        long extra = user(first.tenant, "extra-" + first.tenant, "ROLE_USER", first.trumpet);
        long own = event(second, "Proprio", "COMPLETE", 24);

        refused(() -> get(second, event), 404, "id.notFound");
        refused(() -> replace(second, event, request(0, "SELECTED", instrument(second.trumpet))), 404, "id.notFound");
        refused(() -> replace(second, own, request(0, "SELECTED", person(extra))), 404, "calendar.convocation.referenceNotFound");
        assertThat(get(first, event).version()).isZero();
    }

    @Test
    void theErasureOfAPersonForgetsTheirInvitationsAndTheCriteriaThatNameThem() {
        Band band = band("conv-erasure");
        long event = event(band, "Concerto", "COMPLETE", 48);
        replace(band, event, request(0, "SELECTED", person(band.anna), person(band.bruno)));

        transactionExecutor.execute(band.tenant, () -> {
            Users user = new Users();
            user.setId(band.anna);
            erasure.erase(user);
            return null;
        });

        assertThat(get(band, event).invitees()).extracting(Invitee::userId).containsExactly(band.bruno);
        assertThat(values(band.tenant, "SELECT user_id FROM calendar_event_convocation_rule")).containsExactly(String.valueOf(band.bruno));
    }

    // ---- Fixtures --------------------------------------------------------------------------------------------------

    /**
     * A tenant with the feature on: Anna plays the trumpet, Bruno the flute and then the clarinet, Ester is an external
     * trumpet player, and whoever manages the tenant takes part in no event.
     */
    private record Band(String tenant, JwtAuthenticationToken admin, long manager, long anna, long bruno, long ester, long trumpet, long clarinet) {
    }

    private Band band(String prefix) {
        String tenant = tenant(prefix);
        long trumpet = instrument(tenant, "Tromba");
        long clarinet = instrument(tenant, "Clarinetto");
        long flute = instrument(tenant, "Flauto");
        long manager = user(tenant, "manager", "ROLE_ADMIN", trumpet);
        long anna = user(tenant, "anna", "ROLE_USER", trumpet);
        long bruno = user(tenant, "bruno", "ROLE_USER", flute, clarinet);
        long ester = user(tenant, "ester", "ROLE_USER_EXTERNAL", trumpet);
        return new Band(tenant, token(tenant, subject("manager"), AuthoritiesConstants.ADMIN), manager, anna, bruno, ester, trumpet, clarinet);
    }

    private View replace(Band band, long event, ConvocationRequest request) {
        return call(band.tenant, () -> convocations.replace(event, request, band.admin));
    }

    private View get(Band band, long event) {
        return call(band.tenant, () -> convocations.get(event));
    }

    private static ConvocationRequest request(long version, String mode, RuleRequest... rules) {
        return new ConvocationRequest(version, mode, List.of(rules), null);
    }

    private static ConvocationRequest staffing(StaffingRequest... rows) {
        return new ConvocationRequest(0L, "ALL", null, List.of(rows));
    }

    private static RuleRequest instrument(long id) {
        return new RuleRequest("INSTRUMENT", id, null);
    }

    private static RuleRequest person(long id) {
        return new RuleRequest("USER", null, id);
    }

    private static RuleRequest excluded(long id) {
        return new RuleRequest("EXCLUDED_USER", null, id);
    }

    private static void refused(ThrowingCallable action, int status, String key) {
        assertThatThrownBy(action).isInstanceOfSatisfying(RequestAlertException.class, error -> {
            assertThat(error.getErrorKey()).isEqualTo(key);
            assertThat(error.getStatusCode().value()).isEqualTo(status);
        });
    }

    private void state(Band band, long event, StateEnum state) {
        call(band.tenant, () -> {
            CalendarEventsDTO dto = calendarEvents.findOne(event, band.admin).orElseThrow();
            dto.setState(state);
            return calendarEvents.update(event, dto, band.admin);
        });
    }

    private List<Long> convokedOnly(Band band, com.fundaro.zodiac.taurus.service.user.CalendarEventsService calendar, String person, String authority) {
        return call(band.tenant, () -> calendar.findEntitiesByCriteria(new CalendarEventsCriteria().setConvokedOnly(true), PageRequest.of(0, 20), token(band, person, authority)))
            .map(CalendarEventsDTO::getId).getContent();
    }

    private List<OperationalItemDTO> operations(Band band) {
        return call(band.tenant, () -> dashboardService.getOperations(band.admin)).items();
    }

    private OperationalItemDTO operation(Band band, DashboardOperationType type) {
        return operations(band).stream().filter(item -> item.type() == type).findFirst().orElseThrow(() -> new AssertionError("Missing row " + type));
    }

    /** Recipient and message of the notices of convocation, {@code INVITED} or {@code CANCELLED}. */
    private List<String> messages(Band band, String operation) {
        return values(band.tenant, "SELECT a.audience_value || '|' || n.message FROM notification_outbox n JOIN notification_outbox_audience a ON a.notification_event_id = n.id"
            + " WHERE n.aggregate_type = 'EVENT_CONVOCATION' AND n.operation = '" + operation + "' ORDER BY n.id");
    }

    private List<String> audiences(Band band, String title) {
        return values(band.tenant, "SELECT a.audience_type || chr(58) || a.audience_value FROM notification_outbox n JOIN notification_outbox_audience a ON a.notification_event_id = n.id"
            + " WHERE n.title = '" + title.replace(":", "' || chr(58) || '") + "'");
    }

    private void answer(Band band, long event, long user, Availability availability) {
        sql(band.tenant, "INSERT INTO calendar_event_availability (event_id, user_id, availability, response_date) VALUES (" + event + ", " + user + ", '" + availability + "', now() - interval '1 hour')");
    }

    private long event(Band band, String name, String state, int hoursFromNow) {
        sql(band.tenant, "INSERT INTO calendar_event (name, state, location, start_date, end_date, deleted, insert_by, insert_date, edit_by, edit_date)"
            + " VALUES ('" + name + "', '" + state + "', 'Sede', now() + make_interval(hours => " + hoursFromNow + "), now() + make_interval(hours => " + (hoursFromNow + 2) + "),"
            + " FALSE, 'test', now(), 'test', now())");
        return id(band.tenant, "SELECT MAX(id) FROM calendar_event");
    }

    private long instrument(String tenant, String name) {
        sql(tenant, "INSERT INTO instrument (name, insert_by, edit_by) VALUES ('" + name + "', 'test', 'test')");
        return id(tenant, "SELECT MAX(id) FROM instrument");
    }

    private long user(String tenant, String person, String role, long... instruments) {
        String subject = subject(person);
        identities.add(subject);
        sql(tenant, "INSERT INTO public.user_identity (keycloak_id, created_at) VALUES ('" + subject + "', now()) ON CONFLICT DO NOTHING");
        sql(tenant, "INSERT INTO app_user (user_identity_id, keycloak_id, name, last_name, active) SELECT id, keycloak_id, '" + person + "', 'Rossi', TRUE"
            + " FROM public.user_identity WHERE keycloak_id = '" + subject + "'");
        long id = id(tenant, "SELECT MAX(id) FROM app_user");
        sql(tenant, "INSERT INTO app_user_role (user_id, role) VALUES (" + id + ", '" + role + "')");
        for (int index = 0; index < instruments.length; index++)
            sql(tenant, "INSERT INTO user_instrument (user_id, instrument_id, display_order) VALUES (" + id + ", " + instruments[index] + ", " + index + ")");
        return id;
    }

    private String subject(String person) {
        return "conv-" + run + "-" + person;
    }

    private String tenant(String prefix) {
        String code = prefix + "-" + run;
        Date now = new Date();
        Tenants tenant = new Tenants();
        tenant.setName(code);
        tenant.setCode(code);
        tenant.setActive(true);
        tenant.setCalendarEnabled(true);
        tenant.setEventConvocationsEnabled(true);
        tenant.setTimeZone("Europe/Rome");
        tenant.setDeleted(false);
        tenant.setInsertBy("test");
        tenant.setInsertDate(now);
        tenant.setEditBy("test");
        tenant.setEditDate(now);
        tenant.setEntityVersion(0L);
        tenantsRegistry.save(tenant);
        tenants.add(code);
        provisioningService.provision(code);
        return code;
    }

    private void feature(String tenant, boolean enabled) {
        Tenants row = tenantsRegistry.findByCodeAndDeletedFalse(tenant).orElseThrow();
        row.setEventConvocationsEnabled(enabled);
        tenantsRegistry.save(row);
    }

    private void sql(String tenant, String statement) {
        transactionExecutor.execute(tenant, () -> entityManager.createNativeQuery(statement).executeUpdate());
    }

    private long id(String tenant, String query) {
        return transactionExecutor.execute(tenant, () -> ((Number) entityManager.createNativeQuery(query).getSingleResult()).longValue());
    }

    private List<String> values(String tenant, String query) {
        List<?> rows = transactionExecutor.execute(tenant, () -> entityManager.createNativeQuery(query).getResultList());
        return rows.stream().map(String::valueOf).toList();
    }

    private static <T> T call(String tenant, Supplier<T> action) {
        return TenantContext.call(tenant, action);
    }

    private JwtAuthenticationToken token(Band band, String person, String authority) {
        return token(band.tenant, subject(person), authority);
    }

    private static JwtAuthenticationToken token(String tenant, String subject, String... authorities) {
        Instant now = Instant.now();
        Jwt jwt = Jwt.withTokenValue("token").header("alg", "none").subject(subject).claim("tenant", tenant)
            .claim("given_name", "Mario").claim("family_name", "Verdi").issuedAt(now).expiresAt(now.plusSeconds(300)).build();
        return new JwtAuthenticationToken(jwt, Arrays.stream(authorities).map(SimpleGrantedAuthority::new).toList(), subject);
    }
}
