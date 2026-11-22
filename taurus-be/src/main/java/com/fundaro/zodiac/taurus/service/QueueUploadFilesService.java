package com.fundaro.zodiac.taurus.service;

import com.fundaro.zodiac.taurus.domain.QueueUploadFiles;
import com.fundaro.zodiac.taurus.domain.criteria.QueueUploadFilesCriteria;
import com.fundaro.zodiac.taurus.domain.enumeration.UploadFileStatusEnum;
import com.fundaro.zodiac.taurus.service.dto.QueueUploadFilesDTO;
import org.springframework.security.authentication.AbstractAuthenticationToken;

import java.util.List;

/**
 * Service Interface for managing {@link QueueUploadFiles}.
 */
public interface QueueUploadFilesService extends CommonOpenSearchService<QueueUploadFiles, QueueUploadFilesDTO, QueueUploadFilesCriteria> {
    QueueUploadFilesDTO saveStream(QueueUploadFilesDTO dto, AbstractAuthenticationToken abstractAuthenticationToken);

    List<QueueUploadFilesDTO> findByTrackId(Long trackId);

    boolean transitionStatus(
        Long id,
        UploadFileStatusEnum expected,
        UploadFileStatusEnum target,
        AbstractAuthenticationToken abstractAuthenticationToken
    );

    /**
     * Fails, in a transaction of its own, a committed job whose message could not be published: the user can retry it.
     */
    void markUnpublished(Long id, AbstractAuthenticationToken abstractAuthenticationToken);

    /** Archives a failed job, only if it is still in {@code ERROR}: {@code false} when its state changed meanwhile. */
    boolean archiveFailed(Long id, AbstractAuthenticationToken abstractAuthenticationToken);
}
