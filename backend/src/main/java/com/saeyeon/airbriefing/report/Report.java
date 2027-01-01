package com.saeyeon.airbriefing.report;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/** reports.payload에 JSON으로 저장되는 브리핑 내용. */
public record Report(OffsetDateTime collectedAt, int acceptedRows, BigDecimal rejectRate,
                     boolean warning, int warningCount, List<BadDistrict> badDistrictsTop, VsPrevious vsPrevious) {

    public record BadDistrict(String districtName, String grade, BigDecimal indexValue) {}

    public record VsPrevious(long previousSnapshotId, BigDecimal indexDeltaAvg, String note) {}
}
