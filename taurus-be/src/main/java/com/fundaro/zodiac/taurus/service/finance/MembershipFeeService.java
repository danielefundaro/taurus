package com.fundaro.zodiac.taurus.service.finance;

import com.fundaro.zodiac.taurus.domain.Users;
import com.fundaro.zodiac.taurus.domain.enumeration.RoleEnum;
import com.fundaro.zodiac.taurus.domain.finance.FinancialCategory;
import com.fundaro.zodiac.taurus.domain.finance.FinancialCategoryDirection;
import com.fundaro.zodiac.taurus.domain.finance.FinancialDirection;
import com.fundaro.zodiac.taurus.domain.finance.FinancialMovement;
import com.fundaro.zodiac.taurus.domain.finance.FinancialMovementNature;
import com.fundaro.zodiac.taurus.domain.finance.MembershipFeePayment;
import com.fundaro.zodiac.taurus.domain.finance.MembershipFeePlan;
import com.fundaro.zodiac.taurus.domain.finance.MembershipFeePosition;
import com.fundaro.zodiac.taurus.domain.finance.MembershipFeeRate;
import com.fundaro.zodiac.taurus.repository.UsersRepository;
import com.fundaro.zodiac.taurus.repository.finance.EventPayoutSettlementRepository;
import com.fundaro.zodiac.taurus.repository.finance.FinancialCategoryRepository;
import com.fundaro.zodiac.taurus.repository.finance.FinancialMovementRepository;
import com.fundaro.zodiac.taurus.repository.finance.MembershipFeePaymentRepository;
import com.fundaro.zodiac.taurus.repository.finance.MembershipFeePlanRepository;
import com.fundaro.zodiac.taurus.repository.finance.MembershipFeePositionRepository;
import com.fundaro.zodiac.taurus.repository.finance.MembershipFeeRateRepository;
import com.fundaro.zodiac.taurus.security.SecurityUtils;
import com.fundaro.zodiac.taurus.service.TenantTimeZoneService;
import com.fundaro.zodiac.taurus.service.dto.finance.FinanceDtos.MovementDTO;
import com.fundaro.zodiac.taurus.service.dto.finance.FinanceDtos.MovementRequest;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.AllocationRequest;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.ApplyRateRequest;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.ApplyRateResultDTO;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.CandidateDTO;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.GenerateResultDTO;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.LinkRequest;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.MemberOptionDTO;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.OwnPositionDTO;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.PaymentAllocationDTO;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.PaymentDTO;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.PaymentLinkDTO;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.PaymentRequest;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.PlanDTO;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.PlanRequest;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.PlanTotalsDTO;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.PositionCreateRequest;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.PositionDTO;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.PositionPageDTO;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.PositionUpdateRequest;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.RateDTO;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.RateRequest;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.ReminderRequest;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.ReminderResultDTO;
import com.fundaro.zodiac.taurus.service.finance.MembershipFeeCalculator.Result;
import com.fundaro.zodiac.taurus.service.finance.MembershipFeeCalculator.Status;
import com.fundaro.zodiac.taurus.service.impl.FinanceService;
import com.fundaro.zodiac.taurus.service.impl.NotificationOutboxPublisher;
import com.fundaro.zodiac.taurus.service.notification.NotificationAudience;
import com.fundaro.zodiac.taurus.service.notification.NotificationCommand;
import com.fundaro.zodiac.taurus.service.notification.NotificationEventKey;
import com.fundaro.zodiac.taurus.domain.notification.NotificationSeverity;
import com.fundaro.zodiac.taurus.domain.notification.NotificationSource;
import com.fundaro.zodiac.taurus.web.rest.errors.RequestAlertException;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The annual membership fees (docs/membership-fees-spec.md): one plan per accounting year with its rates and due date,
 * the position of each member and the payments, which are ordinary income movements of the finance linked to one or
 * more positions. The state of a position is never stored: {@link MembershipFeeCalculator} derives it from the amount
 * due and from the active links.
 */
@Service
@Transactional
public class MembershipFeeService {

    private static final Logger LOG = LoggerFactory.getLogger(MembershipFeeService.class);

    private static final String ENTITY = "finance";
    static final String AGGREGATE_TYPE = "MEMBERSHIP_FEE";
    static final String FEES_PATH = "/finance?tab=fees";
    static final String OWN_PATH = "/profile";
    private static final int MAX_PAGE_SIZE = 500;
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final Set<RoleEnum> MANAGEMENT_ROLES = Set.of(
        RoleEnum.ROLE_ADMIN,
        RoleEnum.ROLE_BOARD,
        RoleEnum.ROLE_SUPER_ADMIN,
        RoleEnum.ROLE_TREASURER
    );

    private final MembershipFeePlanRepository planRepository;
    private final MembershipFeeRateRepository rateRepository;
    private final MembershipFeePositionRepository positionRepository;
    private final MembershipFeePaymentRepository paymentRepository;
    private final FinancialCategoryRepository categoryRepository;
    private final FinancialMovementRepository movementRepository;
    private final EventPayoutSettlementRepository settlementRepository;
    private final UsersRepository userRepository;
    private final FinanceService financeService;
    private final TenantTimeZoneService timeZoneService;
    private NotificationOutboxPublisher notificationPublisher;
    private MeterRegistry meterRegistry;

    public MembershipFeeService(
        MembershipFeePlanRepository planRepository,
        MembershipFeeRateRepository rateRepository,
        MembershipFeePositionRepository positionRepository,
        MembershipFeePaymentRepository paymentRepository,
        FinancialCategoryRepository categoryRepository,
        FinancialMovementRepository movementRepository,
        EventPayoutSettlementRepository settlementRepository,
        UsersRepository userRepository,
        FinanceService financeService,
        TenantTimeZoneService timeZoneService
    ) {
        this.planRepository = planRepository;
        this.rateRepository = rateRepository;
        this.positionRepository = positionRepository;
        this.paymentRepository = paymentRepository;
        this.categoryRepository = categoryRepository;
        this.movementRepository = movementRepository;
        this.settlementRepository = settlementRepository;
        this.userRepository = userRepository;
        this.financeService = financeService;
        this.timeZoneService = timeZoneService;
    }

    @Autowired(required = false)
    void setNotificationPublisher(NotificationOutboxPublisher notificationPublisher) {
        this.notificationPublisher = notificationPublisher;
    }

    @Autowired(required = false)
    void setMeterRegistry(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Plans and rates

    @Transactional(readOnly = true)
    public List<PlanDTO> findPlans(AbstractAuthenticationToken token) {
        tenant(token);
        List<MembershipFeePlan> plans = planRepository.findAllActive();
        if (plans.isEmpty()) return List.of();
        List<Long> planIds = plans.stream().map(MembershipFeePlan::getId).toList();
        Map<Long, List<MembershipFeeRate>> rates = rateRepository.findAllByPlanIdInAndDeletedFalseOrderByDisplayOrderAscIdAsc(planIds)
            .stream()
            .collect(Collectors.groupingBy(MembershipFeeRate::getPlanId, LinkedHashMap::new, Collectors.toList()));
        Map<Long, List<MembershipFeePosition>> positions = positionRepository.findAllByPlanIdInAndDeletedFalse(planIds)
            .stream()
            .collect(Collectors.groupingBy(MembershipFeePosition::getPlanId));
        Map<Long, BigDecimal> paid = paidByPosition(positions.values().stream().flatMap(List::stream).toList());
        LocalDate today = today();
        return plans.stream()
            .map(plan -> toPlanDto(plan, rates.getOrDefault(plan.getId(), List.of()), positions.getOrDefault(plan.getId(), List.of()), paid, today))
            .toList();
    }

    public PlanDTO createPlan(PlanRequest request, AbstractAuthenticationToken token) {
        tenant(token);
        String actor = actor(token);
        requirePlanFields(request);
        List<RateRequest> rates = requireRates(request.rates(), null);
        FinancialCategory category = requireCategory(request.categoryId());
        var year = financeService.ensureAccountingYear(request.year(), actor);
        if (planRepository.existsByAccountingYear_IdAndDeletedFalse(year.getId())) throw yearExists();

        MembershipFeePlan plan = new MembershipFeePlan();
        plan.initializeAudit(actor);
        plan.setAccountingYear(year);
        applyPlan(plan, request, category);
        planRepository.saveAndFlush(plan);
        int order = 0;
        List<MembershipFeeRate> saved = new ArrayList<>();
        for (RateRequest rate : rates) {
            MembershipFeeRate entity = new MembershipFeeRate();
            entity.initializeAudit(actor);
            entity.setPlanId(plan.getId());
            copyRate(entity, rate, order++);
            saved.add(entity);
        }
        rateRepository.saveAll(saved);
        LOG.info("membership-fee: creato il piano {} per l'esercizio {}", plan.getId(), year.getYear());
        notifyManagement(
            "PLAN_CREATED",
            plan.getId(),
            "Economia: piano delle quote aggiornato",
            "“" + displayName(token) + "” ha creato il piano “" + plan.getName() + "”.",
            token
        );
        return planDto(plan);
    }

    public PlanDTO updatePlan(long id, PlanRequest request, AbstractAuthenticationToken token) {
        tenant(token);
        String actor = actor(token);
        MembershipFeePlan plan = requiredPlan(id);
        if (request.version() != null && request.version() != plan.getEntityVersion()) {
            throw error(
                HttpStatus.CONFLICT,
                "Il piano è stato modificato da un altro utente: ricaricalo prima di salvare",
                "finance.feePlan.versionConflict"
            );
        }
        requirePlanFields(request);
        List<MembershipFeeRate> current = rateRepository.findAllByPlanIdAndDeletedFalseOrderByDisplayOrderAscIdAsc(plan.getId());
        Map<Long, MembershipFeeRate> currentById = current.stream()
            .collect(Collectors.toMap(MembershipFeeRate::getId, Function.identity()));
        List<RateRequest> rates = requireRates(request.rates(), currentById.keySet());
        FinancialCategory category = requireCategory(request.categoryId());
        var year = financeService.ensureAccountingYear(request.year(), actor);
        if (planRepository.existsByAccountingYear_IdAndIdNotAndDeletedFalse(year.getId(), plan.getId())) throw yearExists();

        Set<Long> kept = rates.stream().map(RateRequest::id).filter(Objects::nonNull).collect(Collectors.toSet());
        List<MembershipFeeRate> removed = current.stream().filter(rate -> !kept.contains(rate.getId())).toList();
        for (MembershipFeeRate rate : removed) {
            if (positionRepository.existsByRateIdAndDeletedFalse(rate.getId())) {
                throw error(
                    HttpStatus.CONFLICT,
                    "La tariffa è usata da alcune posizioni: puoi rinominarla, ma non eliminarla",
                    "finance.feeRate.inUse"
                );
            }
        }
        // Two steps: the partial unique indexes on the default rate and on the names would refuse an intermediate state.
        removed.forEach(rate -> {
            rate.setDeleted(true);
            rate.touchAudit(actor);
        });
        current.stream().filter(rate -> kept.contains(rate.getId())).forEach(rate -> rate.setDefaultRate(false));
        rateRepository.saveAllAndFlush(current);

        int order = 0;
        List<MembershipFeeRate> saved = new ArrayList<>();
        for (RateRequest rateRequest : rates) {
            MembershipFeeRate entity = rateRequest.id() == null ? new MembershipFeeRate() : currentById.get(rateRequest.id());
            if (entity.getId() == null) {
                entity.initializeAudit(actor);
                entity.setPlanId(plan.getId());
            } else {
                entity.touchAudit(actor);
            }
            copyRate(entity, rateRequest, order++);
            saved.add(entity);
        }
        try {
            rateRepository.saveAllAndFlush(saved);
        } catch (DataIntegrityViolationException exception) {
            throw error(HttpStatus.CONFLICT, "Esiste già una tariffa con questo nome", "finance.feeRate.nameExists");
        }

        plan.setAccountingYear(year);
        applyPlan(plan, request, category);
        plan.touchAudit(actor);
        planRepository.save(plan);
        LOG.info("membership-fee: aggiornato il piano {}", plan.getId());
        notifyManagement(
            "PLAN_UPDATED",
            plan.getId(),
            "Economia: piano delle quote aggiornato",
            "“" + displayName(token) + "” ha aggiornato il piano “" + plan.getName() + "”.",
            token
        );
        return planDto(plan);
    }

    /** Allowed only while no position of the plan has payments: the positions and the rates go with the plan. */
    public void deletePlan(long id, AbstractAuthenticationToken token) {
        tenant(token);
        String actor = actor(token);
        MembershipFeePlan plan = requiredPlan(id);
        List<MembershipFeePosition> positions = positionRepository.findAllByPlanIdAndDeletedFalseOrderByIdAsc(plan.getId());
        List<Long> positionIds = positions.stream().map(MembershipFeePosition::getId).toList();
        if (!positionIds.isEmpty() && paymentRepository.existsByPositionIdInAndDeletedFalse(positionIds)) {
            throw error(HttpStatus.CONFLICT, "Il piano ha posizioni con pagamenti: scollegali prima di eliminarlo", "finance.feePlan.locked");
        }
        positions.forEach(position -> {
            position.setDeleted(true);
            position.touchAudit(actor);
        });
        positionRepository.saveAll(positions);
        List<MembershipFeeRate> rates = rateRepository.findAllByPlanIdAndDeletedFalseOrderByDisplayOrderAscIdAsc(plan.getId());
        rates.forEach(rate -> {
            rate.setDeleted(true);
            rate.touchAudit(actor);
        });
        rateRepository.saveAll(rates);
        plan.setDeleted(true);
        plan.touchAudit(actor);
        planRepository.save(plan);
        LOG.info("membership-fee: eliminato il piano {} con {} posizioni", plan.getId(), positions.size());
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Positions

    /**
     * Creates the positions missing for the members bound to pay: active, not deleted and not only external. It can be
     * repeated, for example for the members who joined later; two concurrent requests stop on the unique index.
     */
    public GenerateResultDTO generatePositions(long planId, AbstractAuthenticationToken token) {
        tenant(token);
        String actor = actor(token);
        MembershipFeePlan plan = requiredPlan(planId);
        MembershipFeeRate defaultRate = rateRepository.findAllByPlanIdAndDeletedFalseOrderByDisplayOrderAscIdAsc(plan.getId())
            .stream()
            .filter(MembershipFeeRate::isDefaultRate)
            .findFirst()
            .orElseThrow(() -> error(HttpStatus.BAD_REQUEST, "Il piano non ha una tariffa predefinita", "finance.feeRate.required"));
        Set<Long> existing = positionRepository.findUserIdsByPlanId(plan.getId());
        List<MembershipFeePosition> created = userRepository.findActiveIdsWithRoleOtherThan(RoleEnum.ROLE_USER_EXTERNAL).stream()
            .filter(userId -> !existing.contains(userId))
            .sorted()
            .map(userId -> newPosition(plan, userId, defaultRate, actor))
            .toList();
        if (created.isEmpty()) return new GenerateResultDTO(0);
        try {
            positionRepository.saveAllAndFlush(created);
        } catch (DataIntegrityViolationException exception) {
            throw positionExists();
        }
        LOG.info("membership-fee: create {} posizioni per il piano {}", created.size(), plan.getId());
        notifyManagement(
            "POSITIONS_GENERATED",
            plan.getId(),
            "Economia: posizioni delle quote generate",
            (created.size() == 1 ? "È stata creata 1 posizione" : "Sono state create " + created.size() + " posizioni")
                + " per “" + plan.getName() + "”.",
            token
        );
        return new GenerateResultDTO(created.size());
    }

    @Transactional(readOnly = true)
    public PositionPageDTO findPositions(
        long planId,
        Status status,
        Boolean overdue,
        Long rateId,
        String text,
        int page,
        int size,
        AbstractAuthenticationToken token
    ) {
        tenant(token);
        MembershipFeePlan plan = requiredPlan(planId);
        String query = trimToNull(text) == null ? null : text.trim().toLowerCase(Locale.ROOT);
        List<PositionDTO> all = positionDtos(plan, positionRepository.findAllByPlanIdAndDeletedFalseOrderByIdAsc(plan.getId()));
        List<PositionDTO> filtered = all.stream()
            .filter(position -> status == null || position.status() == status)
            .filter(position -> overdue == null || position.overdue() == overdue)
            .filter(position -> rateId == null || rateId.equals(position.rateId()))
            .filter(position -> query == null || position.userName().toLowerCase(Locale.ROOT).contains(query))
            .toList();
        int pageSize = Math.clamp(size, 1, MAX_PAGE_SIZE);
        int from = Math.max(page, 0) * pageSize;
        List<PositionDTO> items = from >= filtered.size()
            ? List.of()
            : filtered.subList(from, Math.min(filtered.size(), from + pageSize));
        return new PositionPageDTO(items, filtered.size());
    }

    /** The users without a position in the plan, for the command that adds one. */
    @Transactional(readOnly = true)
    public List<MemberOptionDTO> findAvailableMembers(long planId, AbstractAuthenticationToken token) {
        tenant(token);
        MembershipFeePlan plan = requiredPlan(planId);
        Set<Long> existing = positionRepository.findUserIdsByPlanId(plan.getId());
        return userRepository.findAllNotDeletedWithRoles().stream()
            .filter(user -> !existing.contains(user.getId()))
            .map(user -> new MemberOptionDTO(
                user.getId(),
                userName(user),
                Boolean.TRUE.equals(user.getActive()),
                !user.getRoles().isEmpty() && user.getRoles().stream().allMatch(role -> role == RoleEnum.ROLE_USER_EXTERNAL)
            ))
            .sorted(Comparator.comparing((MemberOptionDTO option) -> option.name().toLowerCase(Locale.ROOT)).thenComparing(MemberOptionDTO::id))
            .toList();
    }

    /** A single member, external and inactive ones included. */
    public PositionDTO addPosition(long planId, PositionCreateRequest request, AbstractAuthenticationToken token) {
        tenant(token);
        String actor = actor(token);
        MembershipFeePlan plan = requiredPlan(planId);
        if (request == null || request.userId() == null) {
            throw error(HttpStatus.NOT_FOUND, "Utente non trovato", "finance.feePosition.userNotFound");
        }
        Users user = userRepository.findByIdAndDeletedFalse(request.userId())
            .orElseThrow(() -> error(HttpStatus.NOT_FOUND, "Utente non trovato", "finance.feePosition.userNotFound"));
        if (positionRepository.existsByPlanIdAndUserIdAndDeletedFalse(plan.getId(), user.getId())) throw positionExists();
        MembershipFeeRate rate = request.rateId() == null ? defaultRate(plan) : planRate(plan, request.rateId());
        MembershipFeePosition position = newPosition(plan, user.getId(), rate, actor);
        try {
            positionRepository.saveAndFlush(position);
        } catch (DataIntegrityViolationException exception) {
            throw positionExists();
        }
        LOG.info("membership-fee: aggiunta la posizione {} al piano {}", position.getId(), plan.getId());
        return positionDtos(plan, List.of(position)).getFirst();
    }

    public PositionDTO updatePosition(long id, PositionUpdateRequest request, AbstractAuthenticationToken token) {
        tenant(token);
        String actor = actor(token);
        MembershipFeePosition position = requiredPosition(id);
        if (request.version() != null && request.version() != position.getEntityVersion()) {
            throw error(
                HttpStatus.CONFLICT,
                "La posizione è stata modificata da un altro utente: ricaricala prima di salvare",
                "finance.feePosition.versionConflict"
            );
        }
        MembershipFeePlan plan = requiredPlan(position.getPlanId());
        MembershipFeeRate rate = request.rateId() == null ? planRate(plan, position.getRateId()) : planRate(plan, request.rateId());
        if (request.amountDue() != null && request.amountDue().signum() < 0) {
            throw error(HttpStatus.BAD_REQUEST, "L'importo dovuto non può essere negativo", "finance.feeRate.invalid");
        }
        BigDecimal amount = request.amountDue() == null ? rate.getAmount() : request.amountDue();
        position.setRateId(rate.getId());
        position.setAmountDue(MembershipFeeCalculator.money(amount));
        position.setAmountOverridden(MembershipFeeCalculator.money(amount).compareTo(MembershipFeeCalculator.money(rate.getAmount())) != 0);
        position.setExempt(request.exempt());
        position.setNotes(trimToNull(request.notes()));
        position.touchAudit(actor);
        positionRepository.saveAndFlush(position);
        LOG.info("membership-fee: aggiornata la posizione {}", position.getId());
        return positionDtos(plan, List.of(position)).getFirst();
    }

    /** Applies the amount of a rate to the chosen positions of the plan, replacing their manual corrections. */
    public ApplyRateResultDTO applyRate(long planId, ApplyRateRequest request, AbstractAuthenticationToken token) {
        tenant(token);
        String actor = actor(token);
        MembershipFeePlan plan = requiredPlan(planId);
        if (request == null || request.rateId() == null) {
            throw error(HttpStatus.BAD_REQUEST, "Scegli la tariffa da applicare", "finance.feeRate.invalid");
        }
        MembershipFeeRate rate = planRate(plan, request.rateId());
        Set<Long> ids = request.positionIds() == null ? Set.of() : new HashSet<>(request.positionIds());
        List<MembershipFeePosition> positions = positionRepository.findAllByIdInAndDeletedFalse(ids).stream()
            .filter(position -> position.getPlanId().equals(plan.getId()))
            .toList();
        positions.forEach(position -> {
            position.setRateId(rate.getId());
            position.setAmountDue(MembershipFeeCalculator.money(rate.getAmount()));
            position.setAmountOverridden(false);
            position.touchAudit(actor);
        });
        positionRepository.saveAll(positions);
        LOG.info("membership-fee: applicata la tariffa {} a {} posizioni del piano {}", rate.getId(), positions.size(), plan.getId());
        return new ApplyRateResultDTO(positions.size());
    }

    public void deletePosition(long id, AbstractAuthenticationToken token) {
        tenant(token);
        String actor = actor(token);
        MembershipFeePosition position = requiredPosition(id);
        if (paymentRepository.existsByPositionIdAndDeletedFalse(position.getId())) {
            throw error(
                HttpStatus.CONFLICT,
                "La posizione ha pagamenti: scollegali prima di eliminarla",
                "finance.feePosition.locked"
            );
        }
        position.setDeleted(true);
        position.touchAudit(actor);
        positionRepository.save(position);
        LOG.info("membership-fee: eliminata la posizione {}", position.getId());
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Payments

    /**
     * Registers one ordinary income movement and splits it over the positions. The request key makes a repetition
     * return the movement already created with its links, without new writes.
     */
    public PaymentDTO registerPayment(PaymentRequest request, AbstractAuthenticationToken token) {
        tenant(token);
        String actor = actor(token);
        if (request == null) throw invalidPayment("La richiesta di pagamento è vuota");
        if (request.requestKey() != null) {
            FinancialMovement replayed = movementRepository.findByRequestKeyAndDeletedFalse(request.requestKey()).orElse(null);
            if (replayed != null) {
                List<MembershipFeePayment> links = paymentRepository.findAllByMovementIdAndDeletedFalse(replayed.getId());
                if (!links.isEmpty()) {
                    count("replayed");
                    return paymentDto(replayed, links);
                }
            }
        }
        if (request.accountId() == null || request.bookingDate() == null) {
            throw invalidPayment("Conto e data del pagamento sono obbligatori");
        }
        Map<Long, BigDecimal> amounts = allocations(request.allocations());
        List<MembershipFeePosition> positions = requiredPositions(amounts.keySet());
        MembershipFeePlan plan = singlePlan(positions);
        Map<Long, Users> users = usersById(positions.stream().map(MembershipFeePosition::getUserId).toList());
        Users first = users.get(positions.getFirst().getUserId());
        String firstName = first == null ? null : userName(first);
        BigDecimal total = amounts.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        String description = Objects.requireNonNullElse(
            trimToNull(request.description()),
            plan.getName() + (firstName == null ? "" : " · " + firstName)
        );
        MovementDTO movement = financeService.createLinkedMovement(
            new MovementRequest(
                request.accountId(),
                plan.getCategory().getId(),
                null,
                FinancialDirection.INCOME,
                request.bookingDate(),
                null,
                total,
                description,
                firstName,
                trimToNull(request.documentReference()),
                null,
                request.requestKey(),
                null
            ),
            actor
        );
        List<MembershipFeePayment> links = link(movement.id(), positions, amounts, actor);
        LOG.info("membership-fee: registrato il pagamento {} su {} posizioni del piano {}", movement.id(), links.size(), plan.getId());
        count("registered");
        notifyPayment(plan, positions, users, total, token);
        return paymentDto(requiredMovement(movement.id()), links);
    }

    /**
     * Links an income movement already registered. Repeating the same split returns the existing links; a different
     * split of a linked movement, or a movement that settles the shares of the participants, is refused.
     */
    public PaymentDTO linkMovement(LinkRequest request, AbstractAuthenticationToken token) {
        tenant(token);
        String actor = actor(token);
        if (request == null || request.movementId() == null) throw invalidPayment("Scegli il movimento da collegare");
        FinancialMovement movement = paymentRepository.findMovementForUpdate(request.movementId())
            .orElseThrow(() -> error(HttpStatus.NOT_FOUND, "Movimento non trovato", "finance.movement.notFound"));
        if (movement.getDirection() != FinancialDirection.INCOME || movement.getNature() != FinancialMovementNature.ORDINARY) {
            throw error(
                HttpStatus.UNPROCESSABLE_CONTENT,
                "Si collegano soltanto entrate ordinarie",
                "finance.feePayment.directionInvalid"
            );
        }
        Map<Long, BigDecimal> amounts = allocations(request.allocations());
        List<MembershipFeePayment> existing = paymentRepository.findAllByMovementIdAndDeletedFalse(movement.getId());
        if (!existing.isEmpty()) {
            if (sameSplit(existing, amounts)) {
                count("replayed");
                return paymentDto(movement, existing);
            }
            throw paymentExists();
        }
        if (!settlementRepository.findAllByMovementIdAndDeletedFalse(movement.getId()).isEmpty()) throw paymentExists();
        BigDecimal total = amounts.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        if (total.compareTo(movement.getAmount()) != 0) {
            throw error(
                HttpStatus.UNPROCESSABLE_CONTENT,
                "La somma degli importi deve essere uguale all'importo del movimento",
                "finance.feePayment.amountMismatch"
            );
        }
        List<MembershipFeePosition> positions = requiredPositions(amounts.keySet());
        MembershipFeePlan plan = singlePlan(positions);
        List<MembershipFeePayment> links = link(movement.getId(), positions, amounts, actor);
        LOG.info("membership-fee: collegato il movimento {} a {} posizioni del piano {}", movement.getId(), links.size(), plan.getId());
        count("linked");
        notifyPayment(plan, positions, usersById(positions.stream().map(MembershipFeePosition::getUserId).toList()), total, token);
        return paymentDto(movement, links);
    }

    /** Removes every link of the movement, which stays in the finance as an ordinary income. */
    public void unlinkMovement(long movementId, AbstractAuthenticationToken token) {
        tenant(token);
        String actor = actor(token);
        List<MembershipFeePayment> links = paymentRepository.findAllByMovementIdAndDeletedFalse(movementId);
        if (links.isEmpty()) return;
        links.forEach(link -> {
            link.setDeleted(true);
            link.touchAudit(actor);
        });
        paymentRepository.saveAll(links);
        LOG.info("membership-fee: scollegato il movimento {} da {} posizioni", movementId, links.size());
    }

    /** The links of a movement, for its detail in the finance; empty when the movement pays no fee. */
    @Transactional(readOnly = true)
    public List<PaymentDTO> findMovementPayment(long movementId, AbstractAuthenticationToken token) {
        tenant(token);
        List<MembershipFeePayment> links = paymentRepository.findAllByMovementIdAndDeletedFalse(movementId);
        if (links.isEmpty()) return List.of();
        return List.of(paymentDto(requiredMovement(movementId), links));
    }

    /** Ordinary income of the period not linked to fees nor to the shares of the participants. */
    @Transactional(readOnly = true)
    public List<CandidateDTO> findCandidates(LocalDate from, LocalDate to, BigDecimal amount, String text, AbstractAuthenticationToken token) {
        tenant(token);
        LocalDate end = to == null ? today() : to;
        LocalDate start = from == null ? end.withDayOfYear(1) : from;
        if (start.isAfter(end)) {
            throw error(HttpStatus.BAD_REQUEST, "La data iniziale deve precedere la data finale", "finance.report.invalidPeriod");
        }
        String query = trimToNull(text) == null ? null : text.trim().toLowerCase(Locale.ROOT);
        return paymentRepository.findLinkCandidates(FinancialDirection.INCOME, FinancialMovementNature.ORDINARY, start, end).stream()
            .filter(movement -> amount == null || movement.getAmount().compareTo(amount) == 0)
            .filter(movement -> query == null || contains(movement.getCounterparty(), query) || contains(movement.getDescription(), query))
            .limit(100)
            .map(movement -> new CandidateDTO(
                movement.getId(),
                movement.getBookingDate(),
                movement.getAccount().getName(),
                movement.getCategory() == null ? null : movement.getCategory().getName(),
                MembershipFeeCalculator.money(movement.getAmount()),
                movement.getDescription(),
                movement.getCounterparty()
            ))
            .toList();
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Reminders and own positions

    /**
     * Reminds the members of the open positions of the plan, or of the chosen ones among them. The key of each reminder
     * is per plan, member and day: repeated in the same day it creates no duplicate.
     */
    public ReminderResultDTO sendReminders(long planId, ReminderRequest request, AbstractAuthenticationToken token) {
        tenant(token);
        MembershipFeePlan plan = requiredPlan(planId);
        Set<Long> chosen = request == null || request.positionIds() == null || request.positionIds().isEmpty()
            ? null
            : new HashSet<>(request.positionIds());
        LocalDate today = today();
        List<MembershipFeePosition> positions = positionRepository.findAllByPlanIdAndDeletedFalseOrderByIdAsc(plan.getId()).stream()
            .filter(position -> chosen == null || chosen.contains(position.getId()))
            .toList();
        Map<Long, BigDecimal> paid = paidByPosition(positions);
        Map<Long, Users> users = usersById(positions.stream().map(MembershipFeePosition::getUserId).toList());
        int year = plan.getAccountingYear().getYear();
        boolean expired = today.isAfter(plan.getDueDate());
        String message = expired
            ? "La quota " + year + " è scaduta il " + plan.getDueDate().format(DATE) + "."
            : "La quota " + year + " scade il " + plan.getDueDate().format(DATE) + ".";
        int sent = 0;
        for (MembershipFeePosition position : positions) {
            Result result = evaluate(position, plan, paid, today);
            if (result.status() != Status.UNPAID && result.status() != Status.PARTIALLY_PAID) continue;
            Users user = users.get(position.getUserId());
            if (user == null || trimToNull(user.getKeycloakId()) == null || Boolean.TRUE.equals(user.getDeleted())) continue;
            if (notificationPublisher == null) continue;
            boolean queued = notificationPublisher.enqueue(new NotificationCommand(
                NotificationEventKey.deterministic("finance", "membership_fee", "reminder", plan.getId(), position.getUserId(), today),
                NotificationSource.FINANCE,
                AGGREGATE_TYPE,
                plan.getId().toString(),
                "REMINDER",
                "Quote: quota da versare",
                message,
                expired ? NotificationSeverity.WARNING : NotificationSeverity.INFO,
                OWN_PATH,
                actor(token),
                displayName(token),
                Set.of(NotificationAudience.user(user.getKeycloakId())),
                null
            ));
            if (queued) sent++;
        }
        if (meterRegistry != null && sent > 0) meterRegistry.counter("taurus.membership_fees.reminders").increment(sent);
        LOG.info("membership-fee: inviati {} promemoria per il piano {}", sent, plan.getId());
        if (sent > 0) {
            notifyManagement(
                "REMINDERS_SENT",
                plan.getId(),
                "Economia: promemoria delle quote inviati",
                sent == 1 ? "Promemoria inviato a 1 socio." : "Promemoria inviato a " + sent + " soci.",
                token
            );
        }
        return new ReminderResultDTO(sent);
    }

    /** The positions of the authenticated user, without accounts and notes. */
    @Transactional(readOnly = true)
    public List<OwnPositionDTO> findOwnPositions(AbstractAuthenticationToken token) {
        tenant(token);
        String subject = actor(token);
        Users user = userRepository.findByKeycloakIdAndDeletedFalse(subject).orElse(null);
        if (user == null) return List.of();
        List<MembershipFeePosition> positions = positionRepository.findAllByUserIdAndDeletedFalse(user.getId());
        if (positions.isEmpty()) return List.of();
        Map<Long, MembershipFeePlan> plans = planRepository.findAllActiveByIdIn(
            positions.stream().map(MembershipFeePosition::getPlanId).collect(Collectors.toSet())
        ).stream().collect(Collectors.toMap(MembershipFeePlan::getId, Function.identity()));
        Map<Long, MembershipFeeRate> rates = rateRepository.findAllById(
            positions.stream().map(MembershipFeePosition::getRateId).collect(Collectors.toSet())
        ).stream().collect(Collectors.toMap(MembershipFeeRate::getId, Function.identity()));
        List<MembershipFeePayment> links = paymentRepository.findAllByPositionIdInAndDeletedFalse(
            positions.stream().map(MembershipFeePosition::getId).toList()
        );
        Map<Long, FinancialMovement> movements = movementsById(links.stream().map(MembershipFeePayment::getMovementId).collect(Collectors.toSet()));
        Map<Long, BigDecimal> paid = sum(links);
        LocalDate today = today();
        return positions.stream()
            .filter(position -> plans.containsKey(position.getPlanId()))
            .map(position -> {
                MembershipFeePlan plan = plans.get(position.getPlanId());
                Result result = evaluate(position, plan, paid, today);
                List<LocalDate> dates = links.stream()
                    .filter(link -> link.getPositionId().equals(position.getId()))
                    .map(link -> movements.get(link.getMovementId()))
                    .filter(Objects::nonNull)
                    .map(FinancialMovement::getBookingDate)
                    .sorted()
                    .toList();
                MembershipFeeRate rate = rates.get(position.getRateId());
                return new OwnPositionDTO(
                    plan.getId(),
                    plan.getAccountingYear().getYear(),
                    plan.getName(),
                    plan.getDueDate(),
                    rate == null ? null : rate.getName(),
                    result.due(),
                    result.paid(),
                    result.remaining(),
                    result.status(),
                    result.overdue(),
                    dates
                );
            })
            .sorted(Comparator.comparingInt(OwnPositionDTO::year).reversed())
            .toList();
    }

    /** The plan and its positions, for the report. */
    @Transactional(readOnly = true)
    public ReportData reportData(long planId, AbstractAuthenticationToken token) {
        tenant(token);
        MembershipFeePlan plan = requiredPlan(planId);
        List<PositionDTO> positions = positionDtos(plan, positionRepository.findAllByPlanIdAndDeletedFalseOrderByIdAsc(plan.getId()));
        return new ReportData(planDto(plan), positions);
    }

    public record ReportData(PlanDTO plan, List<PositionDTO> positions) {
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Helpers

    private void requirePlanFields(PlanRequest request) {
        if (request == null
            || request.year() == null
            || request.year() < 1900
            || request.year() > 9999
            || trimToNull(request.name()) == null
            || request.dueDate() == null
            || request.categoryId() == null) {
            throw error(HttpStatus.BAD_REQUEST, "Nome, esercizio, scadenza e categoria del piano sono obbligatori", "finance.feePlan.invalid");
        }
    }

    /** At least one rate, exactly one default, valid names and amounts, unique names, ids of the plan's rates. */
    private List<RateRequest> requireRates(List<RateRequest> rates, Set<Long> currentIds) {
        if (rates == null || rates.isEmpty() || rates.stream().noneMatch(RateRequest::defaultRate)) {
            throw error(HttpStatus.BAD_REQUEST, "Il piano deve avere almeno una tariffa e una tariffa predefinita", "finance.feeRate.required");
        }
        if (rates.stream().filter(RateRequest::defaultRate).count() > 1) {
            throw error(HttpStatus.BAD_REQUEST, "Il piano può avere una sola tariffa predefinita", "finance.feeRate.invalid");
        }
        Set<String> names = new HashSet<>();
        Set<Long> ids = new HashSet<>();
        for (RateRequest rate : rates) {
            if (rate == null || trimToNull(rate.name()) == null || rate.amount() == null || rate.amount().signum() < 0) {
                throw error(HttpStatus.BAD_REQUEST, "Ogni tariffa ha un nome e un importo non negativo", "finance.feeRate.invalid");
            }
            if (rate.id() != null && (currentIds == null || !currentIds.contains(rate.id()) || !ids.add(rate.id()))) {
                throw error(HttpStatus.BAD_REQUEST, "La tariffa non appartiene al piano", "finance.feeRate.invalid");
            }
            if (!names.add(rate.name().trim().toLowerCase(Locale.ROOT))) {
                throw error(HttpStatus.CONFLICT, "Esiste già una tariffa con questo nome", "finance.feeRate.nameExists");
            }
        }
        return rates;
    }

    private FinancialCategory requireCategory(Long id) {
        FinancialCategory category = categoryRepository.findByIdAndDeletedFalse(id)
            .orElseThrow(() -> error(HttpStatus.NOT_FOUND, "Categoria non trovata", "finance.category.notFound"));
        if (!category.isActive()) throw error(HttpStatus.CONFLICT, "La categoria è archiviata", "finance.category.archived");
        if (category.getDirection() == FinancialCategoryDirection.EXPENSE) {
            throw error(
                HttpStatus.UNPROCESSABLE_CONTENT,
                "La categoria delle quote deve ammettere le entrate",
                "finance.feePlan.categoryDirection"
            );
        }
        return category;
    }

    private static void applyPlan(MembershipFeePlan plan, PlanRequest request, FinancialCategory category) {
        plan.setName(request.name().trim());
        plan.setDescription(trimToNull(request.description()));
        plan.setDueDate(request.dueDate());
        plan.setCategory(category);
        plan.setCurrency("EUR");
    }

    private static void copyRate(MembershipFeeRate entity, RateRequest request, int order) {
        entity.setName(request.name().trim());
        entity.setAmount(MembershipFeeCalculator.money(request.amount()));
        entity.setDefaultRate(request.defaultRate());
        entity.setDisplayOrder(order);
    }

    private static MembershipFeePosition newPosition(MembershipFeePlan plan, Long userId, MembershipFeeRate rate, String actor) {
        MembershipFeePosition position = new MembershipFeePosition();
        position.initializeAudit(actor);
        position.setPlanId(plan.getId());
        position.setUserId(userId);
        position.setRateId(rate.getId());
        position.setAmountDue(MembershipFeeCalculator.money(rate.getAmount()));
        position.setAmountOverridden(false);
        position.setExempt(false);
        return position;
    }

    private MembershipFeeRate defaultRate(MembershipFeePlan plan) {
        return rateRepository.findAllByPlanIdAndDeletedFalseOrderByDisplayOrderAscIdAsc(plan.getId()).stream()
            .filter(MembershipFeeRate::isDefaultRate)
            .findFirst()
            .orElseThrow(() -> error(HttpStatus.BAD_REQUEST, "Il piano non ha una tariffa predefinita", "finance.feeRate.required"));
    }

    private MembershipFeeRate planRate(MembershipFeePlan plan, Long rateId) {
        return rateRepository.findById(rateId)
            .filter(rate -> !rate.isDeleted() && rate.getPlanId().equals(plan.getId()))
            .orElseThrow(() -> error(HttpStatus.BAD_REQUEST, "La tariffa non appartiene al piano", "finance.feeRate.invalid"));
    }

    /** The allocations merged by position, each one positive and with at most two decimals. */
    private static Map<Long, BigDecimal> allocations(List<AllocationRequest> requested) {
        if (requested == null || requested.isEmpty()) throw invalidPayment("Indica almeno una posizione");
        Map<Long, BigDecimal> amounts = new LinkedHashMap<>();
        for (AllocationRequest allocation : requested) {
            if (allocation == null || allocation.positionId() == null || allocation.amount() == null || allocation.amount().signum() <= 0) {
                throw invalidPayment("Ogni posizione ha un importo maggiore di zero");
            }
            amounts.merge(allocation.positionId(), allocation.amount().setScale(2, RoundingMode.HALF_UP), BigDecimal::add);
        }
        return amounts;
    }

    private List<MembershipFeePosition> requiredPositions(Collection<Long> ids) {
        Map<Long, MembershipFeePosition> found = positionRepository.findAllByIdInAndDeletedFalse(ids).stream()
            .collect(Collectors.toMap(MembershipFeePosition::getId, Function.identity()));
        List<MembershipFeePosition> positions = new ArrayList<>();
        for (Long id : ids) {
            MembershipFeePosition position = found.get(id);
            if (position == null) throw error(HttpStatus.NOT_FOUND, "Posizione non trovata", "finance.feePosition.notFound");
            positions.add(position);
        }
        return positions;
    }

    private MembershipFeePlan singlePlan(List<MembershipFeePosition> positions) {
        Set<Long> planIds = positions.stream().map(MembershipFeePosition::getPlanId).collect(Collectors.toSet());
        if (planIds.size() != 1) throw invalidPayment("Le posizioni di un pagamento appartengono allo stesso piano");
        return requiredPlan(planIds.iterator().next());
    }

    private List<MembershipFeePayment> link(Long movementId, List<MembershipFeePosition> positions, Map<Long, BigDecimal> amounts, String actor) {
        List<MembershipFeePayment> links = new ArrayList<>();
        for (MembershipFeePosition position : positions) {
            MembershipFeePayment payment = new MembershipFeePayment();
            payment.initializeAudit(actor);
            payment.setPositionId(position.getId());
            payment.setMovementId(movementId);
            payment.setAmount(MembershipFeeCalculator.money(amounts.get(position.getId())));
            links.add(payment);
        }
        try {
            return paymentRepository.saveAllAndFlush(links);
        } catch (DataIntegrityViolationException exception) {
            throw paymentExists();
        }
    }

    private static boolean sameSplit(List<MembershipFeePayment> existing, Map<Long, BigDecimal> requested) {
        if (existing.size() != requested.size()) return false;
        for (MembershipFeePayment payment : existing) {
            BigDecimal amount = requested.get(payment.getPositionId());
            if (amount == null || amount.compareTo(payment.getAmount()) != 0) return false;
        }
        return true;
    }

    private void notifyPayment(
        MembershipFeePlan plan,
        List<MembershipFeePosition> positions,
        Map<Long, Users> users,
        BigDecimal total,
        AbstractAuthenticationToken token
    ) {
        notifyManagement(
            "PAYMENT_RECORDED",
            plan.getId(),
            "Economia: quota registrata",
            "“" + displayName(token) + "” ha registrato un pagamento di " + formatMoney(total) + " per "
                + (positions.size() == 1 ? "1 posizione" : positions.size() + " posizioni") + ".",
            token
        );
        if (notificationPublisher == null) return;
        Set<String> members = new LinkedHashSet<>();
        for (MembershipFeePosition position : positions) {
            Users user = users.get(position.getUserId());
            if (user != null && trimToNull(user.getKeycloakId()) != null && !Boolean.TRUE.equals(user.getDeleted())) {
                members.add(user.getKeycloakId());
            }
        }
        for (String member : members) {
            notificationPublisher.enqueue(new NotificationCommand(
                NotificationEventKey.random("finance", "membership_fee", "payment_member"),
                NotificationSource.FINANCE,
                AGGREGATE_TYPE,
                plan.getId().toString(),
                "PAYMENT_MEMBER",
                "Quote: pagamento registrato",
                "È stato registrato un pagamento per la quota " + plan.getAccountingYear().getYear() + ".",
                NotificationSeverity.INFO,
                OWN_PATH,
                actor(token),
                displayName(token),
                Set.of(NotificationAudience.user(member)),
                null
            ));
        }
    }

    /** The notice of an exported report, published by {@link MembershipFeeReportService}. */
    void notifyReportExported(PlanDTO plan, String format, AbstractAuthenticationToken token) {
        notifyManagement(
            "REPORT_EXPORTED",
            plan.id(),
            "Economia: quote esportate",
            "“" + displayName(token) + "” ha esportato le posizioni di “" + plan.name() + "” in " + format.toUpperCase(Locale.ROOT) + ".",
            token
        );
    }

    /** The display name of the user, for the header of the report. */
    static String requester(AbstractAuthenticationToken token) {
        return displayName(token);
    }

    ZoneId zoneId() {
        return timeZoneService.currentZoneId();
    }

    private void notifyManagement(String operation, Long aggregateId, String title, String message, AbstractAuthenticationToken token) {
        if (notificationPublisher == null) return;
        notificationPublisher.enqueue(new NotificationCommand(
            NotificationEventKey.random("finance", "membership_fee", operation.toLowerCase(Locale.ROOT)),
            NotificationSource.FINANCE,
            AGGREGATE_TYPE,
            aggregateId == null ? null : aggregateId.toString(),
            operation,
            title,
            message,
            NotificationSeverity.INFO,
            FEES_PATH,
            actor(token),
            displayName(token),
            MANAGEMENT_ROLES.stream().map(NotificationAudience::role).collect(Collectors.toSet()),
            null
        ));
    }

    private void count(String outcome) {
        if (meterRegistry != null) meterRegistry.counter("taurus.membership_fees.payments", "outcome", outcome).increment();
    }

    private PlanDTO planDto(MembershipFeePlan plan) {
        List<MembershipFeeRate> rates = rateRepository.findAllByPlanIdAndDeletedFalseOrderByDisplayOrderAscIdAsc(plan.getId());
        List<MembershipFeePosition> positions = positionRepository.findAllByPlanIdAndDeletedFalseOrderByIdAsc(plan.getId());
        return toPlanDto(plan, rates, positions, paidByPosition(positions), today());
    }

    private PlanDTO toPlanDto(
        MembershipFeePlan plan,
        List<MembershipFeeRate> rates,
        List<MembershipFeePosition> positions,
        Map<Long, BigDecimal> paid,
        LocalDate today
    ) {
        Set<Long> usedRates = positions.stream().map(MembershipFeePosition::getRateId).collect(Collectors.toSet());
        BigDecimal due = BigDecimal.ZERO;
        BigDecimal versed = BigDecimal.ZERO;
        int exempt = 0;
        int overpaid = 0;
        int fullyPaid = 0;
        int partiallyPaid = 0;
        int unpaid = 0;
        int overdue = 0;
        for (MembershipFeePosition position : positions) {
            Result result = evaluate(position, plan, paid, today);
            due = due.add(result.due());
            versed = versed.add(result.paid());
            switch (result.status()) {
                case EXEMPT -> exempt++;
                case OVERPAID -> overpaid++;
                case PAID -> fullyPaid++;
                case PARTIALLY_PAID -> partiallyPaid++;
                case UNPAID -> unpaid++;
            }
            if (result.overdue()) overdue++;
        }
        return new PlanDTO(
            plan.getId(),
            plan.getAccountingYear().getYear(),
            plan.getName(),
            plan.getDescription(),
            plan.getDueDate(),
            plan.getCategory().getId(),
            plan.getCategory().getName(),
            plan.getCurrency(),
            rates.stream()
                .map(rate -> new RateDTO(rate.getId(), rate.getName(), rate.getAmount(), rate.isDefaultRate(), rate.getDisplayOrder(), usedRates.contains(rate.getId())))
                .toList(),
            new PlanTotalsDTO(
                positions.size(),
                MembershipFeeCalculator.money(due),
                MembershipFeeCalculator.money(versed),
                MembershipFeeCalculator.money(due.subtract(versed)),
                exempt,
                overpaid,
                fullyPaid,
                partiallyPaid,
                unpaid,
                overdue
            ),
            plan.getEntityVersion()
        );
    }

    private List<PositionDTO> positionDtos(MembershipFeePlan plan, List<MembershipFeePosition> positions) {
        if (positions.isEmpty()) return List.of();
        Map<Long, MembershipFeeRate> rates = rateRepository.findAllById(
            positions.stream().map(MembershipFeePosition::getRateId).collect(Collectors.toSet())
        ).stream().collect(Collectors.toMap(MembershipFeeRate::getId, Function.identity()));
        Map<Long, Users> users = usersById(positions.stream().map(MembershipFeePosition::getUserId).toList());
        List<MembershipFeePayment> links = paymentRepository.findAllByPositionIdInAndDeletedFalse(
            positions.stream().map(MembershipFeePosition::getId).toList()
        );
        Map<Long, FinancialMovement> movements = movementsById(links.stream().map(MembershipFeePayment::getMovementId).collect(Collectors.toSet()));
        Map<Long, List<MembershipFeePayment>> linksByPosition = links.stream().collect(Collectors.groupingBy(MembershipFeePayment::getPositionId));
        Map<Long, BigDecimal> paid = sum(links);
        LocalDate today = today();
        return positions.stream()
            .map(position -> {
                Result result = evaluate(position, plan, paid, today);
                Users user = users.get(position.getUserId());
                MembershipFeeRate rate = rates.get(position.getRateId());
                List<PaymentLinkDTO> payments = linksByPosition.getOrDefault(position.getId(), List.of()).stream()
                    .map(link -> {
                        FinancialMovement movement = movements.get(link.getMovementId());
                        return new PaymentLinkDTO(
                            link.getId(),
                            link.getMovementId(),
                            movement == null ? null : movement.getBookingDate(),
                            movement == null ? null : movement.getAccount().getName(),
                            link.getAmount()
                        );
                    })
                    .sorted(Comparator.comparing(PaymentLinkDTO::bookingDate, Comparator.nullsLast(Comparator.naturalOrder())))
                    .toList();
                return new PositionDTO(
                    position.getId(),
                    position.getPlanId(),
                    position.getUserId(),
                    user == null ? "Utente " + position.getUserId() : userName(user),
                    user != null && Boolean.TRUE.equals(user.getActive()) && !Boolean.TRUE.equals(user.getDeleted()),
                    position.getRateId(),
                    rate == null ? null : rate.getName(),
                    position.getAmountDue(),
                    position.isAmountOverridden(),
                    position.isExempt(),
                    result.due(),
                    result.paid(),
                    result.remaining(),
                    result.status(),
                    result.overdue(),
                    position.getNotes(),
                    payments,
                    position.getEntityVersion()
                );
            })
            .sorted(Comparator.comparing((PositionDTO position) -> position.userName().toLowerCase(Locale.ROOT)).thenComparing(PositionDTO::id))
            .toList();
    }

    private PaymentDTO paymentDto(FinancialMovement movement, List<MembershipFeePayment> links) {
        Map<Long, MembershipFeePosition> positions = positionRepository.findAllById(
            links.stream().map(MembershipFeePayment::getPositionId).collect(Collectors.toSet())
        ).stream().collect(Collectors.toMap(MembershipFeePosition::getId, Function.identity()));
        Map<Long, Users> users = usersById(positions.values().stream().map(MembershipFeePosition::getUserId).toList());
        Long planId = positions.values().stream().map(MembershipFeePosition::getPlanId).findFirst().orElse(null);
        MembershipFeePlan plan = planId == null ? null : planRepository.findById(planId).orElse(null);
        return new PaymentDTO(
            movement.getId(),
            planId,
            plan == null ? null : plan.getName(),
            movement.getBookingDate(),
            movement.getAccount().getName(),
            MembershipFeeCalculator.money(movement.getAmount()),
            movement.getCounterparty(),
            links.stream()
                .map(link -> {
                    MembershipFeePosition position = positions.get(link.getPositionId());
                    Users user = position == null ? null : users.get(position.getUserId());
                    return new PaymentAllocationDTO(
                        link.getId(),
                        link.getPositionId(),
                        position == null ? null : position.getUserId(),
                        user == null ? null : userName(user),
                        link.getAmount()
                    );
                })
                .toList()
        );
    }

    private static Result evaluate(MembershipFeePosition position, MembershipFeePlan plan, Map<Long, BigDecimal> paid, LocalDate today) {
        return MembershipFeeCalculator.evaluate(
            position.isExempt(),
            position.getAmountDue(),
            paid.getOrDefault(position.getId(), BigDecimal.ZERO),
            plan.getDueDate(),
            today
        );
    }

    /** What was paid for each position, read with one aggregate query. */
    private Map<Long, BigDecimal> paidByPosition(List<MembershipFeePosition> positions) {
        if (positions.isEmpty()) return Map.of();
        Map<Long, BigDecimal> paid = new HashMap<>();
        for (Object[] row : paymentRepository.sumByPositionIds(positions.stream().map(MembershipFeePosition::getId).toList())) {
            paid.put((Long) row[0], (BigDecimal) row[1]);
        }
        return paid;
    }

    private static Map<Long, BigDecimal> sum(List<MembershipFeePayment> links) {
        Map<Long, BigDecimal> paid = new HashMap<>();
        links.forEach(link -> paid.merge(link.getPositionId(), link.getAmount(), BigDecimal::add));
        return paid;
    }

    private Map<Long, FinancialMovement> movementsById(Set<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        return paymentRepository.findMovementsWithAccount(ids).stream()
            .collect(Collectors.toMap(FinancialMovement::getId, Function.identity()));
    }

    private Map<Long, Users> usersById(Collection<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        Map<Long, Users> users = new HashMap<>();
        userRepository.findAllById(new HashSet<>(ids)).forEach(user -> users.put(user.getId(), user));
        return users;
    }

    private MembershipFeePlan requiredPlan(long id) {
        return planRepository.findActiveById(id)
            .orElseThrow(() -> error(HttpStatus.NOT_FOUND, "Piano delle quote non trovato", "finance.feePlan.notFound"));
    }

    private MembershipFeePosition requiredPosition(long id) {
        return positionRepository.findByIdAndDeletedFalse(id)
            .orElseThrow(() -> error(HttpStatus.NOT_FOUND, "Posizione non trovata", "finance.feePosition.notFound"));
    }

    private FinancialMovement requiredMovement(long id) {
        return movementRepository.findByIdAndDeletedFalse(id)
            .orElseThrow(() -> error(HttpStatus.NOT_FOUND, "Movimento non trovato", "finance.movement.notFound"));
    }

    private LocalDate today() {
        return LocalDate.now(timeZoneService.currentZoneId());
    }

    private static RequestAlertException yearExists() {
        return error(HttpStatus.CONFLICT, "Esiste già un piano delle quote per questo esercizio", "finance.feePlan.yearExists");
    }

    private static RequestAlertException positionExists() {
        return error(HttpStatus.CONFLICT, "Il socio ha già una posizione nel piano", "finance.feePosition.exists");
    }

    private static RequestAlertException paymentExists() {
        return error(
            HttpStatus.CONFLICT,
            "Il movimento è già collegato a quote o liquida compensi ai presenti",
            "finance.feePayment.exists"
        );
    }

    private static RequestAlertException invalidPayment(String message) {
        return error(HttpStatus.BAD_REQUEST, message, "finance.feePayment.invalid");
    }

    private static boolean contains(String value, String query) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(query);
    }

    static String userName(Users user) {
        String name = String.join(
            " ",
            Objects.requireNonNullElse(trimToNull(user.getName()), ""),
            Objects.requireNonNullElse(trimToNull(user.getLastName()), "")
        ).trim();
        return name.isEmpty() ? "Utente " + user.getId() : name;
    }

    private static String displayName(AbstractAuthenticationToken token) {
        String firstName = trimToNull(SecurityUtils.getFirstNameFromAuthentication(token));
        String lastName = trimToNull(SecurityUtils.getLastNameFromAuthentication(token));
        String name = String.join(" ", Objects.requireNonNullElse(firstName, ""), Objects.requireNonNullElse(lastName, "")).trim();
        if (!name.isEmpty()) return name;
        if (token instanceof JwtAuthenticationToken jwtToken
            && jwtToken.getTokenAttributes().get("preferred_username") instanceof String preferred
            && trimToNull(preferred) != null) {
            return preferred.trim();
        }
        return "Un utente";
    }

    private static String formatMoney(BigDecimal amount) {
        NumberFormat formatter = NumberFormat.getCurrencyInstance(Locale.ITALY);
        return formatter.format(Objects.requireNonNullElse(amount, BigDecimal.ZERO));
    }

    private static String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String actor(AbstractAuthenticationToken token) {
        String value = SecurityUtils.getUserIdFromAuthentication(token);
        if (value == null || value.isBlank()) {
            throw error(HttpStatus.UNAUTHORIZED, "Identità utente non disponibile", "auth.identity.missing");
        }
        return value;
    }

    private static String tenant(AbstractAuthenticationToken token) {
        String value = SecurityUtils.getTenantIdFromAuthentication(token);
        if (value == null || value.isBlank()) throw error(HttpStatus.FORBIDDEN, "Tenant non disponibile", "auth.tenant.missing");
        return value;
    }

    private static RequestAlertException error(HttpStatus status, String message, String key) {
        return new RequestAlertException(status, message, ENTITY, key);
    }
}
