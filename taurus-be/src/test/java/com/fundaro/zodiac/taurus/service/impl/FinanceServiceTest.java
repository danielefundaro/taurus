package com.fundaro.zodiac.taurus.service.impl;

import com.fundaro.zodiac.taurus.aop.notices.NoticesAspect;
import com.fundaro.zodiac.taurus.domain.CalendarEventSeries;
import com.fundaro.zodiac.taurus.domain.CalendarEvents;
import com.fundaro.zodiac.taurus.domain.finance.*;
import com.fundaro.zodiac.taurus.repository.CalendarEventsRepository;
import com.fundaro.zodiac.taurus.service.dto.finance.FinanceDtos.EventBudgetRequest;
import com.fundaro.zodiac.taurus.repository.MediaRepository;
import com.fundaro.zodiac.taurus.repository.finance.*;
import com.fundaro.zodiac.taurus.service.MediaService;
import com.fundaro.zodiac.taurus.service.dto.finance.FinanceDtos.AccountRequest;
import com.fundaro.zodiac.taurus.service.dto.finance.FinanceDtos.MovementRequest;
import com.fundaro.zodiac.taurus.service.finance.EventOpenPositions;
import com.fundaro.zodiac.taurus.service.finance.FinanceMetrics;
import com.fundaro.zodiac.taurus.service.impl.FinanceNoticeDataService.MovementNotice;
import com.fundaro.zodiac.taurus.service.impl.FinanceNoticeDataService.NamedNotice;
import com.fundaro.zodiac.taurus.service.notification.NotificationCommand;
import com.fundaro.zodiac.taurus.web.rest.errors.RequestAlertException;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FinanceServiceTest {

    @Mock
    AccountingYearRepository yearRepository;
    @Mock
    FinancialAccountRepository accountRepository;
    @Mock
    FinancialCategoryRepository categoryRepository;
    @Mock
    FinancialMovementRepository movementRepository;
    @Mock
    FinancialMovementAttachmentRepository attachmentRepository;
    @Mock
    CalendarEventsRepository eventRepository;
    @Mock
    MediaRepository mediaRepository;
    @Mock
    MediaService mediaService;
    @Mock
    FinanceNoticeDataService financeNoticeDataService;
    @Mock
    NotificationOutboxPublisher notificationPublisher;

    private FinanceService service;

    @BeforeEach
    void setUp() {
        FinanceService target = new FinanceService(
            yearRepository,
            accountRepository,
            categoryRepository,
            movementRepository,
            attachmentRepository,
            eventRepository,
            mediaRepository,
            mediaService,
            new FinanceMetrics(new SimpleMeterRegistry())
        );
        NoticesAspect noticesAspect = new NoticesAspect(
            notificationPublisher,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            financeNoticeDataService
        );
        AspectJProxyFactory proxyFactory = new AspectJProxyFactory(target);
        proxyFactory.addAspect(noticesAspect);
        service = proxyFactory.getProxy();
    }

    @Test
    void createsEditableOrdinaryMovementUsingAccountCurrencyAndBookingYear() {
        FinancialAccount account = account(10L, "Cassa", "EUR");
        when(accountRepository.findByIdAndDeletedFalse(10L)).thenReturn(Optional.of(account));
        when(yearRepository.findByYearAndDeletedFalse(2026)).thenReturn(Optional.empty());
        when(yearRepository.save(any(AccountingYear.class))).thenAnswer(invocation -> {
            AccountingYear year = invocation.getArgument(0);
            year.setId(20L);
            return year;
        });
        when(movementRepository.save(any(FinancialMovement.class))).thenAnswer(invocation -> {
            FinancialMovement movement = invocation.getArgument(0);
            movement.setId(30L);
            return movement;
        });
        when(yearRepository.findAllByDeletedFalseOrderByYearAsc()).thenReturn(List.of());

        var result = service.createMovement(
            new MovementRequest(
                10L,
                null,
                null,
                FinancialDirection.INCOME,
                LocalDate.of(2026, 9, 1),
                null,
                new BigDecimal("125.50"),
                "Quota associativa",
                null,
                null,
                null,
                UUID.randomUUID(),
                null
            ),
            authentication()
        );

        assertThat(result.nature()).isEqualTo(FinancialMovementNature.ORDINARY);
        assertThat(result.accountingYear()).isEqualTo(2026);
        assertThat(result.currency()).isEqualTo("EUR");
        assertThat(result.amount()).isEqualByComparingTo("125.50");
        ArgumentCaptor<NotificationCommand> notification = ArgumentCaptor.forClass(NotificationCommand.class);
        verify(notificationPublisher).enqueue(notification.capture());
        assertThat(notification.getValue().title()).isEqualTo("Economia: movimento registrato");
        assertThat(notification.getValue().message()).contains("Mario Rossi", "125,50", "01/09/2026").endsWith(".");
    }

    @Test
    void createsOpeningMovementFromInitialAccountBalance() {
        when(accountRepository.existsByNameIgnoreCaseAndDeletedFalseAndActiveTrue("Banca")).thenReturn(false);
        when(accountRepository.save(any(FinancialAccount.class))).thenAnswer(invocation -> {
            FinancialAccount account = invocation.getArgument(0);
            account.setId(10L);
            return account;
        });
        when(yearRepository.findByYearAndDeletedFalse(2026)).thenReturn(Optional.of(year(2026)));
        when(movementRepository.save(any(FinancialMovement.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(movementRepository.findAllByDeletedFalseAndBookingDateBetween(any(LocalDate.class), any(LocalDate.class))).thenReturn(List.of());

        service.createAccount(
            new AccountRequest(
                "Banca",
                "Conto corrente principale",
                FinancialAccountType.BANK,
                "EUR",
                "IT00X0000000000000000000000",
                "Banca di prova",
                1,
                new BigDecimal("250.00"),
                LocalDate.of(2026, 1, 1),
                null
            ),
            authentication()
        );

        var movementCaptor = org.mockito.ArgumentCaptor.forClass(FinancialMovement.class);
        verify(movementRepository).save(movementCaptor.capture());
        assertThat(movementCaptor.getValue().getNature()).isEqualTo(FinancialMovementNature.OPENING);
        assertThat(movementCaptor.getValue().isInitialBalance()).isTrue();
        assertThat(movementCaptor.getValue().getDirection()).isEqualTo(FinancialDirection.INCOME);
        assertThat(movementCaptor.getValue().getAmount()).isEqualByComparingTo("250.00");
        assertThat(movementCaptor.getValue().getBookingDate()).isEqualTo(LocalDate.of(2026, 1, 1));
    }

    @Test
    void rejectsCategoryWhoseDirectionDoesNotMatchMovement() {
        FinancialAccount account = account(10L, "Cassa", "EUR");
        FinancialCategory category = new FinancialCategory();
        category.setId(11L);
        category.setActive(true);
        category.setDirection(FinancialCategoryDirection.EXPENSE);
        when(accountRepository.findByIdAndDeletedFalse(10L)).thenReturn(Optional.of(account));
        when(categoryRepository.findByIdAndDeletedFalse(11L)).thenReturn(Optional.of(category));

        assertThatThrownBy(() -> service.createMovement(
            new MovementRequest(
                10L,
                11L,
                null,
                FinancialDirection.INCOME,
                LocalDate.of(2026, 9, 1),
                null,
                BigDecimal.TEN,
                "Incasso",
                null,
                null,
                null,
                null,
                null
            ),
            authentication()
        )).isInstanceOf(RequestAlertException.class);
    }

    @Test
    void deletingOneTransferLegSoftDeletesTheWholePairWithoutRestore() {
        UUID group = UUID.randomUUID();
        AccountingYear year = year(2026);
        FinancialMovement outgoing = movement(1L, group, year, FinancialDirection.EXPENSE);
        FinancialMovement incoming = movement(2L, group, year, FinancialDirection.INCOME);
        when(movementRepository.findByIdAndDeletedFalse(1L)).thenReturn(Optional.of(outgoing));
        when(movementRepository.findAllByTransferGroupAndDeletedFalse(group)).thenReturn(List.of(outgoing, incoming));
        when(yearRepository.findAllByDeletedFalseOrderByYearAsc()).thenReturn(List.of(year));
        when(financeNoticeDataService.findMovementGroup(1L)).thenReturn(List.of(
            new MovementNotice(1L, "Cassa", FinancialDirection.EXPENSE, FinancialMovementNature.TRANSFER, LocalDate.of(2026, 9, 1), BigDecimal.TEN, "EUR", "Movimento", group),
            new MovementNotice(2L, "Banca", FinancialDirection.INCOME, FinancialMovementNature.TRANSFER, LocalDate.of(2026, 9, 1), BigDecimal.TEN, "EUR", "Movimento", group)
        ));

        service.deleteMovement(1L, authentication());

        assertThat(outgoing.isDeleted()).isTrue();
        assertThat(incoming.isDeleted()).isTrue();
        verify(movementRepository).saveAll(List.of(outgoing, incoming));
        ArgumentCaptor<NotificationCommand> notification = ArgumentCaptor.forClass(NotificationCommand.class);
        verify(notificationPublisher).enqueue(notification.capture());
        assertThat(notification.getValue().operation()).isEqualTo("TRANSFER_REMOVED");
        assertThat(notification.getValue().title()).isEqualTo("Economia: trasferimento rimosso");
    }

    @Test
    void eventOverrunHasPriorityOverPartialSettlement() {
        CalendarEvents event = new CalendarEvents();
        event.setId(40L);
        event.setName("Concerto");
        event.setFee(new BigDecimal("1000"));
        FinancialMovement income = movement(1L, null, year(2026), FinancialDirection.INCOME);
        income.setAmount(new BigDecimal("1100"));
        income.setEvent(event);
        income.setEventNameSnapshot(event.getName());
        when(eventRepository.findById(40L)).thenReturn(Optional.of(event));
        when(movementRepository.findAllByEvent_IdAndDeletedFalseOrderByBookingDateAscIdAsc(40L)).thenReturn(List.of(income));

        var result = service.eventSummary(40L, authentication());

        assertThat(result.economicStatus()).isEqualTo("OVERPAID_OR_OVERRUN");
        assertThat(result.remainingIncome()).isEqualByComparingTo("-100");
    }

    @Test
    void automaticRolloverUsesEntityFirstWordingAndDeterministicKey() {
        AccountingYear source = year(2026);
        AccountingYear target = year(2027);
        source.setStatus(AccountingYearStatus.OPEN);
        target.setStatus(AccountingYearStatus.OPEN);
        when(financeNoticeDataService.findYearStatus(2026)).thenReturn(AccountingYearStatus.OPEN);
        when(yearRepository.findByYearAndDeletedFalse(2026)).thenReturn(Optional.of(source));
        when(yearRepository.findByYearAndDeletedFalse(2027)).thenReturn(Optional.of(target));
        when(accountRepository.findAllByDeletedFalseOrderByDisplayOrderAscNameAsc()).thenReturn(List.of());
        when(yearRepository.save(any(AccountingYear.class))).thenAnswer(invocation -> invocation.getArgument(0));

        service.rolloverForActor(2026, FinanceRolloverScheduler.SYSTEM_ACTOR);

        ArgumentCaptor<NotificationCommand> notification = ArgumentCaptor.forClass(NotificationCommand.class);
        verify(notificationPublisher).enqueue(notification.capture());
        assertThat(notification.getValue().eventKey()).isEqualTo("finance-rollover:2026");
        assertThat(notification.getValue().message()).startsWith("Il riporto dell’esercizio 2026").doesNotContain("Il sistema ha").endsWith(".");
    }

    @Test
    void rolloverKeepsTheStartingBalanceOfAnAccountOpenedInTheFollowingYear() {
        AccountingYear source = year(2025);
        AccountingYear target = year(2026);
        source.setStatus(AccountingYearStatus.OPEN);
        target.setStatus(AccountingYearStatus.OPEN);
        FinancialAccount account = account(10L, "Banca", "EUR");
        FinancialMovement initial = initialBalance(target, LocalDate.of(2026, 3, 15), "1000.00");
        when(financeNoticeDataService.findYearStatus(2025)).thenReturn(AccountingYearStatus.OPEN);
        when(yearRepository.findByYearAndDeletedFalse(2025)).thenReturn(Optional.of(source));
        when(yearRepository.findByYearAndDeletedFalse(2026)).thenReturn(Optional.of(target));
        when(accountRepository.findAllByDeletedFalseOrderByDisplayOrderAscNameAsc()).thenReturn(List.of(account));
        when(movementRepository.findAllByDeletedFalseAndBookingDateBetween(LocalDate.of(2025, 1, 1), LocalDate.of(2025, 12, 31)))
            .thenReturn(List.of());
        when(movementRepository.findByAccountingYear_YearAndAccount_IdAndNatureAndDeletedFalse(2026, 10L, FinancialMovementNature.OPENING))
            .thenReturn(Optional.of(initial));
        when(yearRepository.save(any(AccountingYear.class))).thenAnswer(invocation -> invocation.getArgument(0));

        service.rolloverForActor(2025, FinanceRolloverScheduler.SYSTEM_ACTOR);

        verify(movementRepository, never()).save(any(FinancialMovement.class));
        assertThat(initial.isDeleted()).isFalse();
        assertThat(initial.getAmount()).isEqualByComparingTo("1000.00");
    }

    @Test
    void startsTheStatementFromTheBalanceOfAnAccountOpenedInThePeriod() {
        FinancialAccount account = account(10L, "Banca", "EUR");
        AccountingYear year = year(2026);
        FinancialMovement initial = initialBalance(year, LocalDate.of(2026, 3, 15), "1000.00");
        FinancialMovement income = movement(2L, null, year, FinancialDirection.INCOME);
        income.setBookingDate(LocalDate.of(2026, 4, 1));
        income.setAmount(new BigDecimal("50.00"));

        when(accountRepository.findByIdAndDeletedFalse(10L)).thenReturn(Optional.of(account));
        when(movementRepository.findAllByDeletedFalseAndBookingDateBetween(LocalDate.of(2025, 1, 1), LocalDate.of(2025, 12, 31)))
            .thenReturn(List.of());
        when(movementRepository.findAllByDeletedFalseAndBookingDateBetween(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31)))
            .thenReturn(List.of(initial, income));

        var statement = service.accountStatement(10L, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31), authentication());

        assertThat(statement.openingBalance()).isEqualByComparingTo("1000.00");
        assertThat(statement.income()).isEqualByComparingTo("50.00");
        assertThat(statement.closingBalance()).isEqualByComparingTo("1050.00");
        assertThat(statement.lines()).hasSize(1);
        assertThat(statement.lines().get(0).balance()).isEqualByComparingTo("1050.00");
    }

    @Test
    void countsTheStartingBalanceOfAnAccountOpenedDuringTheYearAmongTheOpenings() {
        AccountingYear year = year(2026);
        FinancialAccount account = account(10L, "Banca", "EUR");
        FinancialMovement initial = initialBalance(year, LocalDate.of(2026, 3, 15), "1000.00");
        FinancialMovement income = movement(2L, null, year, FinancialDirection.INCOME);
        income.setAmount(new BigDecimal("50.00"));

        when(yearRepository.findByYearAndDeletedFalse(2026)).thenReturn(Optional.of(year));
        when(accountRepository.findAllByDeletedFalseOrderByDisplayOrderAscNameAsc()).thenReturn(List.of(account));
        when(movementRepository.findAllByDeletedFalseAndBookingDateBetween(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31)))
            .thenReturn(List.of(initial, income));
        when(movementRepository.findAllByDeletedFalseAndBookingDateBetween(LocalDate.of(2025, 1, 1), LocalDate.of(2025, 12, 31)))
            .thenReturn(List.of());
        when(eventRepository.findAll()).thenReturn(List.of());

        var summary = service.yearSummary(2026, authentication());

        assertThat(summary.openingTotal()).isEqualByComparingTo("1000.00");
        assertThat(summary.ordinaryIncome()).isEqualByComparingTo("50.00");
        assertThat(summary.closingTotal()).isEqualByComparingTo("1050.00");
    }

    @Test
    void buildsAStatementWithOpeningBalanceAndRunningTotals() {
        FinancialAccount account = account(10L, "Cassa", "EUR");
        AccountingYear year = year(2026);
        FinancialMovement opening = movement(1L, null, year, FinancialDirection.INCOME);
        opening.setNature(FinancialMovementNature.OPENING);
        opening.setBookingDate(LocalDate.of(2026, 1, 1));
        opening.setAmount(new BigDecimal("100.00"));
        FinancialMovement income = movement(2L, null, year, FinancialDirection.INCOME);
        income.setBookingDate(LocalDate.of(2026, 3, 1));
        income.setAmount(new BigDecimal("50.00"));
        FinancialMovement expense = movement(3L, null, year, FinancialDirection.EXPENSE);
        expense.setBookingDate(LocalDate.of(2026, 4, 1));
        expense.setAmount(new BigDecimal("20.00"));

        when(accountRepository.findByIdAndDeletedFalse(10L)).thenReturn(Optional.of(account));
        // il saldo iniziale del periodo si calcola sui movimenti fino al giorno precedente
        when(movementRepository.findAllByDeletedFalseAndBookingDateBetween(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 2, 28)))
            .thenReturn(List.of(opening));
        when(movementRepository.findAllByDeletedFalseAndBookingDateBetween(LocalDate.of(2026, 3, 1), LocalDate.of(2026, 12, 31)))
            .thenReturn(List.of(income, expense));
        when(movementRepository.findAllByDeletedFalseAndBookingDateBetween(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31)))
            .thenReturn(List.of(opening, income, expense));

        var statement = service.accountStatement(10L, LocalDate.of(2026, 3, 1), LocalDate.of(2026, 12, 31), authentication());

        assertThat(statement.openingBalance()).isEqualByComparingTo("100.00");
        assertThat(statement.income()).isEqualByComparingTo("50.00");
        assertThat(statement.expense()).isEqualByComparingTo("20.00");
        assertThat(statement.closingBalance()).isEqualByComparingTo("130.00");
        assertThat(statement.lines()).hasSize(2);
        assertThat(statement.lines().get(0).balance()).isEqualByComparingTo("150.00");
        assertThat(statement.lines().get(1).balance()).isEqualByComparingTo("130.00");
    }

    @Test
    void summarisesTheYearKeepingTransfersOutOfOrdinaryTotals() {
        AccountingYear year = year(2026);
        FinancialAccount account = account(10L, "Cassa", "EUR");
        FinancialCategory category = new FinancialCategory();
        category.setId(5L);
        category.setName("Quote");
        category.setDirection(FinancialCategoryDirection.INCOME);

        FinancialMovement income = movement(2L, null, year, FinancialDirection.INCOME);
        income.setAmount(new BigDecimal("80.00"));
        income.setCategory(category);
        FinancialMovement expense = movement(3L, null, year, FinancialDirection.EXPENSE);
        expense.setAmount(new BigDecimal("30.00"));
        FinancialMovement transfer = movement(4L, UUID.randomUUID(), year, FinancialDirection.EXPENSE);
        transfer.setAmount(new BigDecimal("25.00"));

        when(yearRepository.findByYearAndDeletedFalse(2026)).thenReturn(Optional.of(year));
        when(accountRepository.findAllByDeletedFalseOrderByDisplayOrderAscNameAsc()).thenReturn(List.of(account));
        when(movementRepository.findAllByDeletedFalseAndBookingDateBetween(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31)))
            .thenReturn(List.of(income, expense, transfer));
        when(movementRepository.findAllByDeletedFalseAndBookingDateBetween(LocalDate.of(2025, 1, 1), LocalDate.of(2025, 12, 31)))
            .thenReturn(List.of());
        when(eventRepository.findAll()).thenReturn(List.of());

        var summary = service.yearSummary(2026, authentication());

        assertThat(summary.ordinaryIncome()).isEqualByComparingTo("80.00");
        assertThat(summary.ordinaryExpense()).isEqualByComparingTo("30.00");
        assertThat(summary.ordinaryResult()).isEqualByComparingTo("50.00");
        assertThat(summary.transferTotal()).isEqualByComparingTo("25.00");
        assertThat(summary.openingTotal()).isEqualByComparingTo("0");
        assertThat(summary.closingTotal()).isEqualByComparingTo("25.00");
        assertThat(summary.unreconciledCount()).isEqualTo(2);
        assertThat(summary.categories()).hasSize(2);
        assertThat(summary.categories().get(0).categoryName()).isEqualTo("Quote");
        assertThat(summary.categories().get(0).income()).isEqualByComparingTo("80.00");
        // i movimenti ordinari senza categoria restano visibili come voce a sé
        assertThat(summary.categories().get(1).categoryName()).isEqualTo("Senza categoria");
        assertThat(summary.categories().get(1).expense()).isEqualByComparingTo("30.00");
    }

    @Test
    void refusesTheSummaryOfAnUnknownYear() {
        when(yearRepository.findByYearAndDeletedFalse(1999)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.yearSummary(1999, authentication())).isInstanceOf(RequestAlertException.class);
    }

    @Test
    void reactivatesAnArchivedAccount() {
        FinancialAccount archived = account(10L, "Cassa", "EUR");
        archived.setActive(false);
        when(accountRepository.findByIdAndDeletedFalse(10L)).thenReturn(Optional.of(archived));
        when(accountRepository.existsByNameIgnoreCaseAndIdNotAndDeletedFalseAndActiveTrue("Cassa", 10L)).thenReturn(false);
        when(movementRepository.findAllByDeletedFalseAndBookingDateBetween(any(LocalDate.class), any(LocalDate.class))).thenReturn(List.of());
        when(financeNoticeDataService.findAccount(10L)).thenReturn(new NamedNotice(10L, "Cassa", false));

        var result = service.restoreAccount(10L, authentication());

        assertThat(result.active()).isTrue();
        verify(accountRepository).save(archived);
        ArgumentCaptor<NotificationCommand> notification = ArgumentCaptor.forClass(NotificationCommand.class);
        verify(notificationPublisher).enqueue(notification.capture());
        assertThat(notification.getValue().title()).isEqualTo("Economia: conto riattivato");
    }

    @Test
    void refusesToReactivateAnAccountWhoseNameIsAlreadyInUse() {
        FinancialAccount archived = account(10L, "Cassa", "EUR");
        archived.setActive(false);
        when(accountRepository.findByIdAndDeletedFalse(10L)).thenReturn(Optional.of(archived));
        when(accountRepository.existsByNameIgnoreCaseAndIdNotAndDeletedFalseAndActiveTrue("Cassa", 10L)).thenReturn(true);

        assertThatThrownBy(() -> service.restoreAccount(10L, authentication())).isInstanceOf(RequestAlertException.class);
        assertThat(archived.isActive()).isFalse();
    }

    @Test
    void deletesAnAccountWhoseMovementsAreAllLogicallyDeleted() {
        FinancialAccount empty = account(10L, "Cassa", "EUR");
        empty.setActive(false);
        when(accountRepository.findByIdAndDeletedFalse(10L)).thenReturn(Optional.of(empty));
        // le scritture eliminate logicamente non contano: restano solo per tracciabilità
        when(movementRepository.countByAccount_IdAndDeletedFalse(10L)).thenReturn(0L);
        when(financeNoticeDataService.findAccount(10L)).thenReturn(new NamedNotice(10L, "Cassa", false));

        service.deleteAccount(10L, authentication());

        assertThat(empty.isDeleted()).isTrue();
        verify(accountRepository).save(empty);
        ArgumentCaptor<NotificationCommand> notification = ArgumentCaptor.forClass(NotificationCommand.class);
        verify(notificationPublisher).enqueue(notification.capture());
        assertThat(notification.getValue().title()).isEqualTo("Economia: conto rimosso");
    }

    @Test
    void refusesToDeleteAnAccountWithLiveMovements() {
        FinancialAccount used = account(10L, "Cassa", "EUR");
        used.setActive(false);
        when(accountRepository.findByIdAndDeletedFalse(10L)).thenReturn(Optional.of(used));
        when(movementRepository.countByAccount_IdAndDeletedFalse(10L)).thenReturn(1L);

        assertThatThrownBy(() -> service.deleteAccount(10L, authentication())).isInstanceOf(RequestAlertException.class);
        assertThat(used.isDeleted()).isFalse();
    }

    @Test
    void refusesToDeleteAnAccountThatIsStillActive() {
        FinancialAccount active = account(10L, "Cassa", "EUR");
        when(accountRepository.findByIdAndDeletedFalse(10L)).thenReturn(Optional.of(active));

        assertThatThrownBy(() -> service.deleteAccount(10L, authentication())).isInstanceOf(RequestAlertException.class);
        assertThat(active.isDeleted()).isFalse();
    }

    private static FinancialAccount account(Long id, String name, String currency) {
        FinancialAccount account = new FinancialAccount();
        account.setId(id);
        account.setName(name);
        account.setCurrency(currency);
        account.setAccountType(FinancialAccountType.CASH);
        account.setActive(true);
        return account;
    }

    private static AccountingYear year(int value) {
        AccountingYear year = new AccountingYear();
        year.setId((long) value);
        year.setYear(value);
        year.setStartDate(LocalDate.of(value, 1, 1));
        year.setEndDate(LocalDate.of(value, 12, 31));
        return year;
    }

    private static FinancialMovement movement(Long id, UUID group, AccountingYear year, FinancialDirection direction) {
        FinancialMovement movement = new FinancialMovement();
        movement.setId(id);
        movement.setAccountingYear(year);
        movement.setAccount(account(10L, "Cassa", "EUR"));
        movement.setDirection(direction);
        movement.setNature(group == null ? FinancialMovementNature.ORDINARY : FinancialMovementNature.TRANSFER);
        movement.setTransferGroup(group);
        movement.setBookingDate(LocalDate.of(year.getYear(), 9, 1));
        movement.setAmount(BigDecimal.TEN);
        movement.setCurrency("EUR");
        movement.setDescription("Movimento");
        return movement;
    }

    private static FinancialMovement initialBalance(AccountingYear year, LocalDate date, String amount) {
        FinancialMovement opening = movement(1L, null, year, FinancialDirection.INCOME);
        opening.setNature(FinancialMovementNature.OPENING);
        opening.setInitialBalance(true);
        opening.setBookingDate(date);
        opening.setAmount(new BigDecimal(amount));
        opening.setDescription("Saldo iniziale");
        return opening;
    }

    @Test
    void marksTheOccurrenceAsAnExceptionWhenItsBudgetChanges() {
        CalendarEventSeries series = new CalendarEventSeries();
        series.setId(7L);
        CalendarEvents occurrence = new CalendarEvents();
        occurrence.setId(70L);
        occurrence.setName("Concerto");
        occurrence.setSeries(series);
        occurrence.setSeriesException(false);
        when(eventRepository.findById(70L)).thenReturn(Optional.of(occurrence));
        when(eventRepository.save(occurrence)).thenReturn(occurrence);

        service.updateEventBudget(70L, new EventBudgetRequest(new BigDecimal("300.00"), List.of()), authentication());

        // Una modifica singola protegge l'intera occorrenza dagli aggiornamenti del template.
        assertThat(occurrence.getSeriesException()).isTrue();
        assertThat(occurrence.getFee()).isEqualByComparingTo("300.00");
    }

    @Test
    void leavesAnEventWithoutSeriesUntouchedByTheExceptionFlag() {
        CalendarEvents single = new CalendarEvents();
        single.setId(71L);
        single.setName("Prova");
        when(eventRepository.findById(71L)).thenReturn(Optional.of(single));
        when(eventRepository.save(single)).thenReturn(single);

        service.updateEventBudget(71L, new EventBudgetRequest(new BigDecimal("10.00"), List.of()), authentication());

        // Il valore di partenza dell'entità resta: nessun contrassegno su un evento senza serie.
        assertThat(single.getSeriesException()).isFalse();
    }

    @Test
    void theOpenPositionsOfTheSummaryLeaveOutTheDeletedEvents() {
        LocalDate from = LocalDate.of(2026, 1, 1);
        LocalDate to = LocalDate.of(2026, 11, 20);
        CalendarEvents live = event(80L, "Concerto", LocalDate.of(2026, 6, 1), "500.00", false);
        CalendarEvents cancelled = event(81L, "Concerto annullato", LocalDate.of(2026, 7, 1), "300.00", true);
        when(movementRepository.findAllByDeletedFalseAndBookingDateBetween(from, to)).thenReturn(List.of());
        when(eventRepository.findAll()).thenReturn(List.of(live, cancelled));

        var dashboard = service.dashboard(from, to, authentication());

        // Un evento annullato con un compenso previsto non è un importo da incassare.
        assertThat(dashboard.openEvents()).extracting(line -> line.eventId()).containsExactly(80L);
        assertThat(dashboard.eventsToCollect()).isEqualByComparingTo("500.00");
        verify(movementRepository, never()).findAllByEvent_IdAndDeletedFalseOrderByBookingDateAscIdAsc(81L);
    }

    @Test
    void theEventsReportKeepsADeletedEventOnlyWithItsMovements() {
        LocalDate from = LocalDate.of(2026, 1, 1);
        LocalDate to = LocalDate.of(2026, 12, 31);
        CalendarEvents live = event(90L, "Saggio", LocalDate.of(2026, 5, 1), "100.00", false);
        CalendarEvents cancelledWithIncome = event(91L, "Festa annullata", LocalDate.of(2026, 6, 1), "200.00", true);
        CalendarEvents cancelledEmpty = event(92L, "Prova annullata", LocalDate.of(2026, 7, 1), "50.00", true);
        FinancialMovement deposit = movement(5L, null, year(2026), FinancialDirection.INCOME);
        deposit.setAmount(new BigDecimal("60.00"));
        deposit.setEvent(cancelledWithIncome);
        when(movementRepository.findAllByDeletedFalseAndBookingDateBetween(from, to)).thenReturn(List.of(deposit));
        when(eventRepository.findAll()).thenReturn(List.of(live, cancelledWithIncome, cancelledEmpty));
        org.mockito.Mockito.lenient().when(movementRepository.findAllByEvent_IdAndDeletedFalseOrderByBookingDateAscIdAsc(91L)).thenReturn(List.of(deposit));

        var lines = service.eventLines(from, to, authentication());

        // Il caparra incassata resta rendicontata; l'evento annullato senza movimenti non ha nulla da rendicontare.
        assertThat(lines).extracting(line -> line.eventId()).containsExactly(90L, 91L);
        assertThat(lines.get(1).received()).isEqualByComparingTo("60.00");
    }

    @Test
    void theEventsTabFromTheDashboardShowsOnlyTheEventsOfTheRow() {
        FinanceService target = plainService();
        EventOpenPositions positions = org.mockito.Mockito.mock(EventOpenPositions.class);
        when(positions.findNow(any())).thenReturn(List.of(
            new EventOpenPositions.Position(101L, "Concerto", Instant.parse("2026-10-01T20:00:00Z"), new BigDecimal("10"), BigDecimal.ZERO)
        ));
        target.setEventOpenPositions(positions);
        when(eventRepository.findAll()).thenReturn(List.of(
            event(100L, "Prova", LocalDate.of(2026, 9, 1), "0", false),
            event(101L, "Concerto", LocalDate.of(2026, 10, 1), "10.00", false)
        ));
        JwtAuthenticationToken treasurer = authentication("ROLE_TREASURER");

        var page = target.findEvents(null, null, null, null, "open-positions", PageRequest.of(0, 10), treasurer);

        assertThat(page.getContent()).extracting(summary -> summary.eventId()).containsExactly(101L);
        verify(positions).findNow(java.util.Set.of("ROLE_TREASURER"));
    }

    @Test
    void theEventsTabRefusesAnUnknownAttention() {
        FinanceService target = plainService();
        target.setEventOpenPositions(org.mockito.Mockito.mock(EventOpenPositions.class));

        assertThatThrownBy(() -> target.findEvents(null, null, null, null, "upload-failed", PageRequest.of(0, 10), authentication()))
            .isInstanceOf(RequestAlertException.class)
            .satisfies(error -> {
                assertThat(((RequestAlertException) error).getErrorKey()).isEqualTo("dashboard.attention.invalid");
                assertThat(((RequestAlertException) error).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
            });
    }

    private FinanceService plainService() {
        return new FinanceService(
            yearRepository,
            accountRepository,
            categoryRepository,
            movementRepository,
            attachmentRepository,
            eventRepository,
            mediaRepository,
            mediaService,
            new FinanceMetrics(new SimpleMeterRegistry())
        );
    }

    private static CalendarEvents event(Long id, String name, LocalDate start, String fee, boolean deleted) {
        CalendarEvents event = new CalendarEvents();
        event.setId(id);
        event.setName(name);
        event.setStartDate(java.util.Date.from(start.atTime(20, 0).atZone(java.time.ZoneId.systemDefault()).toInstant()));
        event.setFee(new BigDecimal(fee));
        event.setDeleted(deleted);
        return event;
    }

    private static JwtAuthenticationToken authentication(String authority) {
        Instant now = Instant.now();
        Jwt jwt = Jwt.withTokenValue("token").header("alg", "none").subject("user-1").claim("tenant", "tenant-a")
            .issuedAt(now).expiresAt(now.plusSeconds(300)).build();
        return new JwtAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority(authority)));
    }

    private static JwtAuthenticationToken authentication() {
        Instant now = Instant.now();
        Jwt jwt = Jwt.withTokenValue("token").header("alg", "none").subject("user-1").claim("tenant", "tenant-a")
            .claim("given_name", "Mario").claim("family_name", "Rossi")
            .issuedAt(now).expiresAt(now.plusSeconds(300)).build();
        return new JwtAuthenticationToken(jwt);
    }
}
