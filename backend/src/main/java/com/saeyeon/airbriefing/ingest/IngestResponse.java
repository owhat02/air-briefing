package com.saeyeon.airbriefing.ingest;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

public record IngestResponse(long snapshotId, OffsetDateTime collectedAt, int totalRows,
                             int acceptedRows, int rejectedRows, BigDecimal rejectRate) {
}
