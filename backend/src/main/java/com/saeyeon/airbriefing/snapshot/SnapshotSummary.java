package com.saeyeon.airbriefing.snapshot;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

public record SnapshotSummary(long snapshotId, String measuredAt, OffsetDateTime collectedAt,
                              int totalRows, int acceptedRows, int rejectedRows, BigDecimal rejectRate) {
}
