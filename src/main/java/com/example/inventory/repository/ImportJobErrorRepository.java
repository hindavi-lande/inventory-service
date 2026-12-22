package com.example.inventory.repository;

import com.example.inventory.entity.ImportJobError;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface ImportJobErrorRepository extends JpaRepository<ImportJobError, UUID> {

    Page<ImportJobError> findByJobId(UUID jobId, Pageable pageable);

    List<ImportJobError> findByJobIdOrderByRowNumberAscIdAsc(UUID jobId);

    long countByJobId(UUID jobId);

    @Modifying
    @Query("delete from ImportJobError e where e.job.id = :jobId")
    void deleteByJobId(@Param("jobId") UUID jobId);
}
