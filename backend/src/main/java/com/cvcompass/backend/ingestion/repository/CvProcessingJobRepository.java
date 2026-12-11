package com.cvcompass.backend.ingestion.repository;

import com.cvcompass.backend.ingestion.entity.CvProcessingJob;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CvProcessingJobRepository extends JpaRepository<CvProcessingJob, Long> {
    @Query(
            "select count(j) > 0 from CvProcessingJob j where j.document.id = :documentId"
                    + " and j.status in (com.cvcompass.backend.ingestion.enums.JobStatus.PENDING,"
                    + " com.cvcompass.backend.ingestion.enums.JobStatus.PROCESSING)")
    boolean hasActive(@Param("documentId") Long documentId);

    @Query(
            "select coalesce(max(j.generation), 0) from CvProcessingJob j"
                    + " where j.document.id = :documentId")
    int maxGeneration(@Param("documentId") Long documentId);
}
