package com.cvcompass.backend.ingestion.service;

import com.cvcompass.backend.ingestion.config.BatchProperties;
import com.cvcompass.backend.ingestion.dto.OcrBatchRerun;
import com.cvcompass.backend.ingestion.dto.OcrRerun;
import com.cvcompass.backend.ingestion.exception.BatchNotFoundException;
import com.cvcompass.backend.ingestion.exception.DocumentNotFoundException;
import com.cvcompass.backend.ingestion.exception.OcrRerunException;
import com.cvcompass.backend.ingestion.repository.CvDocumentRepository;
import com.cvcompass.backend.ingestion.repository.CvImportBatchRepository;
import com.cvcompass.backend.ingestion.repository.CvProcessingJobRepository;
import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Queues a new OCR generation; never touches existing PDFs, jobs, attempts or extractions. */
@Service
public class OcrRerunService {
    private final CvDocumentRepository documents;
    private final CvImportBatchRepository batches;
    private final CvProcessingJobRepository jobs;
    private final OcrEnqueueService enqueue;
    private final TransactionTemplate transaction;

    public OcrRerunService(
            CvDocumentRepository documents,
            CvImportBatchRepository batches,
            CvProcessingJobRepository jobs,
            OcrEnqueueService enqueue,
            PlatformTransactionManager transactions) {
        this.documents = documents;
        this.batches = batches;
        this.jobs = jobs;
        this.enqueue = enqueue;
        this.transaction = new TransactionTemplate(transactions);
    }

    public OcrRerun rerun(long documentId) {
        Attempt attempt = attempt(documentId);
        if (attempt.job().isPresent()) return attempt.job().get();
        throw new OcrRerunException(409, attempt.active() ? "OCR_JOB_ACTIVE" : "OCR_NOT_ADMITTED");
    }

    public OcrBatchRerun rerunBatch(long batchId) {
        if (!batches.existsById(batchId)) throw new BatchNotFoundException();
        var ids = documents.idsByBatch(batchId, PageRequest.of(0, BatchProperties.MAX_FILES + 1));
        if (ids.size() > BatchProperties.MAX_FILES)
            throw new OcrRerunException(400, "BATCH_TOO_LARGE");
        int queued = 0, active = 0, notAdmitted = 0;
        for (long id : ids) {
            Attempt attempt;
            try {
                attempt = attempt(id);
            } catch (DocumentNotFoundException deleted) {
                continue;
            }
            if (attempt.job().isPresent()) queued++;
            else if (attempt.active()) active++;
            else notAdmitted++;
        }
        return new OcrBatchRerun(queued + active + notAdmitted, queued, active, notAdmitted);
    }

    private static final class Attempt {
        private final Optional<OcrRerun> job;
        private final boolean active;

        private Attempt(Optional<OcrRerun> job, boolean active) {
            this.job = job;
            this.active = active;
        }

        private Optional<OcrRerun> job() {
            return job;
        }

        private boolean active() {
            return active;
        }
    }

    /** One transaction per document so one conflict never rolls back the others. */
    private Attempt attempt(long documentId) {
        try {
            return transaction.execute(status -> locked(documentId));
        } catch (DataIntegrityViolationException raced) {
            // UQ_OCR_ACTIVE_DOCUMENT is the last guard when another writer queued first;
            // any other integrity failure is a real error and must surface.
            if (!activeJobConflict(raced)) throw raced;
            return new Attempt(Optional.empty(), true);
        }
    }

    private static boolean activeJobConflict(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            String name = null;
            if (cause instanceof java.sql.SQLException sql && "23505".equals(sql.getSQLState()))
                name = postgresConstraint(sql);
            else if (cause instanceof org.hibernate.exception.ConstraintViolationException v)
                name = v.getConstraintName();
            if (name != null
                    && (name.contains("UQ_OCR_ACTIVE_DOCUMENT")
                            || name.contains("UQ_OCR_JOB_GENERATION"))) return true;
        }
        return false;
    }

    // The driver is runtime-only, so read the locale-independent constraint field reflectively.
    private static String postgresConstraint(java.sql.SQLException sql) {
        try {
            Object message = sql.getClass().getMethod("getServerErrorMessage").invoke(sql);
            return message == null
                    ? null
                    : (String) message.getClass().getMethod("getConstraint").invoke(message);
        } catch (ReflectiveOperationException | RuntimeException notPostgres) {
            return null;
        }
    }

    private Attempt locked(long documentId) {
        var document = documents.lockById(documentId).orElseThrow(DocumentNotFoundException::new);
        if (jobs.hasActive(documentId)) return new Attempt(Optional.empty(), true);
        int generation = jobs.maxGeneration(documentId) + 1;
        var job = enqueue.enqueueRerun(document, generation);
        return new Attempt(job.map(created -> new OcrRerun(created.getId(), generation)), false);
    }
}
