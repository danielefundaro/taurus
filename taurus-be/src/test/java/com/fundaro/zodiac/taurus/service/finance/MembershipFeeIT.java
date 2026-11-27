package com.fundaro.zodiac.taurus.service.finance;

import com.fundaro.zodiac.taurus.IntegrationTest;
import com.fundaro.zodiac.taurus.domain.Tenants;
import com.fundaro.zodiac.taurus.domain.finance.FinancialAccountType;
import com.fundaro.zodiac.taurus.domain.finance.FinancialDirection;
import com.fundaro.zodiac.taurus.multitenancy.TenantSchemaProvisioningService;
import com.fundaro.zodiac.taurus.multitenancy.TenantTransactionExecutor;
import com.fundaro.zodiac.taurus.repository.TenantsRepository;
import com.fundaro.zodiac.taurus.repository.finance.MembershipFeePositionRepository;
import com.fundaro.zodiac.taurus.service.dto.finance.FinanceDtos.AccountDTO;
import com.fundaro.zodiac.taurus.service.dto.finance.FinanceDtos.AccountRequest;
import com.fundaro.zodiac.taurus.service.dto.finance.FinanceDtos.MovementRequest;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.AllocationRequest;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.OwnPositionDTO;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.PaymentDTO;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.PaymentRequest;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.PlanDTO;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.PlanRequest;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.PositionDTO;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.RateRequest;
import com.fundaro.zodiac.taurus.service.finance.MembershipFeeCalculator.Status;
import com.fundaro.zodiac.taurus.service.impl.DataErasureService;
import com.fundaro.zodiac.taurus.service.impl.FinanceService;
import com.fundaro.zodiac.taurus.test.DockerRequirement;
import com.fundaro.zodiac.taurus.web.rest.errors.RequestAlertException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Le quote associative su PostgreSQL (docs/membership-fees-spec.md): generazione ripetibile senza esterni, isolamento
 * tra tenant, pagamento idempotente datato in un esercizio già riportato, importo bloccato dal collegamento, voce della
 * dashboard, promemoria senza doppioni, consultazione personale, esportazione neutralizzata e cancellazione GDPR che
 * lascia importi e saldi invariati.
 */
@IntegrationTest
@TestPropertySource(
    properties = {
        "application.base-path=D:/data",
        "spring.liquibase.contexts=test",
        "spring.datasource.hikari.maximum-pool-size=8",
        "spring.datasource.hikari.minimum-idle=2",
        "spring.security.oauth2.client.registration.oidc.client-id=test",
        "spring.security.oauth2.client.registration.oidc.client-secret=test",
    }
)
class MembershipFeeIT {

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
    FinanceService financeService;
    @Autowired
    MembershipFeeService feeService;
    @Autowired
    MembershipFeeReportService reportService;
    @Autowired
    MembershipFeePositionRepository positionRepository;
    @Autowired
    DataErasureService dataErasureService;
    @Autowired
    JdbcTemplate jdbcTemplate;
    @PersistenceContext
    EntityManager entityManager;

    private final String run = UUID.randomUUID().toString().substring(0, 8);
    private final String ownerTenant = "fees-owner-" + run;
    private final String intruderTenant = "fees-intruder-" + run;

    @BeforeAll
    static void requireDocker() {
        DockerRequirement.required();
    }

    @BeforeEach
    void provisionBothTenants() {
        registerTenant(ownerTenant);
        registerTenant(intruderTenant);
        provisioningService.provision(ownerTenant);
        provisioningService.provision(intruderTenant);
    }

    @AfterEach
    void dropBothTenants() {
        try {
            provisioningService.dropSchema(ownerTenant);
            provisioningService.dropSchema(intruderTenant);
        } finally {
            tenantsRegistry.findByCodeAndDeletedFalse(ownerTenant).ifPresent(tenantsRegistry::delete);
            tenantsRegistry.findByCodeAndDeletedFalse(intruderTenant).ifPresent(tenantsRegistry::delete);
            jdbcTemplate.update("DELETE FROM public.user_identity WHERE keycloak_id LIKE ?", prefix() + "%");
        }
    }

    @Test
    void leavesTheSwitchOffForEveryTenantByDefault() {
        Map<String, Object> column = jdbcTemplate.queryForMap(
            "SELECT column_default, is_nullable FROM information_schema.columns"
                + " WHERE table_schema = 'public' AND table_name = 'tenant' AND column_name = 'membership_fees_enabled'"
        );
        assertThat(String.valueOf(column.get("column_default"))).isEqualTo("false");
        assertThat(column.get("is_nullable")).isEqualTo("NO");
        assertThat(id(ownerTenant, "SELECT count(*) FROM financial_category WHERE name = 'Quote associative' AND direction = 'INCOME' AND deleted = FALSE"))
            .isEqualTo(1L);
    }

    @Test
    void followsAPlanFromTheGenerationToTheErasureOfAMember() {
        Long anna = member("anna", "Anna", "Bianchi", "ROLE_USER");
        Long bruno = member("bruno", "Bruno", "Rossi", "ROLE_USER");
        member("carlo", "=Carlo", "Verdi", "ROLE_ARCHIVIST");
        member("elena", "Elena", "Neri", "ROLE_USER_EXTERNAL");
        Long categoryId = id(ownerTenant, "SELECT id FROM financial_category WHERE name = 'Quote associative' AND deleted = FALSE");

        // A cash account opened in 2025 and already carried over to 2026.
        AccountDTO cash = transactionExecutor.execute(ownerTenant, () -> {
            AccountDTO account = financeService.createAccount(
                new AccountRequest("Cassa", null, FinancialAccountType.CASH, "EUR", null, null, 0, new BigDecimal("100.00"), LocalDate.of(2025, 1, 1), "Fondo cassa"),
                owner()
            );
            financeService.rollover(2025, owner());
            return account;
        });
        assertThat(balanceOn(cash.id(), LocalDate.of(2026, 1, 1))).isEqualByComparingTo("100.00");

        PlanDTO plan = transactionExecutor.execute(ownerTenant, () -> feeService.createPlan(planRequest(categoryId), owner()));
        assertThatThrownBy(() -> transactionExecutor.execute(ownerTenant, () -> feeService.createPlan(planRequest(categoryId), owner())))
            .isInstanceOf(RequestAlertException.class)
            .extracting(error -> ((RequestAlertException) error).getErrorKey())
            .isEqualTo("finance.feePlan.yearExists");

        // Generation: every member except the external one, and nothing more the second time.
        assertThat(transactionExecutor.execute(ownerTenant, () -> feeService.generatePositions(plan.id(), owner())).created()).isEqualTo(3);
        assertThat(transactionExecutor.execute(ownerTenant, () -> feeService.generatePositions(plan.id(), owner())).created()).isZero();
        assertThat(transactionExecutor.execute(intruderTenant, () -> feeService.findPlans(authentication(intruderTenant, "user-1")))).isEmpty();
        assertThat(overdue()).isEqualTo(3L);

        Map<Long, Long> positionByUser = positions(plan.id()).stream().collect(Collectors.toMap(PositionDTO::userId, PositionDTO::id));
        assertThat(positionByUser).hasSize(3);

        // One income for two members, dated in the year already carried over, repeated with the same request key.
        UUID requestKey = UUID.randomUUID();
        PaymentRequest payment = new PaymentRequest(
            requestKey,
            cash.id(),
            LocalDate.of(2025, 2, 10),
            null,
            null,
            List.of(new AllocationRequest(positionByUser.get(anna), new BigDecimal("30")), new AllocationRequest(positionByUser.get(bruno), new BigDecimal("30")))
        );
        PaymentDTO first = transactionExecutor.execute(ownerTenant, () -> feeService.registerPayment(payment, owner()));
        PaymentDTO repeated = transactionExecutor.execute(ownerTenant, () -> feeService.registerPayment(payment, owner()));

        assertThat(repeated.movementId()).isEqualTo(first.movementId());
        assertThat(id(ownerTenant, "SELECT count(*) FROM financial_movement WHERE request_key = '" + requestKey + "'")).isEqualTo(1L);
        assertThat(id(ownerTenant, "SELECT count(*) FROM membership_fee_payment WHERE deleted = FALSE")).isEqualTo(2L);
        assertThat(id(ownerTenant, "SELECT count(*) FROM notification_outbox WHERE operation = 'PAYMENT_RECORDED'")).isEqualTo(1L);
        assertThat(id(ownerTenant, "SELECT category_id FROM financial_movement WHERE id = " + first.movementId())).isEqualTo(categoryId);
        assertThat(balanceOn(cash.id(), LocalDate.of(2026, 1, 1))).isEqualByComparingTo("160.00");
        assertThat(overdue()).isEqualTo(1L);

        // The link keeps the amount of the movement.
        assertThatThrownBy(() -> transactionExecutor.execute(ownerTenant, () -> financeService.updateMovement(
            first.movementId(),
            new MovementRequest(cash.id(), categoryId, null, FinancialDirection.INCOME, LocalDate.of(2025, 2, 10), null, new BigDecimal("70"), "Quote", null, null, null, null, null),
            owner()
        )))
            .isInstanceOf(RequestAlertException.class)
            .extracting(error -> ((RequestAlertException) error).getErrorKey())
            .isEqualTo("finance.movement.feePayment");

        // Reminders: only the open position, once a day.
        assertThat(transactionExecutor.execute(ownerTenant, () -> feeService.sendReminders(plan.id(), null, owner())).sent()).isEqualTo(1);
        assertThat(transactionExecutor.execute(ownerTenant, () -> feeService.sendReminders(plan.id(), null, owner())).sent()).isZero();

        // Each member reads only their own position; the external user has none.
        List<OwnPositionDTO> own = transactionExecutor.execute(ownerTenant, () -> feeService.findOwnPositions(authentication(ownerTenant, prefix() + "anna")));
        assertThat(own).singleElement().satisfies(position -> {
            assertThat(position.status()).isEqualTo(Status.PAID);
            assertThat(position.paymentDates()).containsExactly(LocalDate.of(2025, 2, 10));
        });
        assertThat(transactionExecutor.execute(ownerTenant, () -> feeService.findOwnPositions(authentication(ownerTenant, prefix() + "elena")))).isEmpty();

        // The export neutralizes the names that a spreadsheet would read as formulas.
        String csv = transactionExecutor.execute(ownerTenant, () -> new String(reportService.export(plan.id(), "csv", owner()).bytes(), StandardCharsets.UTF_8));
        assertThat(csv).contains("\"'=Carlo Verdi\"").contains("\"Anna Bianchi\"").doesNotContain("\"=Carlo");
        assertThat(id(ownerTenant, "SELECT count(*) FROM notification_outbox WHERE operation = 'REPORT_EXPORTED'")).isEqualTo(1L);

        // GDPR erasure of Anna: the name leaves the movement, amounts and balances stay.
        dataErasureService.eraseUserData(prefix() + "anna", ownerTenant);

        assertThat(text(ownerTenant, "SELECT counterparty FROM financial_movement WHERE id = " + first.movementId())).isEqualTo("Utente eliminato");
        assertThat(text(ownerTenant, "SELECT description FROM financial_movement WHERE id = " + first.movementId())).doesNotContain("Anna");
        assertThat(text(ownerTenant, "SELECT amount::text FROM financial_movement WHERE id = " + first.movementId())).startsWith("60.");
        assertThat(id(ownerTenant, "SELECT count(*) FROM membership_fee_payment WHERE deleted = FALSE")).isEqualTo(2L);
        assertThat(balanceOn(cash.id(), LocalDate.of(2026, 1, 1))).isEqualByComparingTo("160.00");
    }

    // ---------------------------------------------------------------------------------------------------------------

    private static PlanRequest planRequest(Long categoryId) {
        return new PlanRequest(
            2025,
            "Quota associativa 2025",
            null,
            LocalDate.of(2025, 3, 31),
            categoryId,
            List.of(new RateRequest(null, "Ordinaria", new BigDecimal("30"), true), new RateRequest(null, "Ridotta", new BigDecimal("15"), false)),
            null
        );
    }

    private List<PositionDTO> positions(Long planId) {
        return transactionExecutor.execute(ownerTenant, () -> feeService.findPositions(planId, null, null, null, null, 0, 50, owner()).items());
    }

    private long overdue() {
        return transactionExecutor.execute(ownerTenant, () -> {
            List<Object[]> rows = positionRepository.summarizeOverdue(LocalDate.now());
            return rows.isEmpty() || rows.getFirst()[0] == null ? 0L : ((Number) rows.getFirst()[0]).longValue();
        });
    }

    private BigDecimal balanceOn(Long accountId, LocalDate date) {
        return transactionExecutor.execute(ownerTenant, () -> financeService.accountBalance(accountId, date, owner()));
    }

    private Long member(String suffix, String name, String lastName, String role) {
        String keycloakId = prefix() + suffix;
        jdbcTemplate.update("INSERT INTO public.user_identity (keycloak_id, created_at) VALUES (?, CURRENT_TIMESTAMP) ON CONFLICT DO NOTHING", keycloakId);
        sql(ownerTenant, "INSERT INTO app_user (user_identity_id, keycloak_id, name, last_name, active) SELECT id, keycloak_id, '" + name + "', '" + lastName + "', TRUE"
            + " FROM public.user_identity WHERE keycloak_id = '" + keycloakId + "'");
        Long userId = id(ownerTenant, "SELECT id FROM app_user WHERE keycloak_id = '" + keycloakId + "'");
        sql(ownerTenant, "INSERT INTO app_user_role (user_id, role) VALUES (" + userId + ", '" + role + "')");
        return userId;
    }

    private void sql(String tenant, String statement) {
        transactionExecutor.execute(tenant, () -> entityManager.createNativeQuery(statement).executeUpdate());
    }

    private Long id(String tenant, String query) {
        return transactionExecutor.execute(tenant, () -> ((Number) entityManager.createNativeQuery(query).getSingleResult()).longValue());
    }

    private String text(String tenant, String query) {
        return transactionExecutor.execute(tenant, () -> (String) entityManager.createNativeQuery(query).getSingleResult());
    }

    private String prefix() {
        return "fees-" + run + "-";
    }

    private void registerTenant(String code) {
        Date now = new Date();
        Tenants tenant = new Tenants();
        tenant.setName(code);
        tenant.setCode(code);
        tenant.setActive(true);
        tenant.setFinanceEnabled(true);
        tenant.setMembershipFeesEnabled(true);
        tenant.setDeleted(false);
        tenant.setInsertBy("user-1");
        tenant.setInsertDate(now);
        tenant.setEditBy("user-1");
        tenant.setEditDate(now);
        tenant.setEntityVersion(0L);
        tenantsRegistry.save(tenant);
    }

    private JwtAuthenticationToken owner() {
        return authentication(ownerTenant, "user-1");
    }

    private static JwtAuthenticationToken authentication(String tenant, String subject) {
        Instant now = Instant.now();
        Jwt jwt = Jwt.withTokenValue("token").header("alg", "none").subject(subject).claim("tenant", tenant)
            .claim("given_name", "Mario").claim("family_name", "Rossi")
            .issuedAt(now).expiresAt(now.plusSeconds(300)).build();
        return new JwtAuthenticationToken(jwt);
    }
}
