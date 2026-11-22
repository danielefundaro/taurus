package com.fundaro.zodiac.taurus.service.dashboard;

import com.fundaro.zodiac.taurus.config.ApplicationProperties;
import com.fundaro.zodiac.taurus.domain.enumeration.UploadFileStatusEnum;
import com.fundaro.zodiac.taurus.repository.QueueUploadFilesRepository;
import com.fundaro.zodiac.taurus.repository.projection.FailedUploadTrackProjection;
import com.fundaro.zodiac.taurus.security.RoleGroups;
import com.fundaro.zodiac.taurus.service.dto.dashboard.DashboardDomain;
import com.fundaro.zodiac.taurus.service.dto.dashboard.DashboardOperationType;
import com.fundaro.zodiac.taurus.service.dto.dashboard.DashboardSeverity;
import com.fundaro.zodiac.taurus.service.dto.dashboard.OperationalItemDTO;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The music catalogue on the dashboard: the score uploads that did not succeed. The catalogue does not depend on a
 * tenant feature, so the row only depends on the role.
 */
@Service
public class CatalogueOperationProvider implements DashboardOperationProvider {

    /** The value of {@code attention} that opens the track list on the tracks counted here. */
    public static final String UPLOAD_FAILED = "upload-failed";

    private final QueueUploadFilesRepository repository;
    private final ApplicationProperties.DashboardProperties properties;

    public CatalogueOperationProvider(QueueUploadFilesRepository repository, ApplicationProperties applicationProperties) {
        this.repository = repository;
        this.properties = applicationProperties.getDashboard();
    }

    @Override
    public DashboardDomain domain() {
        return DashboardDomain.CATALOGUE;
    }

    @Override
    @Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
    public List<OperationalItemDTO> getOperations(DashboardRequestContext context) {
        if (!context.hasAnyAuthority(RoleGroups.catalogueManagers())) return List.of();
        List<FailedUploadTrackProjection> tracks = failedTracks(context);
        if (tracks.isEmpty()) return List.of();
        long jobs = tracks.stream().mapToLong(FailedUploadTrackProjection::getJobCount).sum();
        String latest = tracks.getFirst().getTrackName();
        return List.of(
            new OperationalItemDTO(
                DashboardOperationType.CATALOGUE_UPLOADS_FAILED.name(),
                DashboardOperationType.CATALOGUE_UPLOADS_FAILED,
                DashboardDomain.CATALOGUE,
                DashboardSeverity.WARNING,
                tracks.size(),
                jobs,
                "Caricamenti di spartiti non riusciti",
                (tracks.size() == 1 ? "Riguarda il brano “" : "Il più recente riguarda il brano “") + latest + "”.",
                null,
                "Rivedi caricamenti",
                "/tracks?attention=" + UPLOAD_FAILED
            )
        );
    }

    /** The tracks counted by the row, most recent failure first, for the track list opened from the dashboard. */
    @Transactional(readOnly = true)
    public Optional<List<Long>> attentionTrackIds(DashboardRequestContext context, String attention) {
        if (!UPLOAD_FAILED.equals(attention)) return Optional.empty();
        if (!context.hasAnyAuthority(RoleGroups.catalogueManagers())) return Optional.of(List.of());
        return Optional.of(failedTracks(context).stream().map(FailedUploadTrackProjection::getTrackId).toList());
    }

    private List<FailedUploadTrackProjection> failedTracks(DashboardRequestContext context) {
        Date since = Date.from(context.generatedAt().minusDays(properties.getUploadFailureLookBackDays()).toInstant());
        return repository.findFailedUploadTracks(UploadFileStatusEnum.ERROR, since);
    }
}
