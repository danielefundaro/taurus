package com.fundaro.zodiac.taurus.service.dashboard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fundaro.zodiac.taurus.config.ApplicationProperties;
import com.fundaro.zodiac.taurus.domain.enumeration.UploadFileStatusEnum;
import com.fundaro.zodiac.taurus.repository.QueueUploadFilesRepository;
import com.fundaro.zodiac.taurus.repository.projection.FailedUploadTrackProjection;
import com.fundaro.zodiac.taurus.security.AuthoritiesConstants;
import com.fundaro.zodiac.taurus.service.dto.dashboard.DashboardDomain;
import com.fundaro.zodiac.taurus.service.dto.dashboard.DashboardOperationType;
import com.fundaro.zodiac.taurus.service.dto.dashboard.DashboardSeverity;
import com.fundaro.zodiac.taurus.service.dto.dashboard.OperationalItemDTO;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Date;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AbstractAuthenticationToken;

/**
 * I caricamenti di spartiti non riusciti: chi li vede, quale finestra si chiede al database e come si presenta la riga.
 * La selezione dei job (stato, archiviati, brani cancellati, finestra) è della query, verificata in
 * {@code OperationalDashboardIT}.
 */
class CatalogueOperationProviderTest {

    private final ZonedDateTime now = ZonedDateTime.of(2026, 11, 20, 10, 0, 0, 0, ZoneId.of("Europe/Rome"));
    private QueueUploadFilesRepository repository;
    private CatalogueOperationProvider provider;

    @BeforeEach
    void createProvider() {
        repository = mock(QueueUploadFilesRepository.class);
        provider = new CatalogueOperationProvider(repository, new ApplicationProperties());
    }

    @Test
    void theCatalogueManagersSeeTheTracksWithFailedUploads() {
        failedTracks(track(11, "Marcia trionfale", 2), track(7, "Inno", 1));

        for (String authority : List.of(
            AuthoritiesConstants.SUPER_ADMIN,
            AuthoritiesConstants.ADMIN,
            AuthoritiesConstants.BOARD,
            AuthoritiesConstants.ARCHIVIST
        )) {
            assertThat(provider.getOperations(context(authority))).as(authority).singleElement().satisfies(item -> {
                assertThat(item.type()).isEqualTo(DashboardOperationType.CATALOGUE_UPLOADS_FAILED);
                assertThat(item.key()).isEqualTo("CATALOGUE_UPLOADS_FAILED");
                assertThat(item.domain()).isEqualTo(DashboardDomain.CATALOGUE);
                assertThat(item.severity()).isEqualTo(DashboardSeverity.WARNING);
                assertThat(item.count()).isEqualTo(2);
                assertThat(item.relatedCount()).isEqualTo(3);
                assertThat(item.title()).isEqualTo("Caricamenti di spartiti non riusciti");
                assertThat(item.description()).isEqualTo("Il più recente riguarda il brano “Marcia trionfale”.");
                assertThat(item.dueAt()).isNull();
                assertThat(item.actionLabel()).isEqualTo("Rivedi caricamenti");
                assertThat(item.targetPath()).isEqualTo("/tracks?attention=upload-failed");
            });
        }
    }

    @Test
    void asksOnlyTheFailedJobsChangedInsideTheConfiguredWindow() {
        failedTracks(track(11, "Marcia trionfale", 1));

        OperationalItemDTO item = provider.getOperations(context(AuthoritiesConstants.ADMIN)).get(0);

        verify(repository).findFailedUploadTracks(UploadFileStatusEnum.ERROR, Date.from(now.minusDays(30).toInstant()));
        assertThat(item.description()).isEqualTo("Riguarda il brano “Marcia trionfale”.");
    }

    @Test
    void treasurersMembersAndExternalUsersRunNoQuery() {
        for (String authority : List.of(AuthoritiesConstants.TREASURER, AuthoritiesConstants.USER, AuthoritiesConstants.USER_EXTERNAL)) {
            assertThat(provider.getOperations(context(authority))).as(authority).isEmpty();
            assertThat(provider.attentionTrackIds(context(authority), CatalogueOperationProvider.UPLOAD_FAILED)).as(authority).contains(List.of());
        }
        verifyNoInteractions(repository);
    }

    @Test
    void noFailedUploadProducesNoRow() {
        failedTracks();

        assertThat(provider.getOperations(context(AuthoritiesConstants.ARCHIVIST))).isEmpty();
    }

    @Test
    void theTrackListReceivesTheSameTracksInTheOrderOfTheRow() {
        failedTracks(track(11, "Marcia trionfale", 2), track(7, "Inno", 1));

        assertThat(provider.attentionTrackIds(context(AuthoritiesConstants.ARCHIVIST), "upload-failed")).contains(List.of(11L, 7L));
        assertThat(provider.attentionTrackIds(context(AuthoritiesConstants.ARCHIVIST), "event-preparation")).isEmpty();
        verify(repository).findFailedUploadTracks(eq(UploadFileStatusEnum.ERROR), any());
    }

    private void failedTracks(FailedUploadTrackProjection... values) {
        when(repository.findFailedUploadTracks(any(), any())).thenReturn(List.of(values));
    }

    private FailedUploadTrackProjection track(long id, String name, long jobs) {
        FailedUploadTrackProjection value = mock(FailedUploadTrackProjection.class);
        when(value.getTrackId()).thenReturn(id);
        when(value.getTrackName()).thenReturn(name);
        when(value.getJobCount()).thenReturn(jobs);
        when(value.getLastFailure()).thenReturn(Date.from(now.minusHours(id).toInstant()));
        return value;
    }

    private DashboardRequestContext context(String authority) {
        return new DashboardRequestContext("subject", Set.of(authority), now, now.getZone(), mock(AbstractAuthenticationToken.class));
    }
}
