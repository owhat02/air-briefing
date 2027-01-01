package com.saeyeon.airbriefing.ingest;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * created=false 이면 같은 측정분·같은 내용의 스냅샷이 이미 있어 새로 저장하지 않고 기존 스냅샷을 돌려준 것이다.
 */
public record IngestResponse(long snapshotId, boolean created, String measuredAt, OffsetDateTime collectedAt,
                             int totalRows, int acceptedRows, int rejectedRows, BigDecimal rejectRate) {
}
