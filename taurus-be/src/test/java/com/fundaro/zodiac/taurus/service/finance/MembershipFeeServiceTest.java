package com.fundaro.zodiac.taurus.service.finance;

import com.fundaro.zodiac.taurus.domain.Users;
import com.fundaro.zodiac.taurus.domain.enumeration.RoleEnum;
import com.fundaro.zodiac.taurus.domain.finance.AccountingYear;
import com.fundaro.zodiac.taurus.domain.finance.EventPayoutSettlement;
import com.fundaro.zodiac.taurus.domain.finance.FinancialAccount;
import com.fundaro.zodiac.taurus.domain.finance.FinancialCategory;
import com.fundaro.zodiac.taurus.domain.finance.FinancialCategoryDirection;
import com.fundaro.zodiac.taurus.domain.finance.FinancialDirection;
import com.fundaro.zodiac.taurus.domain.finance.FinancialMovement;
import com.fundaro.zodiac.taurus.domain.finance.FinancialMovementNature;
import com.fundaro.zodiac.taurus.domain.finance.MembershipFeePayment;
import com.fundaro.zodiac.taurus.domain.finance.MembershipFeePlan;
import com.fundaro.zodiac.taurus.domain.finance.MembershipFeePosition;
import com.fundaro.zodiac.taurus.domain.finance.MembershipFeeRate;
import com.fundaro.zodiac.taurus.domain.notification.NotificationSeverity;
import com.fundaro.zodiac.taurus.repository.UsersRepository;
import com.fundaro.zodiac.taurus.repository.finance.EventPayoutSettlementRepository;
import com.fundaro.zodiac.taurus.repository.finance.FinancialCategoryRepository;
import com.fundaro.zodiac.taurus.repository.finance.FinancialMovementRepository;
import com.fundaro.zodiac.taurus.repository.finance.MembershipFeePaymentRepository;
import com.fundaro.zodiac.taurus.repository.finance.MembershipFeePlanRepository;
import com.fundaro.zodiac.taurus.repository.finance.MembershipFeePositionRepository;
import com.fundaro.zodiac.taurus.repository.finance.MembershipFeeRateRepository;
import com.fundaro.zodiac.taurus.service.TenantTimeZoneService;
import com.fundaro.zodiac.taurus.service.dto.finance.FinanceDtos.MovementDTO;
import com.fundaro.zodiac.taurus.service.dto.finance.FinanceDtos.MovementRequest;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.AllocationRequest;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.LinkRequest;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.PaymentDTO;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.PaymentRequest;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.PlanDTO;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.PlanRequest;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.PositionDTO;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.PositionUpdateRequest;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.RateRequest;
import com.fundaro.zodiac.taurus.service.finance.MembershipFeeCalculator.Status;
import com.fundaro.zodiac.taurus.service.impl.FinanceService;
import com.fundaro.zodiac.taurus.service.impl.NotificationOutboxPublisher;
import com.fundaro.zodiac.taurus.service.notification.NotificationAudience;
import com.fundaro.zodiac.taurus.service.notification.NotificationCommand;
import com.fundaro.zodiac.taurus.web.rest.errors.RequestAlertException;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The membership fee service on the rules of docs/membership-fees-spec.md: plans and rates, generation of the positions,
 * derived states, payments with the exact sum, links of existing movements and reminders. The repositories are backed
 * by lists, so that the service reads back what it wrote.
 */
@ExtendWith(MockitoExtension.class)
class MembershipFeeServiceTest {

    private static final ZoneId ZONE = ZoneId.of("Europe/Rome");
    private static final LocalDate TODAY = LocalDate.now(ZONE);

    @Mock
    MembershipFeePlanRepository planRepository;
    @Mock
    MembershipFeeRateRepository rateRepository;
    @Mock
    MembershipFeePositionRepository positionRepository;
    @Mock
    MembershipFeePaymentRepository paymentRepository;
    @Mock
    FinancialCategoryRepository categoryRepository;
    @Mock
    FinancialMovementRepository movementRepository;
    @Mock
    EventPayoutSettlementRepository settlementRepository;
    @Mock
    UsersRepository userRepository;
    @Mock
    FinanceService financeService;
    @Mock
    TenantTimeZoneService timeZoneService;
    @Mock
    NotificationOutboxPublisher notificationPublisher;

    private MembershipFeeService service;
    private SimpleMeterRegistry meterRegistry;

    private final List<MembershipFeePlan> plans = new ArrayList<>();
    private final List<MembershipFeeRate> rates = new ArrayList<>();
    private final List<MembershipFeePosition> positions = new ArrayList<>();
    private final List<MembershipFeePayment> payments = new ArrayList<>();
    private final List<FinancialMovement> movements = new ArrayList<>();
    private final Map<Long, Users> users = Map.of(
        1L, user(1L, "Anna", "Bianchi", "kc-anna"),
        2L, user(2L, "Bruno", "Conti", "kc-bruno"),
        3L, user(3L, "Carla", "Danti", "kc-carla")
    );
    private final FinancialCategory category = category(140L, FinancialCategoryDirection.INCOME);
    private final FinancialAccount account = account(10L, "Cassa");
    private long nextId = 1000;

    @BeforeEach
    void setUp() {
        service = new MembershipFeeService(
            planRepository,
            rateRepository,
            positionRepository,
            paymentRepository,
            categoryRepository,
            movementRepository,
            settlementRepository,
            userRepository,
            financeService,
            timeZoneService
        );
        meterRegistry = new SimpleMeterRegistry();
        service.setNotificationPublisher(notificationPublisher);
        service.setMeterRegistry(meterRegistry);
        lenient().when(timeZoneService.currentZoneId()).thenReturn(ZONE);
        lenient().when(notificationPublisher.enqueue(any())).thenReturn(true);
        lenient().when(categoryRepository.findByIdAndDeletedFalse(140L)).thenReturn(Optional.of(category));

        lenient().when(planRepository.findActiveById(anyLong())).thenAnswer(invocation -> active(plans)
            .filter(plan -> plan.getId().equals(invocation.getArgument(0)))
            .findFirst());
        lenient().when(planRepository.findById(anyLong())).thenAnswer(invocation -> plans.stream()
            .filter(plan -> plan.getId().equals(invocation.getArgument(0)))
            .findFirst());
        lenient().when(planRepository.saveAndFlush(any())).thenAnswer(invocation -> store(plans, invocation.getArgument(0)));
        lenient().when(planRepository.save(any())).thenAnswer(invocation -> store(plans, invocation.getArgument(0)));

        lenient().when(rateRepository.findAllByPlanIdAndDeletedFalseOrderByDisplayOrderAscIdAsc(anyLong()))
            .thenAnswer(invocation -> active(rates).filter(rate -> rate.getPlanId().equals(invocation.getArgument(0))).toList());
        lenient().when(rateRepository.findAllById(any())).thenAnswer(invocation -> byIds(rates, invocation.getArgument(0)));
        lenient().when(rateRepository.findById(anyLong())).thenAnswer(invocation -> rates.stream()
            .filter(rate -> rate.getId().equals(invocation.getArgument(0)))
            .findFirst());
        lenient().when(rateRepository.saveAll(any())).thenAnswer(invocation -> storeAll(rates, invocation.getArgument(0)));
        lenient().when(rateRepository.saveAllAndFlush(any())).thenAnswer(invocation -> storeAll(rates, invocation.getArgument(0)));

        lenient().when(positionRepository.findAllByPlanIdAndDeletedFalseOrderByIdAsc(anyLong()))
            .thenAnswer(invocation -> active(positions).filter(position -> position.getPlanId().equals(invocation.getArgument(0))).toList());
        lenient().when(positionRepository.findUserIdsByPlanId(anyLong())).thenAnswer(invocation -> active(positions)
            .filter(position -> position.getPlanId().equals(invocation.getArgument(0)))
            .map(MembershipFeePosition::getUserId)
            .collect(Collectors.toSet()));
        lenient().when(positionRepository.findAllByIdInAndDeletedFalse(anyCollection()))
            .thenAnswer(invocation -> active(byIds(positions, invocation.getArgument(0)).stream()).toList());
        lenient().when(positionRepository.findAllById(any())).thenAnswer(invocation -> byIds(positions, invocation.getArgument(0)));
        lenient().when(positionRepository.findByIdAndDeletedFalse(anyLong())).thenAnswer(invocation -> active(positions)
            .filter(position -> position.getId().equals(invocation.getArgument(0)))
            .findFirst());
        lenient().when(positionRepository.saveAllAndFlush(any())).thenAnswer(invocation -> storeAll(positions, invocation.getArgument(0)));
        lenient().when(positionRepository.saveAndFlush(any())).thenAnswer(invocation -> store(positions, invocation.getArgument(0)));
        lenient().when(positionRepository.save(any())).thenAnswer(invocation -> store(positions, invocation.getArgument(0)));

        lenient().when(paymentRepository.findAllByMovementIdAndDeletedFalse(anyLong()))
            .thenAnswer(invocation -> active(payments).filter(payment -> payment.getMovementId().equals(invocation.getArgument(0))).toList());
        lenient().when(paymentRepository.findAllByPositionIdInAndDeletedFalse(anyCollection())).thenAnswer(invocation -> {
            Collection<Long> ids = invocation.getArgument(0);
            return active(payments).filter(payment -> ids.contains(payment.getPositionId())).toList();
        });
        lenient().when(paymentRepository.sumByPositionIds(anyCollection())).thenAnswer(invocation -> {
            Collection<Long> ids = invocation.getArgument(0);
            return active(payments)
                .filter(payment -> ids.contains(payment.getPositionId()))
                .collect(Collectors.groupingBy(MembershipFeePayment::getPositionId, Collectors.reducing(BigDecimal.ZERO, MembershipFeePayment::getAmount, BigDecimal::add)))
                .entrySet()
                .stream()
                .map(entry -> new Object[] { entry.getKey(), entry.getValue() })
                .toList();
        });
        lenient().when(paymentRepository.existsByPositionIdAndDeletedFalse(anyLong()))
            .thenAnswer(invocation -> active(payments).anyMatch(payment -> payment.getPositionId().equals(invocation.getArgument(0))));
        lenient().when(paymentRepository.saveAllAndFlush(any())).thenAnswer(invocation -> storeAll(payments, invocation.getArgument(0)));
        lenient().when(paymentRepository.saveAll(any())).thenAnswer(invocation -> storeAll(payments, invocation.getArgument(0)));
        lenient().when(paymentRepository.findMovementsWithAccount(anyCollection())).thenAnswer(invocation -> byIds(movements, invocation.getArgument(0)));
        lenient().when(paymentRepository.findMovementForUpdate(anyLong())).thenAnswer(invocation -> active(movements)
            .filter(movement -> movement.getId().equals(invocation.getArgument(0)))
            .findFirst());
        lenient().when(movementRepository.findByIdAndDeletedFalse(anyLong())).thenAnswer(invocation -> active(movements)
            .filter(movement -> movement.getId().equals(invocation.getArgument(0)))
            .findFirst());

        lenient().when(userRepository.findAllById(any())).thenAnswer(invocation -> {
            Collection<Long> ids = toCollection(invocation.getArgument(0));
            return ids.stream().map(users::get).filter(java.util.Objects::nonNull).toList();
        });
    }

    // -------------------------------------------------------------------------------------------------------------
    // Plans

    @Test
    void createsAPlanWithItsRatesInTheAccountingYear() {
        AccountingYear year = year(2027);
        when(financeService.ensureAccountingYear(2027, "user-1")).thenReturn(year);

        PlanDTO plan = service.createPlan(
            planRequest(List.of(new RateRequest(null, "Ordinaria", new BigDecimal("30"), true), new RateRequest(null, "Ridotta", new BigDecimal("15"), false))),
            authentication()
        );

        assertThat(plan.year()).isEqualTo(2027);
        assertThat(plan.rates()).extracting(rate -> rate.name()).containsExactly("Ordinaria", "Ridotta");
        assertThat(plan.rates()).extracting(rate -> rate.defaultRate()).containsExactly(true, false);
        assertThat(plan.totals().positions()).isZero();
        ArgumentCaptor<NotificationCommand> notice = ArgumentCaptor.forClass(NotificationCommand.class);
        verify(notificationPublisher).enqueue(notice.capture());
        assertThat(notice.getValue().title()).isEqualTo("Economia: piano delle quote aggiornato");
        assertThat(notice.getValue().aggregateType()).isEqualTo("MEMBERSHIP_FEE");
        assertThat(notice.getValue().audiences()).contains(NotificationAudience.role(RoleEnum.ROLE_TREASURER));
    }

    @Test
    void refusesAPlanWithoutADefaultRateOrWithTwo() {
        assertThatThrownBy(() -> service.createPlan(planRequest(List.of(new RateRequest(null, "Ordinaria", BigDecimal.TEN, false))), authentication()))
            .extracting(error -> ((RequestAlertException) error).getErrorKey())
            .isEqualTo("finance.feeRate.required");
        assertThatThrownBy(() ->
            service.createPlan(
                planRequest(List.of(new RateRequest(null, "A", BigDecimal.TEN, true), new RateRequest(null, "B", BigDecimal.ONE, true))),
                authentication()
            )
        )
            .extracting(error -> ((RequestAlertException) error).getErrorKey())
            .isEqualTo("finance.feeRate.invalid");
        assertThatThrownBy(() ->
            service.createPlan(
                planRequest(List.of(new RateRequest(null, "Ordinaria", BigDecimal.TEN, true), new RateRequest(null, "ordinaria ", BigDecimal.ONE, false))),
                authentication()
            )
        )
            .extracting(error -> ((RequestAlertException) error).getErrorKey())
            .isEqualTo("finance.feeRate.nameExists");
        verify(financeService, never()).ensureAccountingYear(anyInt(), anyString());
    }

    @Test
    void refusesASecondPlanForTheSameYearAndAnExpenseCategory() {
        AccountingYear year = year(2027);
        when(financeService.ensureAccountingYear(2027, "user-1")).thenReturn(year);
        when(planRepository.existsByAccountingYear_IdAndDeletedFalse(year.getId())).thenReturn(true);

        assertThatThrownBy(() -> service.createPlan(planRequest(defaultRates()), authentication()))
            .extracting(error -> ((RequestAlertException) error).getErrorKey())
            .isEqualTo("finance.feePlan.yearExists");

        category.setDirection(FinancialCategoryDirection.EXPENSE);
        assertThatThrownBy(() -> service.createPlan(planRequest(defaultRates()), authentication()))
            .extracting(error -> ((RequestAlertException) error).getErrorKey())
            .isEqualTo("finance.feePlan.categoryDirection");
    }

    @Test
    void refusesAStalePlanAndTheRemovalOfARateInUse() {
        MembershipFeePlan plan = plan(TODAY.plusMonths(1));
        MembershipFeeRate ordinary = rate(plan, "Ordinaria", "30", true);
        MembershipFeeRate reduced = rate(plan, "Ridotta", "15", false);
        position(plan, 1L, reduced);
        when(financeService.ensureAccountingYear(2027, "user-1")).thenReturn(plan.getAccountingYear());

        PlanRequest stale = new PlanRequest(2027, "Quota associativa 2027", null, plan.getDueDate(), 140L, defaultRates(), 7L);
        assertThatThrownBy(() -> service.updatePlan(plan.getId(), stale, authentication()))
            .extracting(error -> ((RequestAlertException) error).getErrorKey())
            .isEqualTo("finance.feePlan.versionConflict");

        PlanRequest withoutReduced = new PlanRequest(
            2027, "Quota associativa 2027", null, plan.getDueDate(), 140L,
            List.of(new RateRequest(ordinary.getId(), "Ordinaria", new BigDecimal("30"), true)), null
        );
        when(positionRepository.existsByRateIdAndDeletedFalse(reduced.getId())).thenReturn(true);
        assertThatThrownBy(() -> service.updatePlan(plan.getId(), withoutReduced, authentication()))
            .extracting(error -> ((RequestAlertException) error).getErrorKey())
            .isEqualTo("finance.feeRate.inUse");
    }

    @Test
    void refusesToDeleteAPlanWithPayments() {
        MembershipFeePlan plan = plan(TODAY.plusMonths(1));
        MembershipFeePosition position = position(plan, 1L, rate(plan, "Ordinaria", "30", true));
        when(paymentRepository.existsByPositionIdInAndDeletedFalse(List.of(position.getId()))).thenReturn(true);

        assertThatThrownBy(() -> service.deletePlan(plan.getId(), authentication()))
            .extracting(error -> ((RequestAlertException) error).getErrorKey())
            .isEqualTo("finance.feePlan.locked");
        assertThat(plan.isDeleted()).isFalse();
    }

    // -------------------------------------------------------------------------------------------------------------
    // Positions

    @Test
    void offersTheUsersWithoutAPositionMarkingExternalAndInactiveOnes() {
        MembershipFeePlan plan = plan(TODAY.plusMonths(1));
        MembershipFeeRate ordinary = rate(plan, "Ordinaria", "30", true);
        position(plan, 1L, ordinary);
        Users withPosition = user(1L, "Anna", "Bianchi", "kc-1");
        withPosition.setRoles(Set.of(RoleEnum.ROLE_USER));
        Users external = user(2L, "Carlo", "Verdi", "kc-2");
        external.setRoles(Set.of(RoleEnum.ROLE_USER_EXTERNAL));
        Users inactive = user(3L, "Bruno", "Rossi", "kc-3");
        inactive.setActive(false);
        inactive.setRoles(Set.of(RoleEnum.ROLE_USER, RoleEnum.ROLE_USER_EXTERNAL));
        when(userRepository.findAllNotDeletedWithRoles()).thenReturn(List.of(withPosition, external, inactive));

        var options = service.findAvailableMembers(plan.getId(), authentication());

        assertThat(options).extracting(option -> option.id()).containsExactly(3L, 2L);
        assertThat(options.get(0).active()).isFalse();
        assertThat(options.get(0).external()).isFalse();
        assertThat(options.get(1).active()).isTrue();
        assertThat(options.get(1).external()).isTrue();
    }

    @Test
    void generatesOnlyTheMissingPositionsOfTheMembersAndCanBeRepeated() {
        MembershipFeePlan plan = plan(TODAY.plusMonths(1));
        rate(plan, "Ridotta", "15", false);
        MembershipFeeRate ordinary = rate(plan, "Ordinaria", "30", true);
        position(plan, 1L, ordinary);
        when(userRepository.findActiveIdsWithRoleOtherThan(RoleEnum.ROLE_USER_EXTERNAL)).thenReturn(List.of(1L, 2L, 3L));

        assertThat(service.generatePositions(plan.getId(), authentication()).created()).isEqualTo(2);
        assertThat(active(positions).map(MembershipFeePosition::getUserId)).containsExactlyInAnyOrder(1L, 2L, 3L);
        assertThat(active(positions).filter(position -> position.getUserId() != 1L))
            .allSatisfy(position -> {
                assertThat(position.getRateId()).isEqualTo(ordinary.getId());
                assertThat(position.getAmountDue()).isEqualByComparingTo("30");
                assertThat(position.isAmountOverridden()).isFalse();
            });

        // Repeated: nothing to create, no notice.
        assertThat(service.generatePositions(plan.getId(), authentication()).created()).isZero();
        ArgumentCaptor<NotificationCommand> notice = ArgumentCaptor.forClass(NotificationCommand.class);
        verify(notificationPublisher, times(1)).enqueue(notice.capture());
        assertThat(notice.getValue().message()).isEqualTo("Sono state create 2 posizioni per “Quota associativa 2027”.");
    }

    @Test
    void asksTheMembersWithoutTheExternalOnlyRole() {
        MembershipFeePlan plan = plan(TODAY.plusMonths(1));
        rate(plan, "Ordinaria", "30", true);
        when(userRepository.findActiveIdsWithRoleOtherThan(RoleEnum.ROLE_USER_EXTERNAL)).thenReturn(List.of());

        assertThat(service.generatePositions(plan.getId(), authentication()).created()).isZero();
        verify(userRepository).findActiveIdsWithRoleOtherThan(RoleEnum.ROLE_USER_EXTERNAL);
    }

    @Test
    void derivesTheStatesOfThePositionsAndCountsThem() {
        MembershipFeePlan plan = plan(TODAY.minusDays(1));
        MembershipFeeRate ordinary = rate(plan, "Ordinaria", "30", true);
        MembershipFeePosition paid = position(plan, 1L, ordinary);
        MembershipFeePosition partial = position(plan, 2L, ordinary);
        MembershipFeePosition exempt = position(plan, 3L, ordinary);
        exempt.setExempt(true);
        FinancialMovement movement = movement(500L, FinancialDirection.INCOME, "40");
        payment(paid, movement, "30");
        payment(partial, movement, "10");

        List<PositionDTO> result = service.findPositions(plan.getId(), null, null, null, null, 0, 50, authentication()).items();

        assertThat(result).extracting(PositionDTO::userName).containsExactly("Anna Bianchi", "Bruno Conti", "Carla Danti");
        assertThat(result).extracting(PositionDTO::status).containsExactly(Status.PAID, Status.PARTIALLY_PAID, Status.EXEMPT);
        assertThat(result).extracting(PositionDTO::overdue).containsExactly(false, true, false);
        assertThat(result.get(1).remaining()).isEqualByComparingTo("20");
        assertThat(result.get(0).payments()).singleElement().satisfies(link -> assertThat(link.accountName()).isEqualTo("Cassa"));

        assertThat(service.findPositions(plan.getId(), null, true, null, null, 0, 50, authentication()).items())
            .extracting(PositionDTO::userId)
            .containsExactly(2L);
        assertThat(service.findPositions(plan.getId(), null, null, null, "carla", 0, 50, authentication()).totalItems()).isEqualTo(1);

        when(planRepository.findAllActive()).thenReturn(List.of(plan));
        when(rateRepository.findAllByPlanIdInAndDeletedFalseOrderByDisplayOrderAscIdAsc(List.of(plan.getId()))).thenReturn(List.of(ordinary));
        when(positionRepository.findAllByPlanIdInAndDeletedFalse(List.of(plan.getId()))).thenReturn(List.of(paid, partial, exempt));
        PlanDTO summary = service.findPlans(authentication()).getFirst();
        assertThat(summary.totals().due()).isEqualByComparingTo("60");
        assertThat(summary.totals().paid()).isEqualByComparingTo("40");
        assertThat(summary.totals().remaining()).isEqualByComparingTo("20");
        assertThat(summary.totals().fullyPaid()).isEqualTo(1);
        assertThat(summary.totals().partiallyPaid()).isEqualTo(1);
        assertThat(summary.totals().exempt()).isEqualTo(1);
        assertThat(summary.totals().overdue()).isEqualTo(1);
        assertThat(summary.rates()).singleElement().satisfies(rate -> assertThat(rate.inUse()).isTrue());
    }

    @Test
    void correctsTheAmountOfAPositionAndRefusesAStaleVersion() {
        MembershipFeePlan plan = plan(TODAY.plusMonths(1));
        MembershipFeeRate ordinary = rate(plan, "Ordinaria", "30", true);
        MembershipFeeRate reduced = rate(plan, "Ridotta", "15", false);
        MembershipFeePosition position = position(plan, 1L, ordinary);

        PositionDTO corrected = service.updatePosition(
            position.getId(),
            new PositionUpdateRequest(reduced.getId(), new BigDecimal("12"), false, " Accordo del direttivo ", null),
            authentication()
        );
        assertThat(corrected.amountDue()).isEqualByComparingTo("12");
        assertThat(corrected.amountOverridden()).isTrue();
        assertThat(corrected.rateName()).isEqualTo("Ridotta");
        assertThat(corrected.notes()).isEqualTo("Accordo del direttivo");

        PositionDTO back = service.updatePosition(position.getId(), new PositionUpdateRequest(reduced.getId(), null, false, null, null), authentication());
        assertThat(back.amountDue()).isEqualByComparingTo("15");
        assertThat(back.amountOverridden()).isFalse();

        assertThatThrownBy(() ->
            service.updatePosition(position.getId(), new PositionUpdateRequest(null, null, false, null, 9L), authentication())
        )
            .extracting(error -> ((RequestAlertException) error).getErrorKey())
            .isEqualTo("finance.feePosition.versionConflict");
    }

    @Test
    void refusesToDeleteAPositionWithPayments() {
        MembershipFeePlan plan = plan(TODAY.plusMonths(1));
        MembershipFeePosition position = position(plan, 1L, rate(plan, "Ordinaria", "30", true));
        payment(position, movement(500L, FinancialDirection.INCOME, "30"), "30");

        assertThatThrownBy(() -> service.deletePosition(position.getId(), authentication()))
            .extracting(error -> ((RequestAlertException) error).getErrorKey())
            .isEqualTo("finance.feePosition.locked");
        assertThat(position.isDeleted()).isFalse();
    }

    // -------------------------------------------------------------------------------------------------------------
    // Payments

    @Test
    void registersOneIncomeMovementForTheSumOfThePositions() {
        MembershipFeePlan plan = plan(TODAY.plusMonths(1));
        MembershipFeeRate ordinary = rate(plan, "Ordinaria", "30", true);
        MembershipFeePosition anna = position(plan, 1L, ordinary);
        MembershipFeePosition bruno = position(plan, 2L, ordinary);
        UUID key = UUID.randomUUID();
        when(financeService.createLinkedMovement(any(), eq("user-1"))).thenAnswer(invocation -> {
            MovementRequest request = invocation.getArgument(0);
            movement(600L, request.direction(), request.amount().toPlainString());
            return movementDto(600L, request.amount());
        });

        PaymentDTO result = service.registerPayment(
            new PaymentRequest(key, 10L, TODAY, null, null, List.of(new AllocationRequest(anna.getId(), new BigDecimal("30")), new AllocationRequest(bruno.getId(), new BigDecimal("15")))),
            authentication()
        );

        ArgumentCaptor<MovementRequest> request = ArgumentCaptor.forClass(MovementRequest.class);
        verify(financeService).createLinkedMovement(request.capture(), eq("user-1"));
        assertThat(request.getValue().direction()).isEqualTo(FinancialDirection.INCOME);
        assertThat(request.getValue().amount()).isEqualByComparingTo("45");
        assertThat(request.getValue().categoryId()).isEqualTo(140L);
        assertThat(request.getValue().counterparty()).isEqualTo("Anna Bianchi");
        assertThat(request.getValue().description()).isEqualTo("Quota associativa 2027 · Anna Bianchi");
        assertThat(request.getValue().requestKey()).isEqualTo(key);
        assertThat(result.allocations()).extracting(allocation -> allocation.amount()).containsExactly(new BigDecimal("30.0000"), new BigDecimal("15.0000"));

        // One management notice and one personal notice per member, without amounts.
        ArgumentCaptor<NotificationCommand> notices = ArgumentCaptor.forClass(NotificationCommand.class);
        verify(notificationPublisher, times(3)).enqueue(notices.capture());
        assertThat(notices.getAllValues()).filteredOn(notice -> notice.operation().equals("PAYMENT_RECORDED")).singleElement()
            .satisfies(notice -> assertThat(notice.message().replace('\u00a0', ' ')).isEqualTo("“Mario Rossi” ha registrato un pagamento di 45,00 € per 2 posizioni."));
        assertThat(notices.getAllValues()).filteredOn(notice -> notice.operation().equals("PAYMENT_MEMBER"))
            .extracting(NotificationCommand::audiences)
            .containsExactlyInAnyOrder(Set.of(NotificationAudience.user("kc-anna")), Set.of(NotificationAudience.user("kc-bruno")));
        assertThat(notices.getAllValues()).filteredOn(notice -> notice.operation().equals("PAYMENT_MEMBER"))
            .allSatisfy(notice -> assertThat(notice.message()).doesNotContain("€"));
        assertThat(meterRegistry.counter("taurus.membership_fees.payments", "outcome", "registered").count()).isEqualTo(1);
    }

    @Test
    void repeatsAPaymentWithTheSameKeyWithoutWriting() {
        MembershipFeePlan plan = plan(TODAY.plusMonths(1));
        MembershipFeePosition anna = position(plan, 1L, rate(plan, "Ordinaria", "30", true));
        FinancialMovement movement = movement(600L, FinancialDirection.INCOME, "30");
        payment(anna, movement, "30");
        UUID key = UUID.randomUUID();
        when(movementRepository.findByRequestKeyAndDeletedFalse(key)).thenReturn(Optional.of(movement));

        PaymentDTO result = service.registerPayment(
            new PaymentRequest(key, 10L, TODAY, null, null, List.of(new AllocationRequest(anna.getId(), new BigDecimal("30")))),
            authentication()
        );

        assertThat(result.movementId()).isEqualTo(600L);
        verify(financeService, never()).createLinkedMovement(any(), anyString());
        verify(paymentRepository, never()).saveAllAndFlush(any());
        verify(notificationPublisher, never()).enqueue(any());
    }

    @Test
    void refusesAPaymentOverPositionsOfDifferentPlansOrWithoutAmounts() {
        MembershipFeePlan first = plan(TODAY.plusMonths(1));
        MembershipFeePlan second = plan(TODAY.plusMonths(2));
        MembershipFeePosition anna = position(first, 1L, rate(first, "Ordinaria", "30", true));
        MembershipFeePosition bruno = position(second, 2L, rate(second, "Ordinaria", "30", true));

        assertThatThrownBy(() ->
            service.registerPayment(
                new PaymentRequest(null, 10L, TODAY, null, null, List.of(new AllocationRequest(anna.getId(), BigDecimal.TEN), new AllocationRequest(bruno.getId(), BigDecimal.TEN))),
                authentication()
            )
        )
            .extracting(error -> ((RequestAlertException) error).getErrorKey())
            .isEqualTo("finance.feePayment.invalid");
        assertThatThrownBy(() ->
            service.registerPayment(new PaymentRequest(null, 10L, TODAY, null, null, List.of(new AllocationRequest(anna.getId(), BigDecimal.ZERO))), authentication())
        )
            .extracting(error -> ((RequestAlertException) error).getErrorKey())
            .isEqualTo("finance.feePayment.invalid");
        verify(financeService, never()).createLinkedMovement(any(), anyString());
    }

    @Test
    void linksAnExistingIncomeOnlyWithTheExactSum() {
        MembershipFeePlan plan = plan(TODAY.plusMonths(1));
        MembershipFeeRate ordinary = rate(plan, "Ordinaria", "30", true);
        MembershipFeePosition anna = position(plan, 1L, ordinary);
        MembershipFeePosition bruno = position(plan, 2L, ordinary);
        movement(700L, FinancialDirection.INCOME, "45");

        assertThatThrownBy(() -> service.linkMovement(new LinkRequest(700L, List.of(new AllocationRequest(anna.getId(), new BigDecimal("30")))), authentication()))
            .extracting(error -> ((RequestAlertException) error).getErrorKey())
            .isEqualTo("finance.feePayment.amountMismatch");

        List<AllocationRequest> split = List.of(new AllocationRequest(anna.getId(), new BigDecimal("30")), new AllocationRequest(bruno.getId(), new BigDecimal("15")));
        assertThat(service.linkMovement(new LinkRequest(700L, split), authentication()).allocations()).hasSize(2);

        // The same split again returns the links; a different one is refused.
        assertThat(service.linkMovement(new LinkRequest(700L, split), authentication()).allocations()).hasSize(2);
        assertThat(active(payments).count()).isEqualTo(2);
        assertThatThrownBy(() ->
            service.linkMovement(
                new LinkRequest(700L, List.of(new AllocationRequest(anna.getId(), new BigDecimal("45")))),
                authentication()
            )
        )
            .extracting(error -> ((RequestAlertException) error).getErrorKey())
            .isEqualTo("finance.feePayment.exists");
        assertThat(meterRegistry.counter("taurus.membership_fees.payments", "outcome", "linked").count()).isEqualTo(1);
        assertThat(meterRegistry.counter("taurus.membership_fees.payments", "outcome", "replayed").count()).isEqualTo(1);
    }

    @Test
    void refusesToLinkAnExpenseOrASettlementOfTheShares() {
        MembershipFeePlan plan = plan(TODAY.plusMonths(1));
        MembershipFeePosition anna = position(plan, 1L, rate(plan, "Ordinaria", "30", true));
        movement(800L, FinancialDirection.EXPENSE, "30");
        movement(801L, FinancialDirection.INCOME, "30");
        when(settlementRepository.findAllByMovementIdAndDeletedFalse(801L)).thenReturn(List.of(new EventPayoutSettlement()));
        List<AllocationRequest> allocation = List.of(new AllocationRequest(anna.getId(), new BigDecimal("30")));

        assertThatThrownBy(() -> service.linkMovement(new LinkRequest(800L, allocation), authentication()))
            .extracting(error -> ((RequestAlertException) error).getErrorKey())
            .isEqualTo("finance.feePayment.directionInvalid");
        assertThatThrownBy(() -> service.linkMovement(new LinkRequest(801L, allocation), authentication()))
            .extracting(error -> ((RequestAlertException) error).getErrorKey())
            .isEqualTo("finance.feePayment.exists");
        assertThat(payments).isEmpty();
    }

    @Test
    void unlinksAMovementThatStaysAnOrdinaryIncome() {
        MembershipFeePlan plan = plan(TODAY.plusMonths(1));
        MembershipFeePosition anna = position(plan, 1L, rate(plan, "Ordinaria", "30", true));
        FinancialMovement movement = movement(900L, FinancialDirection.INCOME, "30");
        MembershipFeePayment link = payment(anna, movement, "30");

        service.unlinkMovement(900L, authentication());

        assertThat(link.isDeleted()).isTrue();
        assertThat(movement.isDeleted()).isFalse();
        assertThat(service.findMovementPayment(900L, authentication())).isEmpty();
    }

    @Test
    void offersOnlyTheCandidatesWithTheAmountAndTheText() {
        FinancialMovement first = movement(1L, FinancialDirection.INCOME, "30");
        first.setCounterparty("Anna Bianchi");
        FinancialMovement second = movement(2L, FinancialDirection.INCOME, "30");
        second.setDescription("Contributo comunale");
        FinancialMovement third = movement(3L, FinancialDirection.INCOME, "45");
        third.setCounterparty("Anna Bianchi");
        when(paymentRepository.findLinkCandidates(FinancialDirection.INCOME, FinancialMovementNature.ORDINARY, TODAY.withDayOfYear(1), TODAY))
            .thenReturn(List.of(first, second, third));

        assertThat(service.findCandidates(null, null, new BigDecimal("30.00"), "bianchi", authentication()))
            .extracting(candidate -> candidate.movementId())
            .containsExactly(1L);
        assertThatThrownBy(() -> service.findCandidates(TODAY, TODAY.minusDays(1), null, null, authentication()))
            .extracting(error -> ((RequestAlertException) error).getErrorKey())
            .isEqualTo("finance.report.invalidPeriod");
    }

    // -------------------------------------------------------------------------------------------------------------
    // Reminders and own positions

    @Test
    void remindsOnlyTheOpenPositionsWithADailyKey() {
        MembershipFeePlan plan = plan(TODAY.minusDays(1));
        MembershipFeeRate ordinary = rate(plan, "Ordinaria", "30", true);
        MembershipFeePosition paid = position(plan, 1L, ordinary);
        position(plan, 2L, ordinary);
        MembershipFeePosition exempt = position(plan, 3L, ordinary);
        exempt.setExempt(true);
        payment(paid, movement(500L, FinancialDirection.INCOME, "30"), "30");

        assertThat(service.sendReminders(plan.getId(), null, authentication()).sent()).isEqualTo(1);

        ArgumentCaptor<NotificationCommand> notices = ArgumentCaptor.forClass(NotificationCommand.class);
        verify(notificationPublisher, times(2)).enqueue(notices.capture());
        NotificationCommand reminder = notices.getAllValues().getFirst();
        assertThat(reminder.audiences()).containsExactly(NotificationAudience.user("kc-bruno"));
        assertThat(reminder.title()).isEqualTo("Quote: quota da versare");
        assertThat(reminder.message()).startsWith("La quota 2027 è scaduta il ");
        assertThat(reminder.severity()).isEqualTo(NotificationSeverity.WARNING);
        assertThat(reminder.eventKey()).contains(String.valueOf(plan.getId())).contains(TODAY.toString());
        assertThat(notices.getAllValues().get(1).message()).isEqualTo("Promemoria inviato a 1 socio.");
        assertThat(meterRegistry.counter("taurus.membership_fees.reminders").count()).isEqualTo(1);
    }

    @Test
    void aReminderAlreadyQueuedTodayIsNotCounted() {
        MembershipFeePlan plan = plan(TODAY.plusDays(5));
        position(plan, 2L, rate(plan, "Ordinaria", "30", true));
        when(notificationPublisher.enqueue(any())).thenReturn(false);

        assertThat(service.sendReminders(plan.getId(), null, authentication()).sent()).isZero();
        verify(notificationPublisher, times(1)).enqueue(any());
    }

    @Test
    void showsTheMemberOnlyTheirOwnPositions() {
        MembershipFeePlan plan = plan(TODAY.plusDays(5));
        MembershipFeeRate ordinary = rate(plan, "Ordinaria", "30", true);
        MembershipFeePosition own = position(plan, 1L, ordinary);
        payment(own, movement(500L, FinancialDirection.INCOME, "10"), "10");
        Users mario = user(1L, "Anna", "Bianchi", "user-1");
        when(userRepository.findByKeycloakIdAndDeletedFalse("user-1")).thenReturn(Optional.of(mario));
        when(positionRepository.findAllByUserIdAndDeletedFalse(1L)).thenReturn(List.of(own));
        when(planRepository.findAllActiveByIdIn(any())).thenReturn(List.of(plan));

        assertThat(service.findOwnPositions(authentication())).singleElement().satisfies(position -> {
            assertThat(position.year()).isEqualTo(2027);
            assertThat(position.rateName()).isEqualTo("Ordinaria");
            assertThat(position.status()).isEqualTo(Status.PARTIALLY_PAID);
            assertThat(position.remaining()).isEqualByComparingTo("20");
            assertThat(position.paymentDates()).containsExactly(TODAY);
        });
    }

    // -------------------------------------------------------------------------------------------------------------
    // Fixtures

    private MembershipFeePlan plan(LocalDate dueDate) {
        MembershipFeePlan plan = new MembershipFeePlan();
        plan.setId(nextId++);
        plan.setAccountingYear(year(2027));
        plan.setName("Quota associativa 2027");
        plan.setDueDate(dueDate);
        plan.setCategory(category);
        plans.add(plan);
        return plan;
    }

    private MembershipFeeRate rate(MembershipFeePlan plan, String name, String amount, boolean defaultRate) {
        MembershipFeeRate rate = new MembershipFeeRate();
        rate.setId(nextId++);
        rate.setPlanId(plan.getId());
        rate.setName(name);
        rate.setAmount(new BigDecimal(amount).setScale(4));
        rate.setDefaultRate(defaultRate);
        rates.add(rate);
        return rate;
    }

    private MembershipFeePosition position(MembershipFeePlan plan, Long userId, MembershipFeeRate rate) {
        MembershipFeePosition position = new MembershipFeePosition();
        position.setId(nextId++);
        position.setPlanId(plan.getId());
        position.setUserId(userId);
        position.setRateId(rate.getId());
        position.setAmountDue(rate.getAmount());
        positions.add(position);
        return position;
    }

    private FinancialMovement movement(Long id, FinancialDirection direction, String amount) {
        FinancialMovement movement = new FinancialMovement();
        movement.setId(id);
        movement.setAccount(account);
        movement.setCategory(category);
        movement.setDirection(direction);
        movement.setNature(FinancialMovementNature.ORDINARY);
        movement.setBookingDate(TODAY);
        movement.setAmount(new BigDecimal(amount).setScale(4));
        movements.add(movement);
        return movement;
    }

    private MembershipFeePayment payment(MembershipFeePosition position, FinancialMovement movement, String amount) {
        MembershipFeePayment payment = new MembershipFeePayment();
        payment.setId(nextId++);
        payment.setPositionId(position.getId());
        payment.setMovementId(movement.getId());
        payment.setAmount(new BigDecimal(amount).setScale(4));
        payments.add(payment);
        return payment;
    }

    private static PlanRequest planRequest(List<RateRequest> rates) {
        return new PlanRequest(2027, "Quota associativa 2027", null, LocalDate.of(2027, 3, 31), 140L, rates, null);
    }

    private static List<RateRequest> defaultRates() {
        return List.of(new RateRequest(null, "Ordinaria", new BigDecimal("30"), true));
    }

    private static MovementDTO movementDto(Long id, BigDecimal amount) {
        return new MovementDTO(
            id, 2027, 10L, "Cassa", 140L, "Quote associative", null, null, FinancialDirection.INCOME, FinancialMovementNature.ORDINARY,
            TODAY, null, amount, "EUR", "Quota", "Anna Bianchi", null, null, null, false, null, null, 0, 0
        );
    }

    private static AccountingYear year(int value) {
        AccountingYear year = new AccountingYear();
        year.setId(20L + value);
        year.setYear(value);
        return year;
    }

    private static FinancialCategory category(Long id, FinancialCategoryDirection direction) {
        FinancialCategory category = new FinancialCategory();
        category.setId(id);
        category.setName("Quote associative");
        category.setDirection(direction);
        category.setActive(true);
        return category;
    }

    private static FinancialAccount account(Long id, String name) {
        FinancialAccount account = new FinancialAccount();
        account.setId(id);
        account.setName(name);
        return account;
    }

    private static Users user(Long id, String name, String lastName, String keycloakId) {
        Users user = new Users();
        user.setId(id);
        user.setName(name);
        user.setLastName(lastName);
        user.setKeycloakId(keycloakId);
        user.setActive(true);
        user.setDeleted(false);
        return user;
    }

    private <T extends com.fundaro.zodiac.taurus.domain.inventory.AuditedEntity> T store(List<T> list, T entity) {
        if (entity.getId() == null) entity.setId(nextId++);
        if (!list.contains(entity)) list.add(entity);
        return entity;
    }

    private <T extends com.fundaro.zodiac.taurus.domain.inventory.AuditedEntity> List<T> storeAll(List<T> list, Iterable<T> entities) {
        List<T> saved = new ArrayList<>();
        entities.forEach(entity -> saved.add(store(list, entity)));
        return saved;
    }

    private static <T extends com.fundaro.zodiac.taurus.domain.inventory.AuditedEntity> java.util.stream.Stream<T> active(List<T> list) {
        return active(list.stream());
    }

    private static <T extends com.fundaro.zodiac.taurus.domain.inventory.AuditedEntity> java.util.stream.Stream<T> active(java.util.stream.Stream<T> stream) {
        return stream.filter(entity -> !entity.isDeleted());
    }

    private static <T extends com.fundaro.zodiac.taurus.domain.inventory.AuditedEntity> List<T> byIds(List<T> list, Object ids) {
        Set<Object> wanted = new HashSet<>(toCollection(ids));
        return list.stream().filter(entity -> wanted.contains(entity.getId())).toList();
    }

    @SuppressWarnings("unchecked")
    private static <T> Collection<T> toCollection(Object value) {
        if (value instanceof Collection<?> collection) return (Collection<T>) collection;
        List<T> list = new ArrayList<>();
        ((Iterable<T>) value).forEach(list::add);
        return list;
    }

    private static JwtAuthenticationToken authentication() {
        Instant now = Instant.now();
        Jwt jwt = Jwt.withTokenValue("token").header("alg", "none").subject("user-1").claim("tenant", "tenant-a")
            .claim("given_name", "Mario").claim("family_name", "Rossi")
            .issuedAt(now).expiresAt(now.plusSeconds(300)).build();
        return new JwtAuthenticationToken(jwt);
    }
}
