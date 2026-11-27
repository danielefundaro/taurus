package com.fundaro.zodiac.taurus.service.convocation;

import com.fundaro.zodiac.taurus.IntegrationTest;
import com.fundaro.zodiac.taurus.domain.Tenants;
import com.fundaro.zodiac.taurus.domain.convocation.ConvocationMode;
import com.fundaro.zodiac.taurus.domain.enumeration.RecurrenceEndType;
import com.fundaro.zodiac.taurus.domain.enumeration.RecurrenceFrequency;
import com.fundaro.zodiac.taurus.domain.enumeration.StateEnum;
import com.fundaro.zodiac.taurus.multitenancy.TenantContext;
import com.fundaro.zodiac.taurus.multitenancy.TenantSchemaProvisioningService;
import com.fundaro.zodiac.taurus.multitenancy.TenantTransactionExecutor;
import com.fundaro.zodiac.taurus.repository.TenantsRepository;
import com.fundaro.zodiac.taurus.security.AuthoritiesConstants;
import com.fundaro.zodiac.taurus.service.CalendarEventSeriesService;
import com.fundaro.zodiac.taurus.service.CalendarEventsService;
import com.fundaro.zodiac.taurus.service.dto.CalendarEventSeriesDTO;
import com.fundaro.zodiac.taurus.service.dto.CalendarEventSeriesRequest;
import com.fundaro.zodiac.taurus.service.dto.CalendarEventsDTO;
import com.fundaro.zodiac.taurus.service.dto.RecurrenceEndDTO;
import com.fundaro.zodiac.taurus.service.dto.RecurrenceRuleDTO;
import com.fundaro.zodiac.taurus.service.dto.convocation.ConvocationDtos.ConvocationRequest;
import com.fundaro.zodiac.taurus.service.dto.convocation.ConvocationDtos.Invitee;
import com.fundaro.zodiac.taurus.service.dto.convocation.ConvocationDtos.RuleRequest;
import com.fundaro.zodiac.taurus.service.dto.convocation.ConvocationDtos.SeriesConvocationRequest;
import com.fundaro.zodiac.taurus.service.dto.convocation.ConvocationDtos.SeriesView;
import com.fundaro.zodiac.taurus.service.dto.convocation.ConvocationDtos.Staffing;
import com.fundaro.zodiac.taurus.service.dto.convocation.ConvocationDtos.StaffingRequest;
import com.fundaro.zodiac.taurus.test.DockerRequirement;
import com.fundaro.zodiac.taurus.web.rest.errors.RequestAlertException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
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
 * La convocazione di una serie su PostgreSQL vero: le occorrenze nuove la ricevono, una modifica raggiunge quelle
 * ordinarie e lascia stare le eccezioni, ogni persona riceve un solo avviso, e 500 occorrenze con 200 convocati
 * rientrano nel tempo dichiarato dalla specifica.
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
// Ogni test prepara uno schema tenant con Liquibase: il limite di progetto di 15 secondi non basta.
@Timeout(value = 3, unit = TimeUnit.MINUTES)
class CalendarEventSeriesConvocationIT {

    private static final Logger LOG = LoggerFactory.getLogger(CalendarEventSeriesConvocationIT.class);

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
    CalendarEventSeriesService seriesService;
    @Autowired
    CalendarEventsService calendarEvents;
    @Autowired
    JdbcTemplate jdbcTemplate;
    @PersistenceContext
    EntityManager entityManager;

    private final String tenant = "conv-series-" + UUID.randomUUID().toString().substring(0, 8);
    private JwtAuthenticationToken admin;
    private long trumpet;
    private long clarinet;

    @BeforeAll
    static void requireDocker() {
        DockerRequirement.required();
    }

    @BeforeEach
    @Timeout(value = 2, unit = TimeUnit.MINUTES)
    void provision() {
        Date now = new Date();
        Tenants row = new Tenants();
        row.setName(tenant);
        row.setCode(tenant);
        row.setActive(true);
        row.setCalendarEnabled(true);
        row.setEventConvocationsEnabled(true);
        row.setTimeZone("Europe/Rome");
        row.setDeleted(false);
        row.setInsertBy("test");
        row.setInsertDate(now);
        row.setEditBy("test");
        row.setEditDate(now);
        row.setEntityVersion(0L);
        tenantsRegistry.save(row);
        provisioningService.provision(tenant);
        trumpet = instrument("Tromba");
        clarinet = instrument("Clarinetto");
        admin = token(tenant + "-admin");
    }

    @AfterEach
    @Timeout(value = 2, unit = TimeUnit.MINUTES)
    void dropTenantAndIdentities() {
        try {
            provisioningService.dropSchema(tenant);
        } finally {
            tenantsRegistry.findByCodeAndDeletedFalse(tenant).ifPresent(tenantsRegistry::delete);
            jdbcTemplate.update("DELETE FROM public.user_identity WHERE keycloak_id LIKE ?", tenant + "%");
        }
    }

    @Test
    void theOccurrencesReceiveTheConvocationOfTheSeries() {
        users("trumpet", 2, trumpet);
        users("clarinet", 1, clarinet);

        CalendarEventSeriesDTO series = create(4, convocation(trumpet), new StaffingRequest(trumpet, 3));

        List<Long> occurrences = occurrences(series.getId());
        assertThat(occurrences).hasSize(4).allSatisfy(id -> assertThat(call(() -> convocations.get(id))).satisfies(view -> {
            assertThat(view.mode()).isEqualTo(ConvocationMode.SELECTED);
            assertThat(view.invitees()).extracting(Invitee::instrumentName).containsExactly("Tromba", "Tromba");
            assertThat(view.staffing()).extracting(Staffing::required).containsExactly(3);
        }));
        assertThat(call(() -> convocations.getSeries(series.getId()))).satisfies(view -> {
            assertThat(view.mode()).isEqualTo(ConvocationMode.SELECTED);
            assertThat(view.rules()).singleElement().satisfies(rule -> assertThat(rule.instrumentName()).isEqualTo("Tromba"));
        });
        assertThat(notices()).as("un avviso per convocato, nessuno agli altri").containsExactlyInAnyOrder(
            tenant + "-trumpet-1|INVITED|Sei convocato a 4 eventi della serie “Prova di sezione”.",
            tenant + "-trumpet-2|INVITED|Sei convocato a 4 eventi della serie “Prova di sezione”.");

        // Le occorrenze aggiunte da un prolungamento nascono con la convocazione della serie.
        CalendarEventSeriesRequest longer = request(6, null);
        longer.setEntityVersion(series.getEntityVersion());
        call(() -> seriesService.update(series.getId(), longer, admin));
        assertThat(occurrences(series.getId())).hasSize(6).allSatisfy(id -> assertThat(call(() -> convocations.get(id)).invitees()).hasSize(2));
    }

    @Test
    void aChangeReachesTheOrdinaryOccurrencesAndLeavesTheExceptionsAlone() {
        users("trumpet", 1, trumpet);
        List<Long> clarinets = users("clarinet", 1, clarinet);
        CalendarEventSeriesDTO series = create(4, convocation(trumpet));
        List<Long> occurrences = occurrences(series.getId());

        // Convocare una persona in più per una sola data rende quella data un'eccezione.
        long exception = occurrences.get(1);
        call(() -> convocations.replace(exception, new ConvocationRequest(1L, "SELECTED",
            List.of(convocation(trumpet), new RuleRequest("USER", null, clarinets.get(0))), null), admin));
        assertThat(call(() -> calendarEvents.findOne(exception, admin)).orElseThrow().getSeriesException()).isTrue();
        sql("DELETE FROM notification_outbox");

        SeriesView changed = call(() -> convocations.replaceSeries(series.getId(), new SeriesConvocationRequest(1L, "SELECTED", List.of(convocation(clarinet)), null, null), admin));

        assertThat(changed.version()).isEqualTo(2);
        assertThat(changed.updatedCount()).isEqualTo(3);
        assertThat(changed.keptExceptionCount()).isEqualTo(1);
        assertThat(occurrences).filteredOn(id -> id != exception).hasSize(3)
            .allSatisfy(id -> assertThat(call(() -> convocations.get(id)).invitees()).extracting(Invitee::instrumentName).containsExactly("Clarinetto"));
        assertThat(call(() -> convocations.get(exception)).invitees()).hasSize(2);
        // Un avviso per persona, qualunque sia il numero delle date.
        assertThat(notices()).containsExactlyInAnyOrder(
            tenant + "-clarinet-1|INVITED|Sei convocato a 3 eventi della serie “Prova di sezione”.",
            tenant + "-trumpet-1|CANCELLED|Non sei più convocato a 3 eventi della serie “Prova di sezione”.");

        // Il ripristino dell'eccezione restituisce la convocazione della serie.
        call(() -> seriesService.restoreOccurrence(series.getId(), exception, admin));
        assertThat(call(() -> convocations.get(exception)).invitees()).extracting(Invitee::instrumentName).containsExactly("Clarinetto");
    }

    @Test
    void aChangeFromAnOccurrenceOnLeavesThePreviousOnes() {
        users("trumpet", 1, trumpet);
        users("clarinet", 1, clarinet);
        CalendarEventSeriesDTO series = create(4, convocation(trumpet));
        List<Long> occurrences = occurrences(series.getId());

        SeriesView changed = call(() -> convocations.replaceSeries(series.getId(), new SeriesConvocationRequest(1L, "SELECTED", List.of(convocation(clarinet)), null, occurrences.get(2)), admin));

        assertThat(changed.updatedCount()).isEqualTo(2);
        assertThat(occurrences).map(id -> call(() -> convocations.get(id)).invitees().get(0).instrumentName())
            .containsExactly("Tromba", "Tromba", "Clarinetto", "Clarinetto");
        assertThatThrownBy(() -> call(() -> convocations.replaceSeries(series.getId(), new SeriesConvocationRequest(1L, "ALL", null, null, null), admin)))
            .isInstanceOfSatisfying(RequestAlertException.class, error -> assertThat(error.getErrorKey()).isEqualTo("calendar.convocation.versionConflict"));
    }

    @Test
    void fiveHundredOccurrencesWithTwoHundredInviteesStayWithinTenSeconds() {
        users("trumpet", 200, trumpet);
        users("clarinet", 200, clarinet);
        CalendarEventSeriesDTO series = create(500, convocation(trumpet), new StaffingRequest(trumpet, 10));
        assertThat(invitees(trumpet)).isEqualTo(100_000);
        sql("DELETE FROM notification_outbox");

        long startedAt = System.nanoTime();
        SeriesView changed = call(() -> convocations.replaceSeries(series.getId(), new SeriesConvocationRequest(1L, "SELECTED", List.of(convocation(clarinet)), null, null), admin));
        Duration elapsed = Duration.ofNanos(System.nanoTime() - startedAt);

        LOG.info("Series convocation of 500 occurrences and 200 invitees replaced in {} ms", elapsed.toMillis());
        assertThat(changed.updatedCount()).isEqualTo(500);
        assertThat(invitees(clarinet)).isEqualTo(100_000);
        assertThat(invitees(trumpet)).isZero();
        assertThat(values("SELECT n.operation || ' ' || count(*) FROM notification_outbox n JOIN notification_outbox_audience a ON a.notification_event_id = n.id"
            + " WHERE n.aggregate_type = 'EVENT_CONVOCATION' GROUP BY n.id, n.operation")).containsExactlyInAnyOrder("INVITED 200", "CANCELLED 200");
        assertThat(elapsed).isLessThanOrEqualTo(Duration.ofSeconds(10));
    }

    // ---- Fixtures --------------------------------------------------------------------------------------------------

    private static RuleRequest convocation(long instrument) {
        return new RuleRequest("INSTRUMENT", instrument, null);
    }

    private CalendarEventSeriesDTO create(int occurrences, RuleRequest rule, StaffingRequest... staffing) {
        return call(() -> seriesService.create(request(occurrences, new ConvocationRequest(null, "SELECTED", List.of(rule), List.of(staffing))), admin));
    }

    private CalendarEventSeriesRequest request(int occurrences, ConvocationRequest convocation) {
        CalendarEventsDTO template = new CalendarEventsDTO();
        template.setName("Prova di sezione");
        template.setState(StateEnum.COMPLETE);
        Instant start = Instant.now().plus(7, ChronoUnit.DAYS).truncatedTo(ChronoUnit.DAYS).plus(10, ChronoUnit.HOURS);
        template.setStartDate(Date.from(start));
        template.setEndDate(Date.from(start.plus(90, ChronoUnit.MINUTES)));
        template.setConvocation(convocation);

        RecurrenceEndDTO end = new RecurrenceEndDTO();
        end.setType(RecurrenceEndType.COUNT);
        end.setCount(occurrences);
        RecurrenceRuleDTO rule = new RecurrenceRuleDTO();
        rule.setFrequency(RecurrenceFrequency.DAILY);
        rule.setInterval(1);
        rule.setEnd(end);

        CalendarEventSeriesRequest request = new CalendarEventSeriesRequest();
        request.setTemplate(template);
        request.setRecurrence(rule);
        return request;
    }

    private List<Long> occurrences(long series) {
        return values("SELECT id FROM calendar_event WHERE series_id = " + series + " AND deleted = false ORDER BY series_sequence").stream().map(Long::valueOf).toList();
    }

    private long invitees(long instrument) {
        return id("SELECT count(*) FROM calendar_event_invitee WHERE deleted = false AND instrument_id = " + instrument);
    }

    private List<String> notices() {
        return values("SELECT a.audience_value || '|' || n.operation || '|' || n.message FROM notification_outbox n"
            + " JOIN notification_outbox_audience a ON a.notification_event_id = n.id");
    }

    private long instrument(String name) {
        sql("INSERT INTO instrument (name, insert_by, edit_by) VALUES ('" + name + "', 'test', 'test')");
        return id("SELECT MAX(id) FROM instrument");
    }

    private List<Long> users(String kind, int count, long instrument) {
        String prefix = tenant + "-" + kind + "-";
        sql("INSERT INTO public.user_identity (keycloak_id, created_at) SELECT '" + prefix + "' || g, now() FROM generate_series(1, " + count + ") g");
        sql("INSERT INTO app_user (user_identity_id, keycloak_id, name, last_name, active) SELECT id, keycloak_id, 'Socio', keycloak_id, TRUE"
            + " FROM public.user_identity WHERE keycloak_id LIKE '" + prefix + "%'");
        sql("INSERT INTO app_user_role (user_id, role) SELECT id, 'ROLE_USER' FROM app_user WHERE keycloak_id LIKE '" + prefix + "%'");
        sql("INSERT INTO user_instrument (user_id, instrument_id, display_order) SELECT id, " + instrument + ", 0 FROM app_user WHERE keycloak_id LIKE '" + prefix + "%'");
        List<Long> ids = new ArrayList<>();
        values("SELECT id FROM app_user WHERE keycloak_id LIKE '" + prefix + "%' ORDER BY id").forEach(id -> ids.add(Long.valueOf(id)));
        return ids;
    }

    private void sql(String statement) {
        transactionExecutor.execute(tenant, () -> entityManager.createNativeQuery(statement).executeUpdate());
    }

    private long id(String query) {
        return transactionExecutor.execute(tenant, () -> ((Number) entityManager.createNativeQuery(query).getSingleResult()).longValue());
    }

    private List<String> values(String query) {
        List<?> rows = transactionExecutor.execute(tenant, () -> entityManager.createNativeQuery(query).getResultList());
        return rows.stream().map(String::valueOf).toList();
    }

    private <T> T call(Supplier<T> action) {
        return TenantContext.call(tenant, action);
    }

    private JwtAuthenticationToken token(String subject) {
        Instant now = Instant.now();
        Jwt jwt = Jwt.withTokenValue("token").header("alg", "none").subject(subject).claim("tenant", tenant)
            .claim("given_name", "Mario").claim("family_name", "Verdi").issuedAt(now).expiresAt(now.plusSeconds(600)).build();
        return new JwtAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority(AuthoritiesConstants.ADMIN)), subject);
    }
}
