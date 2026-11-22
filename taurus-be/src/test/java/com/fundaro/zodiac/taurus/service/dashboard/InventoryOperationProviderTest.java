package com.fundaro.zodiac.taurus.service.dashboard;

import com.fundaro.zodiac.taurus.config.ApplicationProperties;
import com.fundaro.zodiac.taurus.domain.enumeration.TenantFeature;
import com.fundaro.zodiac.taurus.domain.inventory.InventoryErasureStatus;
import com.fundaro.zodiac.taurus.service.TenantFeatureService;
import com.fundaro.zodiac.taurus.repository.inventory.InventoryAssignmentDecisionRepository;
import com.fundaro.zodiac.taurus.repository.inventory.InventoryAssignmentRepository;
import com.fundaro.zodiac.taurus.repository.inventory.InventoryErasureRequestRepository;
import com.fundaro.zodiac.taurus.repository.inventory.InventoryIssueReportRepository;
import com.fundaro.zodiac.taurus.repository.inventory.InventoryReturnRepository;
import com.fundaro.zodiac.taurus.repository.projection.InventoryErasureSummaryProjection;
import com.fundaro.zodiac.taurus.security.AuthoritiesConstants;
import com.fundaro.zodiac.taurus.service.dto.dashboard.DashboardOperationType;
import com.fundaro.zodiac.taurus.service.dto.dashboard.DashboardSeverity;
import com.fundaro.zodiac.taurus.service.dto.dashboard.OperationalItemDTO;
import com.fundaro.zodiac.taurus.service.signature.LoanSheetSignatureService;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AbstractAuthenticationToken;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class InventoryOperationProviderTest {

    private final LoanSheetSignatureService signatureService = mock(LoanSheetSignatureService.class);

    @Test
    void asksTheUserForTheSignaturesOfTheLoanSheetsAsForTheAcknowledgments() {
        when(signatureService.countAwaitingUser("member")).thenReturn(2L);

        List<OperationalItemDTO> items = provider().getOperations(context("member", AuthoritiesConstants.USER));

        assertThat(items).singleElement().satisfies(item -> {
            assertThat(item.type()).isEqualTo(DashboardOperationType.INVENTORY_SIGNATURE_REQUIRED);
            assertThat(item.severity()).isEqualTo(DashboardSeverity.WARNING);
            assertThat(item.count()).isEqualTo(2);
            assertThat(item.title()).isEqualTo("Firma richiesta");
            assertThat(item.description()).isEqualTo("2 atti dei fogli di affidamento attendono la tua firma.");
            assertThat(item.targetPath()).isEqualTo("/inventory?view=mine");
        });
    }

    @Test
    void asksAlsoTheAdministratorWhoSignsForTheAssociationAndShowsNothingWithoutActs() {
        when(signatureService.countAwaitingUser("admin")).thenReturn(1L);

        assertThat(provider().getOperations(context("admin", AuthoritiesConstants.ADMIN)))
            .extracting(OperationalItemDTO::description)
            .containsExactly("Un atto dei fogli di affidamento attende la tua firma.");
        assertThat(provider().getOperations(context("member", AuthoritiesConstants.USER))).isEmpty();
    }

    @Test
    void asksNoSignatureWhenTheTenantHasNotTheElectronicSignature() {
        when(signatureService.countAwaitingUser("member")).thenReturn(2L);
        TenantFeatureService features = mock(TenantFeatureService.class);
        when(features.isEnabled(TenantFeature.INVENTORY_SIGNATURE)).thenReturn(false);
        InventoryOperationProvider provider = provider();
        provider.setTenantFeatureService(features);

        assertThat(provider.getOperations(context("member", AuthoritiesConstants.USER))).isEmpty();
    }

    @Test
    void theManagersSeeTheErasuresWaitingForTheReturnWithoutPersonalData() {
        ZonedDateTime oldest = ZonedDateTime.now(ZoneId.of("Europe/Rome")).minusDays(5);
        InventoryErasureRequestRepository erasures = erasures(3, oldest);
        InventoryOperationProvider provider = provider();
        provider.setErasureRepository(erasures);

        for (String authority : List.of(AuthoritiesConstants.SUPER_ADMIN, AuthoritiesConstants.ADMIN, AuthoritiesConstants.BOARD)) {
            assertThat(provider.getOperations(context("manager", authority))).as(authority).singleElement().satisfies(item -> {
                assertThat(item.type()).isEqualTo(DashboardOperationType.INVENTORY_ERASURES_PENDING);
                assertThat(item.key()).isEqualTo("INVENTORY_ERASURES_PENDING");
                assertThat(item.severity()).isEqualTo(DashboardSeverity.WARNING);
                assertThat(item.count()).isEqualTo(3);
                assertThat(item.title()).isEqualTo("Cancellazioni in attesa di riconsegna");
                assertThat(item.description()).isEqualTo(
                    "La richiesta più vecchia è del " + DateTimeFormatter.ofPattern("dd/MM/yyyy").format(oldest) + "."
                );
                assertThat(item.dueAt()).isEqualTo(oldest);
                assertThat(item.actionLabel()).isEqualTo("Gestisci");
                assertThat(item.targetPath()).isEqualTo("/inventory?attention=erasure-requests");
            });
        }
    }

    @Test
    void anErasureBecomesDangerPastTheConfiguredDays() {
        ZonedDateTime now = ZonedDateTime.now(ZoneId.of("Europe/Rome"));
        InventoryOperationProvider provider = provider();

        provider.setErasureRepository(erasures(1, now.minusDays(20)));
        assertThat(provider.getOperations(context("admin", AuthoritiesConstants.ADMIN)).get(0).severity()).isEqualTo(DashboardSeverity.WARNING);
        assertThat(provider.getOperations(context("admin", AuthoritiesConstants.ADMIN)).get(0).description()).startsWith("La richiesta è del ");

        provider.setErasureRepository(erasures(1, now.minusDays(22)));
        assertThat(provider.getOperations(context("admin", AuthoritiesConstants.ADMIN)).get(0).severity()).isEqualTo(DashboardSeverity.DANGER);
    }

    @Test
    void membersTreasurersAndArchivistsDoNotReadTheErasures() {
        InventoryErasureRequestRepository erasures = mock(InventoryErasureRequestRepository.class);
        InventoryOperationProvider provider = provider();
        provider.setErasureRepository(erasures);

        for (String authority : List.of(AuthoritiesConstants.USER, AuthoritiesConstants.TREASURER, AuthoritiesConstants.ARCHIVIST)) {
            assertThat(provider.getOperations(context("member", authority))).as(authority).isEmpty();
        }
        verifyNoInteractions(erasures);
    }

    @Test
    void noPendingErasureProducesNoRow() {
        InventoryOperationProvider provider = provider();
        provider.setErasureRepository(erasures(0, null));

        assertThat(provider.getOperations(context("admin", AuthoritiesConstants.ADMIN))).isEmpty();
    }

    private static InventoryErasureRequestRepository erasures(long count, ZonedDateTime oldest) {
        InventoryErasureSummaryProjection summary = mock(InventoryErasureSummaryProjection.class);
        when(summary.getRequestCount()).thenReturn(count);
        when(summary.getOldestRequestedAt()).thenReturn(oldest);
        InventoryErasureRequestRepository repository = mock(InventoryErasureRequestRepository.class);
        when(repository.summarizeByStatus(InventoryErasureStatus.PENDING_INVENTORY_RESOLUTION)).thenReturn(summary);
        return repository;
    }

    private InventoryOperationProvider provider() {
        ApplicationProperties properties = new ApplicationProperties();
        properties.getInventory().getQr().setEnabled(false);
        InventoryOperationProvider provider = new InventoryOperationProvider(
            mock(InventoryAssignmentRepository.class),
            mock(InventoryAssignmentDecisionRepository.class),
            mock(InventoryReturnRepository.class),
            properties,
            mock(InventoryIssueReportRepository.class)
        );
        provider.setSignatureService(signatureService);
        return provider;
    }

    private static DashboardRequestContext context(String subject, String authority) {
        ZonedDateTime now = ZonedDateTime.now(ZoneId.of("Europe/Rome"));
        return new DashboardRequestContext(subject, Set.of(authority), now, now.getZone(), mock(AbstractAuthenticationToken.class));
    }
}
