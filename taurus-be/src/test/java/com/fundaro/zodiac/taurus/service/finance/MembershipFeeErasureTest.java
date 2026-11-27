package com.fundaro.zodiac.taurus.service.finance;

import com.fundaro.zodiac.taurus.domain.Users;
import com.fundaro.zodiac.taurus.domain.finance.FinancialMovement;
import com.fundaro.zodiac.taurus.domain.finance.MembershipFeePayment;
import com.fundaro.zodiac.taurus.domain.finance.MembershipFeePosition;
import com.fundaro.zodiac.taurus.repository.finance.FinancialMovementRepository;
import com.fundaro.zodiac.taurus.repository.finance.MembershipFeePaymentRepository;
import com.fundaro.zodiac.taurus.repository.finance.MembershipFeePositionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Cancellazione GDPR di un socio: note delle posizioni svuotate, controparte e nome nella descrizione sostituiti sui
 * movimenti collegati, importi e collegamenti conservati.
 */
class MembershipFeeErasureTest {

    private MembershipFeePositionRepository positionRepository;
    private MembershipFeePaymentRepository paymentRepository;
    private FinancialMovementRepository movementRepository;
    private MembershipFeeErasure erasure;
    private Users user;

    @BeforeEach
    void setUp() {
        positionRepository = mock(MembershipFeePositionRepository.class);
        paymentRepository = mock(MembershipFeePaymentRepository.class);
        movementRepository = mock(FinancialMovementRepository.class);
        erasure = new MembershipFeeErasure(positionRepository, paymentRepository, movementRepository);
        user = new Users();
        user.setId(5L);
        user.setName("Anna");
        user.setLastName("Bianchi");
    }

    @Test
    void clearsTheNotesAndNamesTheErasedUserOnTheLinkedMovements() {
        MembershipFeePosition current = position(1L, "Paga a rate, chiamare il padre");
        MembershipFeePosition removed = position(2L, "Esonero per motivi di salute");
        removed.setDeleted(true);
        when(positionRepository.findAllByUserId(5L)).thenReturn(List.of(current, removed));
        when(paymentRepository.findAllByPositionIdIn(List.of(1L, 2L))).thenReturn(List.of(payment(1L, 100L), payment(2L, 100L), payment(1L, 101L)));
        FinancialMovement registered = movement(100L, "Quota associativa 2026 · Anna Bianchi", "Anna Bianchi");
        FinancialMovement linked = movement(101L, "Bonifico famiglia", "Marco Bianchi");
        when(movementRepository.findAllById(Set.of(100L, 101L))).thenReturn(List.of(registered, linked));

        erasure.erase(user);

        assertThat(current.getNotes()).isNull();
        assertThat(removed.getNotes()).isNull();
        verify(positionRepository).saveAll(List.of(current, removed));
        assertThat(registered.getCounterparty()).isEqualTo("Utente eliminato");
        assertThat(registered.getDescription()).isEqualTo("Quota associativa 2026 · Utente eliminato");
        assertThat(registered.getAmount()).isEqualByComparingTo("30");
        assertThat(linked.getCounterparty()).isEqualTo("Utente eliminato");
        assertThat(linked.getDescription()).isEqualTo("Bonifico famiglia");
        verify(movementRepository).saveAll(List.of(registered, linked));
    }

    @Test
    void touchesNothingForAUserWithoutPositions() {
        when(positionRepository.findAllByUserId(5L)).thenReturn(List.of());

        erasure.erase(user);

        verify(positionRepository, never()).saveAll(any());
        verify(movementRepository, never()).findAllById(any());
    }

    private static MembershipFeePosition position(Long id, String notes) {
        MembershipFeePosition position = new MembershipFeePosition();
        position.setId(id);
        position.setUserId(5L);
        position.setNotes(notes);
        position.setDeleted(false);
        return position;
    }

    private static MembershipFeePayment payment(Long positionId, Long movementId) {
        MembershipFeePayment payment = new MembershipFeePayment();
        payment.setPositionId(positionId);
        payment.setMovementId(movementId);
        return payment;
    }

    private static FinancialMovement movement(Long id, String description, String counterparty) {
        FinancialMovement movement = new FinancialMovement();
        movement.setId(id);
        movement.setDescription(description);
        movement.setCounterparty(counterparty);
        movement.setAmount(new BigDecimal("30"));
        return movement;
    }
}
