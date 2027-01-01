package com.saeyeon.airbriefing.snapshot;

import java.math.BigDecimal;

public record SnapshotRow(String districtName, String measuredAt, String grade, BigDecimal indexValue,
                          BigDecimal pm10, BigDecimal pm25, BigDecimal o3, BigDecimal no2,
                          BigDecimal co, BigDecimal so2, String pollutant) {
}
