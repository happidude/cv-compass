package com.cvcompass.backend.ingestion.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.cvcompass.backend.ingestion.entity.CvDocument;
import com.cvcompass.backend.ingestion.exception.OcrRerunException;
import com.cvcompass.backend.ingestion.repository.CvDocumentRepository;
import com.cvcompass.backend.ingestion.repository.CvImportBatchRepository;
import com.cvcompass.backend.ingestion.repository.CvProcessingJobRepository;
import java.sql.SQLException;
import java.util.Optional;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;

class OcrRerunServiceTests {
    private final CvDocumentRepository documents = mock(CvDocumentRepository.class);
    private final CvProcessingJobRepository jobs = mock(CvProcessingJobRepository.class);
    private final OcrEnqueueService enqueue = mock(OcrEnqueueService.class);
    private final OcrRerunService service =
            new OcrRerunService(
                    documents,
                    mock(CvImportBatchRepository.class),
                    jobs,
                    enqueue,
                    mock(PlatformTransactionManager.class));

    private void violation(String constraint) {
        when(documents.lockById(7L)).thenReturn(Optional.of(new CvDocument()));
        when(enqueue.enqueueRerun(any(), anyInt()))
                .thenThrow(
                        new DataIntegrityViolationException(
                                "synthetic",
                                new ConstraintViolationException(
                                        "synthetic",
                                        new SQLException("synthetic"),
                                        "insert",
                                        constraint)));
    }

    @Test
    void activeDocumentUniqueViolationBecomesConflict() {
        violation("UQ_OCR_ACTIVE_DOCUMENT");
        assertThatThrownBy(() -> service.rerun(7L))
                .isInstanceOfSatisfying(
                        OcrRerunException.class,
                        e -> {
                            assertThat(e.status()).isEqualTo(409);
                            assertThat(e.getMessage()).isEqualTo("OCR_JOB_ACTIVE");
                        });
    }

    @Test
    void otherIntegrityFailuresAreNotHiddenAsConflicts() {
        violation("FK_SOMETHING_ELSE");
        assertThatThrownBy(() -> service.rerun(7L))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
