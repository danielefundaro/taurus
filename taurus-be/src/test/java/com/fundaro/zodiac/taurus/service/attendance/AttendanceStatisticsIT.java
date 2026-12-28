package com.fundaro.zodiac.taurus.service.attendance;

import com.fundaro.zodiac.taurus.IntegrationTest;
import com.fundaro.zodiac.taurus.domain.Tenants;
import com.fundaro.zodiac.taurus.multitenancy.TenantContext;
import com.fundaro.zodiac.taurus.multitenancy.TenantSchemaProvisioningService;
import com.fundaro.zodiac.taurus.multitenancy.TenantTransactionExecutor;
import com.fundaro.zodiac.taurus.repository.TenantsRepository;
import com.fundaro.zodiac.taurus.security.AuthoritiesConstants;
import com.fundaro.zodiac.taurus.service.dto.attendance.AttendanceStatisticsDtos.Coverage;
import com.fundaro.zodiac.taurus.service.dto.attendance.AttendanceStatisticsDtos.EventType;
import com.fundaro.zodiac.taurus.service.dto.attendance.AttendanceStatisticsDtos.Overview;
import com.fundaro.zodiac.taurus.service.dto.attendance.AttendanceStatisticsDtos.PersonEvent;
import com.fundaro.zodiac.taurus.service.dto.attendance.AttendanceStatisticsDtos.PersonStatistics;
import com.fundaro.zodiac.taurus.service.dto.attendance.AttendanceStatisticsDtos.Row;
import com.fundaro.zodiac.taurus.service.dto.attendance.AttendanceStatisticsDtos.StatisticsRequest;
import com.fundaro.zodiac.taurus.service.dto.attendance.AttendanceStatisticsDtos.UncoveredEvent;
import com.fundaro.zodiac.taurus.service.eventpreparation.PreparationHashes;
import com.fundaro.zodiac.taurus.service.impl.DataErasureService;
import com.fundaro.zodiac.taurus.test.DockerRequirement;
import com.fundaro.zodiac.taurus.test.RecordingStatementInspector;
import com.fundaro.zodiac.taurus.web.rest.errors.RequestAlertException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Supplier;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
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
 * Le statistiche delle presenze su PostgreSQL vero: eventi, risposte, registri e date di appartenenza letti con le query
 * della funzionalità, l'isolamento fra due tenant, i dati cancellati, l'esportazione fuori da ogni altra transazione, il
 * numero fisso di query e l'obiettivo di prestazione. Le autorizzazioni per ruolo sono in
 * {@code AttendanceStatisticsSecurityConfigurationTest}, le formule in {@code AttendanceStatisticsServiceTest}.
 */
@IntegrationTest
@TestPropertySource(
    properties = {
        "spring.liquibase.contexts=test",
        "spring.security.oauth2.client.registration.oidc.client-id=test",
        "spring.security.oauth2.client.registration.oidc.client-secret=test",
        "application.event-preparation.enabled=true",
        "spring.jpa.properties.hibernate.session_factory.statement_inspector=com.fundaro.zodiac.taurus.test.RecordingStatementInspector",
    }
)
// Ogni test prepara uno o due schemi tenant con Liquibase: il limite di progetto di 15 secondi non basta.
@Timeout(value = 2, unit = TimeUnit.MINUTES)
class AttendanceStatisticsIT {
    private static final Logger LOG = LoggerFactory.getLogger(AttendanceStatisticsIT.class);
    private static final ZoneId ROME = ZoneId.of("Europe/Rome");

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
    AttendanceStatisticsService statistics;
    @Autowired
    AttendanceReportService reports;
    @Autowired
    DataErasureService erasure;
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
            jdbcTemplate.update("DELETE FROM public.user_identity WHERE keycloak_id LIKE ?", "att-" + run + "-load-%");
        }
    }

    @Test
    void countsConcludedEventsAnswersAndRegisters() {
        Band band = band("att-count");
        long concert = event(band.tenant, "Concerto", "COMPLETE", 10);
        answer(band.tenant, concert, band.anna, "AVAILABLE");
        answer(band.tenant, concert, band.bruno, "AVAILABLE");
        presence(band.tenant, concert, band.anna, 0);
        long rehearsal = event(band.tenant, "Prova", "PUBLIC", 9);
        answer(band.tenant, rehearsal, band.ester, "UNAVAILABLE");
        presence(band.tenant, rehearsal, band.ester, 0);
        long bare = event(band.tenant, "Senza registro", "COMPLETE", 8);
        // Non contano: una bozza, un evento cancellato, un'occorrenza esclusa dalla serie, uno in corso e uno fuori periodo.
        event(band.tenant, "Bozza", "DRAFT", 7);
        sql(band.tenant, "UPDATE calendar_event SET deleted = TRUE WHERE id = " + event(band.tenant, "Cancellato", "COMPLETE", 7));
        sql(band.tenant, "INSERT INTO calendar_event_series (name, time_zone, first_start_local, duration_minutes, frequency, interval_value, end_type, occurrence_count)"
            + " VALUES ('Prove', 'Europe/Rome', now(), 120, 'WEEKLY', 1, 'COUNT', 4)");
        sql(band.tenant, "UPDATE calendar_event SET series_id = (SELECT MAX(id) FROM calendar_event_series), original_start_date = start_date, series_sequence = 1, series_excluded = TRUE WHERE id = "
            + event(band.tenant, "Escluso", "COMPLETE", 7));
        sql(band.tenant, "UPDATE calendar_event SET end_date = now() + interval '1 hour' WHERE id = " + event(band.tenant, "In corso", "COMPLETE", 0));
        event(band.tenant, "Vecchio", "COMPLETE", 100);
        // Una presenza e una risposta tolte non contano più.
        presence(band.tenant, bare, band.bruno, 0);
        sql(band.tenant, "UPDATE calendar_event_presence SET deleted = TRUE WHERE event_id = " + bare);
        answer(band.tenant, bare, band.bruno, "AVAILABLE");
        sql(band.tenant, "UPDATE calendar_event_availability SET deleted = TRUE WHERE event_id = " + bare);

        Overview overview = overview(band, "MEMBER");

        assertThat(overview.coverage()).isEqualTo(new Coverage(3, 2, 1));
        assertThat(overview.rows()).extracting(Row::label, row -> row.indicators().expected(), row -> row.indicators().answers(), row -> row.indicators().registeredEvents(),
                row -> row.indicators().presences(), row -> row.indicators().availableAbsent(), row -> row.indicators().presentWithoutAvailability())
            .containsExactly(tuple("anna Rossi", 3, 1, 2, 1, 0, 0), tuple("bruno Rossi", 3, 1, 2, 0, 1, 0), tuple("ester Rossi", 1, 1, 1, 1, 0, 1));
        assertThat(call(band.tenant, () -> statistics.uncoveredEvents(period("MEMBER")))).extracting(UncoveredEvent::eventId).containsExactly(bare);
        assertThat(overview(band, "INSTRUMENT").rows()).extracting(Row::label, row -> row.indicators().expected()).containsExactly(tuple("Flauto", 3), tuple("Tromba", 4));
        assertThat(call(band.tenant, () -> statistics.overview(filtered("MEMBER", band.clarinet, null), Pageable.unpaged())).rows()).extracting(Row::label).containsExactly("bruno Rossi");
    }

    @Test
    void theMembershipDatesDecideWhoWasExpected() {
        Band band = band("att-dates");
        event(band.tenant, "Primo", "COMPLETE", 30);
        long second = event(band.tenant, "Secondo", "COMPLETE", 20);
        event(band.tenant, "Terzo", "COMPLETE", 10);
        membership(band.tenant, "anna", "joined_at = now() - interval '25 days'");
        membership(band.tenant, "bruno", "joined_at = now() - interval '2 years', left_at = now() - interval '15 days', active = FALSE");
        sql(band.tenant, "UPDATE app_user SET active = FALSE WHERE id = " + band.bruno);
        presence(band.tenant, second, band.bruno, 0);

        assertThat(overview(band, "MEMBER").rows()).extracting(Row::label, row -> row.indicators().expected(), row -> row.indicators().presences())
            .as("chi è entrato dopo e chi è uscito prima, anche se oggi è disattivato").containsExactly(tuple("anna Rossi", 2, 0), tuple("bruno Rossi", 2, 1));
        assertThat(member(band, band.bruno).events()).extracting(PersonEvent::name).containsExactly("Secondo", "Primo");
    }

    @Test
    void aSelectiveEventExpectsTheSavedInvitees() {
        Band band = band("att-invited");
        long section = event(band.tenant, "Prova di sezione", "COMPLETE", 5);
        sql(band.tenant, "UPDATE calendar_event SET convocation_mode = 'SELECTED' WHERE id = " + section);
        sql(band.tenant, "INSERT INTO calendar_event_invitee (event_id, user_id, instrument_id, origin, invited_at, invited_by) VALUES (" + section + ", " + band.bruno + ", " + band.clarinet
            + ", 'INSTRUMENT', now(), 'test')");
        presence(band.tenant, section, band.anna, 0);
        presence(band.tenant, section, band.bruno, 1);

        assertThat(overview(band, "MEMBER").rows()).extracting(Row::label, row -> row.indicators().expected(), row -> row.indicators().unexpectedPresences())
            .containsExactly(tuple("anna Rossi", 0, 1), tuple("bruno Rossi", 1, 0));
        assertThat(overview(band, "INSTRUMENT").rows()).extracting(Row::label, row -> row.indicators().presences()).containsExactly(tuple("Clarinetto", 1), tuple("Tromba", 0));

        feature(band.tenant, tenant -> tenant.setEventConvocationsEnabled(false));
        assertThat(overview(band, "MEMBER").rows()).extracting(row -> row.indicators().expected()).as("senza convocazioni vale tutta l'associazione").containsExactly(1, 1);
    }

    @Test
    void thePreparationGivesTheKindOfEventAndTheConfirmedEmptyRegister() {
        Band band = band("att-kinds");
        long concert = event(band.tenant, "Concerto", "COMPLETE", 10);
        long rehearsal = event(band.tenant, "Prova", "COMPLETE", 9);
        event(band.tenant, "Assemblea", "COMPLETE", 8);
        preparation(band.tenant, concert, "PERFORMANCE", null);
        preparation(band.tenant, rehearsal, "REHEARSAL", PreparationHashes.emptyPresence());

        assertThat(overview(band, "EVENT_TYPE").rows()).extracting(Row::eventType, row -> row.indicators().expected(), row -> row.indicators().registeredEvents())
            .containsExactly(tuple(EventType.PERFORMANCE, 2, 0), tuple(EventType.REHEARSAL, 2, 2), tuple(EventType.UNSPECIFIED, 2, 0));
        assertThat(call(band.tenant, () -> statistics.overview(filtered("MEMBER", null, "REHEARSAL"), Pageable.unpaged())).coverage()).isEqualTo(new Coverage(1, 1, 0));

        feature(band.tenant, tenant -> tenant.setEventPreparationEnabled(false));
        assertThat(overview(band, "MEMBER").coverage()).isEqualTo(new Coverage(3, 0, 3));
        refused(() -> overview(band, "EVENT_TYPE"), 400, "calendar.statisticsGroup.invalid");
    }

    @Test
    void everyoneReadsOnlyTheirOwnAndAnExternalOnlyThePublicEvents() {
        Band band = band("att-own");
        long internal = event(band.tenant, "Prova interna", "COMPLETE", 10);
        long open = event(band.tenant, "Concerto pubblico", "PUBLIC", 9);
        presence(band.tenant, internal, band.anna, 0);
        presence(band.tenant, internal, band.ester, 1);
        presence(band.tenant, open, band.ester, 0);

        PersonStatistics external = own(band, "ester", AuthoritiesConstants.USER_EXTERNAL);
        assertThat(external.events()).extracting(PersonEvent::name).as("la presenza a un evento che il calendario non le mostra resta alla gestione").containsExactly("Concerto pubblico");
        assertThat(external.indicators().unexpectedPresences()).isZero();
        assertThat(external.name()).isNull();
        PersonStatistics anna = own(band, "anna", AuthoritiesConstants.USER);
        assertThat(anna.events()).extracting(PersonEvent::name, PersonEvent::present).containsExactly(tuple("Concerto pubblico", false), tuple("Prova interna", true));
        assertThat(member(band, band.ester).indicators().unexpectedPresences()).isEqualTo(1);
        assertThat(own(band, "sconosciuto", AuthoritiesConstants.SUPER_ADMIN).events()).isEmpty();
    }

    @Test
    void anotherTenantIsNeverRead() {
        Band first = band("att-first");
        Band second = band("att-second");
        long event = event(first.tenant, "Concerto", "COMPLETE", 10);
        presence(first.tenant, event, first.anna, 0);
        // La stessa persona nei due registri: le date del primo tenant non valgono per il secondo.
        event(second.tenant, "Prova", "COMPLETE", 10);
        membership(first.tenant, "anna", "joined_at = now() - interval '1 day'");

        assertThat(overview(second, "MEMBER").rows()).extracting(Row::label, row -> row.indicators().expected(), row -> row.indicators().presences())
            .containsExactly(tuple("anna Rossi", 1, 0), tuple("bruno Rossi", 1, 0));
        assertThat(overview(first, "MEMBER").rows()).extracting(Row::label, row -> row.indicators().expected(), row -> row.indicators().unexpectedPresences())
            .containsExactly(tuple("anna Rossi", 0, 1), tuple("bruno Rossi", 1, 0));
        long stranger = user(first.tenant, "straniero", "ROLE_USER");
        refused(() -> member(second, stranger), 404, "calendar.statisticsUser.notFound");
    }

    @Test
    void anErasedPersonLeavesTheStatistics() {
        Band band = band("att-erased");
        long event = event(band.tenant, "Concerto", "COMPLETE", 10);
        answer(band.tenant, event, band.anna, "AVAILABLE");
        presence(band.tenant, event, band.bruno, 0);
        presence(band.tenant, event, band.anna, 1);

        erasure.eraseUserData(subject("anna"), band.tenant);

        assertThat(overview(band, "MEMBER").rows()).extracting(Row::label).containsExactly("bruno Rossi");
        refused(() -> member(band, band.anna), 404, "calendar.statisticsUser.notFound");
        assertThat(own(band, "anna", AuthoritiesConstants.USER).events()).isEmpty();
    }

    @Test
    void thePeriodHasItsLimits() {
        Band band = band("att-period");
        LocalDate today = LocalDate.now(ROME);
        refused(() -> call(band.tenant, () -> statistics.overview(new StatisticsRequest(today.minusMonths(13).toString(), today.toString(), null, null, null), Pageable.unpaged())), 422,
            "calendar.statisticsPeriod.limit");
        refused(() -> call(band.tenant, () -> statistics.overview(new StatisticsRequest(today.toString(), today.minusDays(1).toString(), null, null, null), Pageable.unpaged())), 400,
            "calendar.statisticsPeriod.invalid");
    }

    /** The service opens its own transaction: a read-only one could not queue the notice to the administrators. */
    @Test
    void theExportNeutralizesTheCellsAndTellsTheAdministrators() {
        Band band = band("att-export");
        sql(band.tenant, "UPDATE app_user SET name = '=1+1', last_name = 'Rossi' WHERE id = " + band.anna);
        long event = event(band.tenant, "Concerto", "COMPLETE", 10);
        presence(band.tenant, event, band.anna, 0);

        for (String format : List.of("csv", "xlsx")) {
            var report = call(band.tenant, () -> reports.export(period("MEMBER"), Sort.by("name"), format, token(band, "manager", AuthoritiesConstants.ADMIN)));
            assertThat(report.fileName()).endsWith("." + format);
            if (format.equals("csv")) assertThat(new String(report.bytes(), StandardCharsets.UTF_8)).contains("\"'=1+1 Rossi\";1;0;0,0%;1;1;100,0%").contains("Tenant;\"" + band.tenant + "\"");
        }

        assertThat(values(band.tenant, "SELECT n.title || '|' || n.message || '|' || a.audience_value FROM notification_outbox n JOIN notification_outbox_audience a ON a.notification_event_id = n.id"
            + " WHERE n.aggregate_type = 'ATTENDANCE_STATISTICS' AND a.audience_value = 'ROLE_ADMIN'")).hasSize(2)
            .allSatisfy(notice -> assertThat(notice).startsWith("Calendario").contains("|“Mario Verdi” ha esportato le statistiche dal "));
    }

    /**
     * L'obiettivo della specifica: 12 mesi con circa 300 eventi e 200 soci entro 500 ms al 95° percentile. Il dataset è
     * quello della dashboard operativa, 700 eventi e 73.500 risposte, distribuiti su poco più di due anni.
     */
    @Test
    @Timeout(value = 10, unit = TimeUnit.MINUTES)
    void readsARealisticTenantWithAFixedNumberOfQueriesInTime() {
        Band small = band("att-small");
        presence(small.tenant, event(small.tenant, "Concerto", "COMPLETE", 10), small.anna, 0);
        sql(small.tenant, "UPDATE calendar_event SET convocation_mode = 'SELECTED'");
        String large = tenant("att-load");
        long person = seedRealisticTenant(large);
        LocalDate today = LocalDate.now(ROME);
        StatisticsRequest year = new StatisticsRequest(today.minusMonths(12).plusDays(1).toString(), today.toString(), "MEMBER", null, null);
        PageRequest page = PageRequest.of(0, 50, Sort.by("name"));

        List<String> few = statements(small.tenant, () -> statistics.overview(year, page));
        List<String> many = statements(large, () -> statistics.overview(year, page));
        Overview overview = call(large, () -> statistics.overview(year, page));
        long overviewP95 = p95(() -> call(large, () -> statistics.overview(year, page)));
        long memberP95 = p95(() -> call(large, () -> statistics.member(person, year)));
        LOG.info("attendance_statistics_load events={} rows={} statements={} overviewP95Ms={} memberP95Ms={}", overview.coverage().events(), overview.totalRows(), many.size(), overviewP95, memberP95);

        assertThat(overview.coverage().events()).isBetween(230, 320);
        assertThat(overview.totalRows()).isEqualTo(200);
        assertThat(many).as("query di un tenant con 700 eventi").hasSameSizeAs(few).hasSizeLessThanOrEqualTo(8);
        assertThat(statements(large, () -> statistics.member(person, year))).hasSizeLessThanOrEqualTo(8);
        assertThat(overviewP95).as("p95 della vista di gestione in millisecondi").isLessThan(500);
        assertThat(memberP95).as("p95 del dettaglio di un socio in millisecondi").isLessThan(500);
    }

    // ---- Fixtures --------------------------------------------------------------------------------------------------

    /**
     * A tenant with calendar, preparation, convocations and statistics on: Anna plays the trumpet, Bruno the flute and
     * then the clarinet, Ester is an external trumpet player, and the manager takes part in no event.
     */
    private record Band(String tenant, long anna, long bruno, long ester, long clarinet) {
    }

    private Band band(String prefix) {
        String tenant = tenant(prefix);
        long trumpet = instrument(tenant, "Tromba");
        long clarinet = instrument(tenant, "Clarinetto");
        long flute = instrument(tenant, "Flauto");
        user(tenant, "manager", "ROLE_ADMIN");
        return new Band(tenant, user(tenant, "anna", "ROLE_USER", trumpet), user(tenant, "bruno", "ROLE_USER", flute, clarinet), user(tenant, "ester", "ROLE_USER_EXTERNAL", trumpet), clarinet);
    }

    private long seedRealisticTenant(String tenant) {
        long trumpet = instrument(tenant, "Tromba");
        long clarinet = instrument(tenant, "Clarinetto");
        String prefix = "att-" + run + "-load-";
        sql(tenant, "INSERT INTO public.user_identity (keycloak_id, created_at) SELECT '" + prefix + "' || g, now() FROM generate_series(1, 200) g");
        sql(tenant, "INSERT INTO app_user (user_identity_id, keycloak_id, name, last_name, active) SELECT id, keycloak_id, 'Nome', keycloak_id, TRUE FROM public.user_identity WHERE keycloak_id LIKE '" + prefix + "%'");
        sql(tenant, "INSERT INTO app_user_role (user_id, role) SELECT id, CASE WHEN id % 5 = 0 THEN 'ROLE_USER_EXTERNAL' ELSE 'ROLE_USER' END FROM app_user");
        sql(tenant, "INSERT INTO user_instrument (user_id, instrument_id, display_order) SELECT id, CASE WHEN id % 2 = 0 THEN " + trumpet + " ELSE " + clarinet + " END, 0 FROM app_user");
        sql(tenant, "INSERT INTO public.tenant_user_membership (tenant_id, user_identity_id, active, joined_at) SELECT t.id, i.id, TRUE, now() - interval '5 years' FROM public.tenant t"
            + " CROSS JOIN public.user_identity i WHERE t.code = '" + tenant + "' AND i.keycloak_id LIKE '" + prefix + "%'");
        sql(tenant, "INSERT INTO calendar_event (name, state, start_date, end_date, convocation_mode, deleted, insert_by, insert_date, edit_by, edit_date)"
            + " SELECT 'Evento ' || g, CASE WHEN g % 5 = 0 THEN 'PUBLIC' ELSE 'COMPLETE' END, now() - g * interval '29 hours' - interval '3 hours', now() - g * interval '29 hours',"
            + " CASE WHEN g % 2 = 0 THEN 'SELECTED' ELSE 'ALL' END, FALSE, 'load', now(), 'load', now() FROM generate_series(1, 700) g");
        sql(tenant, "INSERT INTO calendar_event_availability (event_id, user_id, availability, response_date)"
            + " SELECT e.id, u.id, CASE WHEN (e.id + u.id) % 3 = 0 THEN 'UNAVAILABLE' ELSE 'AVAILABLE' END, now() FROM calendar_event e CROSS JOIN app_user u WHERE (e.id * 7 + u.id) % 40 < 21");
        sql(tenant, "INSERT INTO calendar_event_presence (event_id, user_id, display_order)"
            + " SELECT e.id, u.id, u.id FROM calendar_event e CROSS JOIN app_user u WHERE e.id % 4 <> 0 AND (e.id + u.id) % 2 = 0");
        sql(tenant, "INSERT INTO calendar_event_invitee (event_id, user_id, instrument_id, origin, invited_at, invited_by) SELECT e.id, u.id, ui.instrument_id, 'INSTRUMENT', now(), 'load'"
            + " FROM calendar_event e CROSS JOIN app_user u JOIN user_instrument ui ON ui.user_id = u.id WHERE e.convocation_mode = 'SELECTED' AND (e.id + u.id) % 3 = 0");
        assertThat(id(tenant, "SELECT count(*) FROM calendar_event_availability")).isEqualTo(73_500);
        return id(tenant, "SELECT MIN(id) FROM app_user");
    }

    private Overview overview(Band band, String groupBy) {
        return call(band.tenant, () -> statistics.overview(period(groupBy), PageRequest.of(0, 50, Sort.by("name"))));
    }

    private PersonStatistics member(Band band, long user) {
        return call(band.tenant, () -> statistics.member(user, period(null)));
    }

    private PersonStatistics own(Band band, String person, String authority) {
        return call(band.tenant, () -> statistics.own(period(null), token(band, person, authority)));
    }

    /** The last two months: the fixtures place the events by days from now. */
    private static StatisticsRequest period(String groupBy) {
        return filtered(groupBy, null, null);
    }

    private static StatisticsRequest filtered(String groupBy, Long instrument, String eventType) {
        LocalDate today = LocalDate.now(ROME);
        return new StatisticsRequest(today.minusMonths(2).toString(), today.toString(), groupBy, instrument, eventType);
    }

    private static void refused(ThrowingCallable action, int status, String key) {
        assertThatThrownBy(action).isInstanceOfSatisfying(RequestAlertException.class, error -> {
            assertThat(error.getErrorKey()).isEqualTo(key);
            assertThat(error.getStatusCode().value()).isEqualTo(status);
        });
    }

    private static List<String> statements(String tenant, Supplier<?> action) {
        RecordingStatementInspector.start();
        try {
            TenantContext.call(tenant, action);
        } catch (RuntimeException exception) {
            RecordingStatementInspector.stop();
            throw exception;
        }
        return RecordingStatementInspector.stop();
    }

    private static long p95(Runnable request) {
        for (int warmUp = 0; warmUp < 5; warmUp++) request.run();
        List<Long> durations = new ArrayList<>();
        for (int index = 0; index < 20; index++) {
            long startedAt = System.nanoTime();
            request.run();
            durations.add((System.nanoTime() - startedAt) / 1_000_000);
        }
        return durations.stream().sorted().toList().get((int) Math.ceil(0.95 * durations.size()) - 1);
    }

    private long event(String tenant, String name, String state, int daysAgo) {
        sql(tenant, "INSERT INTO calendar_event (name, state, location, start_date, end_date, deleted, insert_by, insert_date, edit_by, edit_date)"
            + " VALUES ('" + name + "', '" + state + "', 'Sede', now() - interval '" + daysAgo + " days 3 hours', now() - interval '" + daysAgo + " days 1 hour', FALSE, 'test', now(), 'test', now())");
        return id(tenant, "SELECT MAX(id) FROM calendar_event");
    }

    private void answer(String tenant, long event, long user, String availability) {
        sql(tenant, "INSERT INTO calendar_event_availability (event_id, user_id, availability, response_date) VALUES (" + event + ", " + user + ", '" + availability + "', now())");
    }

    private void presence(String tenant, long event, long user, int order) {
        sql(tenant, "INSERT INTO calendar_event_presence (event_id, user_id, display_order) VALUES (" + event + ", " + user + ", " + order + ")");
    }

    private void preparation(String tenant, long event, String profile, String presenceHash) {
        sql(tenant, "INSERT INTO calendar_event_preparation (event_id, profile, presence_confirmation_hash) VALUES (" + event + ", '" + profile + "', " + (presenceHash == null ? "NULL" : "'" + presenceHash + "'") + ")");
    }

    private void membership(String tenant, String person, String values) {
        sql(tenant, "UPDATE public.tenant_user_membership SET " + values + " WHERE tenant_id = (SELECT id FROM public.tenant WHERE code = '" + tenant + "')"
            + " AND user_identity_id = (SELECT id FROM public.user_identity WHERE keycloak_id = '" + subject(person) + "')");
    }

    private long instrument(String tenant, String name) {
        sql(tenant, "INSERT INTO instrument (name, insert_by, edit_by) VALUES ('" + name + "', 'test', 'test')");
        return id(tenant, "SELECT MAX(id) FROM instrument");
    }

    /** Someone who belongs to the tenant since a year; the same person may belong to more than one. */
    private long user(String tenant, String person, String role, long... instruments) {
        String subject = subject(person);
        identities.add(subject);
        sql(tenant, "INSERT INTO public.user_identity (keycloak_id, created_at) VALUES ('" + subject + "', now()) ON CONFLICT DO NOTHING");
        sql(tenant, "INSERT INTO app_user (user_identity_id, keycloak_id, name, last_name, active) SELECT id, keycloak_id, '" + person + "', 'Rossi', TRUE"
            + " FROM public.user_identity WHERE keycloak_id = '" + subject + "'");
        sql(tenant, "INSERT INTO public.tenant_user_membership (tenant_id, user_identity_id, active, joined_at) SELECT t.id, i.id, TRUE, now() - interval '1 year'"
            + " FROM public.tenant t CROSS JOIN public.user_identity i WHERE t.code = '" + tenant + "' AND i.keycloak_id = '" + subject + "'");
        long id = id(tenant, "SELECT MAX(id) FROM app_user");
        sql(tenant, "INSERT INTO app_user_role (user_id, role) VALUES (" + id + ", '" + role + "')");
        for (int index = 0; index < instruments.length; index++)
            sql(tenant, "INSERT INTO user_instrument (user_id, instrument_id, display_order) VALUES (" + id + ", " + instruments[index] + ", " + index + ")");
        return id;
    }

    private String subject(String person) {
        return "att-" + run + "-" + person;
    }

    private String tenant(String prefix) {
        String code = prefix + "-" + run;
        Date now = new Date();
        Tenants tenant = new Tenants();
        tenant.setName(code);
        tenant.setCode(code);
        tenant.setActive(true);
        tenant.setCalendarEnabled(true);
        tenant.setEventPreparationEnabled(true);
        tenant.setEventConvocationsEnabled(true);
        tenant.setAttendanceStatisticsEnabled(true);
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

    private void feature(String tenant, Consumer<Tenants> change) {
        Tenants row = tenantsRegistry.findByCodeAndDeletedFalse(tenant).orElseThrow();
        change.accept(row);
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

    private JwtAuthenticationToken token(Band band, String person, String... authorities) {
        Instant now = Instant.now();
        Jwt jwt = Jwt.withTokenValue("token").header("alg", "none").subject(subject(person)).claim("tenant", band.tenant)
            .claim("given_name", "Mario").claim("family_name", "Verdi").issuedAt(now).expiresAt(now.plusSeconds(300)).build();
        return new JwtAuthenticationToken(jwt, Arrays.stream(authorities).map(SimpleGrantedAuthority::new).toList(), subject(person));
    }
}
