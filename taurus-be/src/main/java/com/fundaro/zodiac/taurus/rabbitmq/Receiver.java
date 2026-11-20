package com.fundaro.zodiac.taurus.rabbitmq;

import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import com.fundaro.zodiac.taurus.config.RabbitMQConfig;
import com.fundaro.zodiac.taurus.domain.enumeration.UploadFileStatusEnum;
import com.fundaro.zodiac.taurus.multitenancy.TenantContext;
import com.fundaro.zodiac.taurus.security.SecurityUtils;
import com.fundaro.zodiac.taurus.service.MediaService;
import com.fundaro.zodiac.taurus.service.QueueUploadFilesService;
import com.fundaro.zodiac.taurus.service.TracksService;
import com.fundaro.zodiac.taurus.service.dto.QueueUploadFilesDTO;
import com.fundaro.zodiac.taurus.service.dto.SheetsMusicDTO;
import com.fundaro.zodiac.taurus.service.dto.TracksDTO;
import com.fundaro.zodiac.taurus.service.impl.ImageTransformationService;
import com.fundaro.zodiac.taurus.service.impl.PdfProcessingService;
import com.fundaro.zodiac.taurus.service.impl.TenantStorageService;
import com.fundaro.zodiac.taurus.service.instrumentsuggestion.PdfInstrumentsOutcome;
import com.fundaro.zodiac.taurus.service.upload.UploadJobMetrics;
import com.fundaro.zodiac.taurus.utils.Converter;
import com.fundaro.zodiac.taurus.utils.pdf.ConvertedImage;
import com.fundaro.zodiac.taurus.utils.pdf.PdfAnnotations;
import org.apache.logging.log4j.util.Strings;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitHandler;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

@Service
// Un PDF alla volta: la conversione occupa un core per minuti e la memoria di una pagina a 300 DPI.
@RabbitListener(queues = RabbitMQConfig.queueNameListener, concurrency = "1")
public class Receiver {

    private final Logger log;
    private final QueueUploadFilesService queueUploadFilesService;
    private final TracksService tracksService;
    private final PdfProcessingService pdfProcessingService;
    private final TenantStorageService tenantStorageService;
    private final MediaService mediaService;
    private final ObjectMapper objectMapper;
    private final ImageTransformationService imageTransformationService;
    private final UploadJobMetrics metrics;
    private final PdfInstrumentsOutcome instrumentsOutcome;

    public Receiver(
        QueueUploadFilesService queueUploadFilesService,
        TracksService tracksService,
        PdfProcessingService pdfProcessingService,
        TenantStorageService tenantStorageService,
        MediaService mediaService,
        ImageTransformationService imageTransformationService,
        UploadJobMetrics metrics,
        PdfInstrumentsOutcome instrumentsOutcome
    ) {
        this.tracksService = tracksService;
        this.pdfProcessingService = pdfProcessingService;
        this.log = LoggerFactory.getLogger(Receiver.class);
        this.queueUploadFilesService = queueUploadFilesService;
        this.tenantStorageService = tenantStorageService;
        this.mediaService = mediaService;
        this.imageTransformationService = imageTransformationService;
        this.metrics = metrics;
        this.instrumentsOutcome = instrumentsOutcome;
        this.objectMapper = JsonMapper.builderWithJackson2Defaults().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
    }

    @RabbitHandler
    public void receive(byte[] message) throws IOException, ClassNotFoundException {
        UploadFilesPackage uploadFilesPackage = (UploadFilesPackage) Converter.bytesToObject(message);
        AbstractAuthenticationToken token = uploadFilesPackage.getAbstractAuthenticationToken();
        String tenantCode = SecurityUtils.getTenantIdFromAuthentication(token);
        if (tenantCode == null || tenantCode.isBlank()) {
            metrics.recordFailure(UploadJobMetrics.FailureReason.MISSING_TENANT);
            throw new IllegalArgumentException("Upload job message does not contain a tenant");
        }
        log.debug("Received upload job message: queueId={}, tenant={}", uploadFilesPackage.getQueueId(), tenantCode);

        try (TenantContext.Scope ignored = TenantContext.use(tenantCode)) {
            process(uploadFilesPackage, token, tenantCode);
        }
    }

    private void process(UploadFilesPackage uploadFilesPackage, AbstractAuthenticationToken token, String tenantCode) {
        QueueUploadFilesDTO upload = queueUploadFilesService.findOne(uploadFilesPackage.getQueueId(), token).orElse(null);
        if (upload == null) {
            metrics.recordFailure(UploadJobMetrics.FailureReason.MISSING_JOB);
            log.error("Could not find upload job {} in tenant {}", uploadFilesPackage.getQueueId(), tenantCode);
            return;
        }

        if (!queueUploadFilesService.transitionStatus(upload.getId(), UploadFileStatusEnum.TO_PROCESS, UploadFileStatusEnum.IN_PROGRESS, token)) {
            metrics.record(UploadJobMetrics.Operation.IGNORED);
            log.info("Ignoring upload job {} because it is no longer queued", upload.getId());
            return;
        }
        metrics.record(UploadJobMetrics.Operation.STARTED);
        long startedAt = System.nanoTime();
        try {
            TracksDTO track = tracksService.findOne(upload.getTrackId(), token)
                .orElseThrow(() -> new IllegalStateException("Track " + upload.getTrackId() + " not found"));

            PdfAnnotations annotations = parseAnnotations(upload.getDescription());
            MediaService.MediaContent source = mediaService.getContent(upload.getSourceMediaAssetId(), token);
            Path temporaryDirectory = tenantStorageService.createTemporaryDirectory(tenantCode, "pdf-processing");
            try {
                log.info("Converting uploaded media asset {} in tenant {}", upload.getSourceMediaAssetId(), tenantCode);
                List<ConvertedImage> images = Converter.pdfToImage(source.bytes(), source.fileName(), temporaryDirectory.toString(), annotations, imageTransformationService);
                if (images.isEmpty()) {
                    throw new IllegalStateException("Uploaded PDF did not produce any page");
                }

                List<SheetsMusicDTO> sheets = pdfProcessingService.buildSheets(source.bytes(), images, track, token);
                tracksService.appendScores(track.getId(), sheets, token);
                recordInstrumentsOutcome(upload.getId(), track, sheets, token);
                if (queueUploadFilesService.transitionStatus(upload.getId(), UploadFileStatusEnum.IN_PROGRESS, UploadFileStatusEnum.DONE, token)) {
                    metrics.record(UploadJobMetrics.Operation.COMPLETED);
                    metrics.recordDuration(System.nanoTime() - startedAt, UploadJobMetrics.Operation.COMPLETED);
                } else {
                    // Il recupero ha già chiuso il job credendo il worker fermo: le parti però ci sono,
                    // e un nuovo tentativo dell'utente le duplicherebbe. Va detto nei log.
                    metrics.record(UploadJobMetrics.Operation.LATE);
                    log.warn(
                        "Upload job {} in tenant {} finished after it had been closed: {} parts were created anyway",
                        upload.getId(),
                        tenantCode,
                        sheets.size()
                    );
                }
                log.info("Updated track with {} sheet music parts", sheets.size());
            } finally {
                tenantStorageService.deleteDirectoryIfManaged(tenantCode, temporaryDirectory);
            }
        } catch (Exception exception) {
            queueUploadFilesService.transitionStatus(upload.getId(), UploadFileStatusEnum.IN_PROGRESS, UploadFileStatusEnum.ERROR, token);
            metrics.record(UploadJobMetrics.Operation.FAILED);
            metrics.recordFailure(UploadJobMetrics.FailureReason.PROCESSING_FAILED);
            metrics.recordDuration(System.nanoTime() - startedAt, UploadJobMetrics.Operation.FAILED);
            log.error("Could not process upload job {} in tenant {}", upload.getId(), tenantCode, exception);
        }
    }

    /** The parts are already saved: a failure of the summary or of the notification must not fail the job. */
    private void recordInstrumentsOutcome(Long jobId, TracksDTO track, List<SheetsMusicDTO> sheets, AbstractAuthenticationToken token) {
        try {
            instrumentsOutcome.record(jobId, track, sheets, token);
        } catch (RuntimeException exception) {
            log.warn("Could not record how the parts of upload job {} matched the instruments", jobId, exception);
        }
    }

    private PdfAnnotations parseAnnotations(String description) {
        if (Strings.isBlank(description)) {
            return null;
        }
        try {
            PdfAnnotations annotations = objectMapper.readValue(description, PdfAnnotations.class);
            log.debug(
                "Parsed PDF annotations: {} excluded pages, {} crop regions",
                getSize(annotations.getExcludedPages()),
                getSize(annotations.getCropRegions())
            );
            return annotations;
        } catch (Exception exception) {
            log.warn("Could not parse PDF annotations, processing without: {}", exception.getMessage());
            return null;
        }
    }

    private <T> int getSize(List<T> list) {
        return list == null ? 0 : list.size();
    }
}
