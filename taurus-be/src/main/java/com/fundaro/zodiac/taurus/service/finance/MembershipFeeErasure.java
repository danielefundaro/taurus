package com.fundaro.zodiac.taurus.service.finance;

import com.fundaro.zodiac.taurus.domain.Users;
import com.fundaro.zodiac.taurus.domain.finance.FinancialMovement;
import com.fundaro.zodiac.taurus.domain.finance.MembershipFeePayment;
import com.fundaro.zodiac.taurus.domain.finance.MembershipFeePosition;
import com.fundaro.zodiac.taurus.repository.finance.FinancialMovementRepository;
import com.fundaro.zodiac.taurus.repository.finance.MembershipFeePaymentRepository;
import com.fundaro.zodiac.taurus.repository.finance.MembershipFeePositionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The membership fees in the GDPR erasure of a member (docs/membership-fees-spec.md): the notes of the positions are
 * cleared and the movements linked to them name «Utente eliminato» as counterparty. The positions, the links and the
 * amounts stay, because the accounting of the association keeps them. Called before the user is anonymized, so the
 * name can still be found in the descriptions the payments wrote.
 */
@Component
public class MembershipFeeErasure {

    static final String ERASED = "Utente eliminato";
    private static final Logger LOG = LoggerFactory.getLogger(MembershipFeeErasure.class);

    private final MembershipFeePositionRepository positionRepository;
    private final MembershipFeePaymentRepository paymentRepository;
    private final FinancialMovementRepository movementRepository;

    public MembershipFeeErasure(
        MembershipFeePositionRepository positionRepository,
        MembershipFeePaymentRepository paymentRepository,
        FinancialMovementRepository movementRepository
    ) {
        this.positionRepository = positionRepository;
        this.paymentRepository = paymentRepository;
        this.movementRepository = movementRepository;
    }

    public void erase(Users user) {
        List<MembershipFeePosition> positions = positionRepository.findAllByUserId(user.getId());
        if (positions.isEmpty()) return;
        for (MembershipFeePosition position : positions) position.setNotes(null);
        positionRepository.saveAll(positions);

        Set<Long> movementIds = new LinkedHashSet<>();
        for (MembershipFeePayment payment : paymentRepository.findAllByPositionIdIn(positions.stream().map(MembershipFeePosition::getId).toList()))
            movementIds.add(payment.getMovementId());
        String name = MembershipFeeService.userName(user);
        List<FinancialMovement> movements = movementRepository.findAllById(movementIds);
        for (FinancialMovement movement : movements) {
            movement.setCounterparty(ERASED);
            // A registered payment is described «<plan> · <first member>»: the name leaves the description too.
            if (movement.getDescription() != null && !name.isBlank() && movement.getDescription().contains(name))
                movement.setDescription(movement.getDescription().replace(name, ERASED));
        }
        movementRepository.saveAll(movements);
        LOG.info("Erased the membership fee data of user {}: {} positions, {} movements", user.getId(), positions.size(), movements.size());
    }
}
