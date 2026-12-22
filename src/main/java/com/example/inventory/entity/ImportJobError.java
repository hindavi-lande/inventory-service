package com.example.inventory.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "import_job_errors")
public class ImportJobError {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "job_id", nullable = false)
    private ImportJob job;

    @Column(name = "row_number")
    private Integer rowNumber;

    @Column(length = 128)
    private String sku;

    @Column(length = 4000, nullable = false)
    private String reasons;

    protected ImportJobError() {
    }

    public ImportJobError(ImportJob job, Integer rowNumber, String sku, List<String> reasons) {
        this.job = job;
        this.rowNumber = rowNumber;
        this.sku = sku;
        String joined = reasons == null ? "" : String.join("\n", reasons);
        if (joined.length() > 4000) {
            joined = joined.substring(0, 4000);
        }
        this.reasons = joined;
    }

    public UUID getId() {
        return id;
    }

    public ImportJob getJob() {
        return job;
    }

    public void setJob(ImportJob job) {
        this.job = job;
    }

    public Integer getRowNumber() {
        return rowNumber;
    }

    public String getSku() {
        return sku;
    }

    public String getReasons() {
        return reasons;
    }

    public List<String> getReasonList() {
        if (reasons == null || reasons.isEmpty()) {
            return List.of();
        }
        String[] parts = reasons.split("\n");
        List<String> list = new ArrayList<>(parts.length);
        for (String part : parts) {
            list.add(part);
        }
        return list;
    }
}
