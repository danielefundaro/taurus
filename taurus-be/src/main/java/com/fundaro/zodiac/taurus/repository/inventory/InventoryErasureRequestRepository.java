package com.fundaro.zodiac.taurus.repository.inventory;

import com.fundaro.zodiac.taurus.domain.inventory.InventoryErasureRequest;
import com.fundaro.zodiac.taurus.domain.inventory.InventoryErasureStatus;
import com.fundaro.zodiac.taurus.repository.projection.InventoryErasureSummaryProjection;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface InventoryErasureRequestRepository extends JpaRepository<InventoryErasureRequest, Long> {
    boolean existsByUserKeycloakIdAndStatus(String userKeycloakId, InventoryErasureStatus status);

    List<InventoryErasureRequest> findAllByStatusAndDeletedFalseOrderByRequestedAtAsc(InventoryErasureStatus status);

    @Query("""
        select count(request.id) as requestCount, min(request.requestedAt) as oldestRequestedAt
        from InventoryErasureRequest request
        where request.deleted = false
          and request.status = :status
        """)
    InventoryErasureSummaryProjection summarizeByStatus(@Param("status") InventoryErasureStatus status);
}
