package com.cvcompass.backend.ingestion.repository;

import com.cvcompass.backend.ingestion.entity.CvDocument;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CvDocumentRepository extends JpaRepository<CvDocument, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from CvDocument d where d.id = :id")
    Optional<CvDocument> lockById(@Param("id") Long id);

    @Query("select d.id from CvDocument d where d.batch.id = :batchId order by d.id")
    List<Long> idsByBatch(@Param("batchId") Long batchId, Pageable limit);
}
