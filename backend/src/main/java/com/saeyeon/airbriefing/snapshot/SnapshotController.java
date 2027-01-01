package com.saeyeon.airbriefing.snapshot;

import com.saeyeon.airbriefing.common.ApiException;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/v1/snapshots")
public class SnapshotController {
    public record SnapshotPage(List<SnapshotSummary> items, long total) {}
    public record SnapshotDetail(SnapshotSummary snapshot, List<SnapshotRow> rows) {}

    private final SnapshotRepository snapshots;

    public SnapshotController(SnapshotRepository snapshots) {
        this.snapshots = snapshots;
    }

    /** date는 한국 시간 기준 수집 날짜다. */
    @GetMapping
    public SnapshotPage list(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int limit,
            @RequestParam(defaultValue = "0") @Min(0) int offset) {
        return new SnapshotPage(snapshots.findPage(date, limit, offset), snapshots.count(date));
    }

    @GetMapping("/{snapshotId}")
    public SnapshotDetail detail(@PathVariable long snapshotId) {
        SnapshotSummary snapshot = snapshots.findById(snapshotId)
                .orElseThrow(() -> new ApiException("SNAPSHOT_NOT_FOUND", HttpStatus.NOT_FOUND));
        return new SnapshotDetail(snapshot, snapshots.findRows(snapshotId));
    }
}
