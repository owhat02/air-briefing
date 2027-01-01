package com.saeyeon.airbriefing.report;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class ReportController {
    public record ReportRequest(@NotNull Long snapshotId) {}

    private final ReportJobService jobs;

    public ReportController(ReportJobService jobs) {
        this.jobs = jobs;
    }

    /** 새 작업이면 202, 기존 작업을 재사용하면 200. */
    @PostMapping("/reports")
    public ResponseEntity<ReportJobService.Requested> request(@Valid @RequestBody ReportRequest request) {
        ReportJobService.Requested job = jobs.request(request.snapshotId());
        return ResponseEntity.status(job.created() ? HttpStatus.ACCEPTED : HttpStatus.OK).body(job);
    }

    @GetMapping("/jobs/{jobId}")
    public ReportJob job(@PathVariable UUID jobId) {
        return jobs.find(jobId);
    }
}
