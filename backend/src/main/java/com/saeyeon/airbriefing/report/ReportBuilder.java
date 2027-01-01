package com.saeyeon.airbriefing.report;

import com.saeyeon.airbriefing.snapshot.SnapshotRow;
import com.saeyeon.airbriefing.snapshot.SnapshotSummary;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** DB 없이 계산만 한다. */
@Component
public class ReportBuilder {
    private static final int TOP_LIMIT = 5;
    private static final Set<String> BAD_GRADES = Set.of("나쁨", "매우나쁨");

    public Report build(SnapshotSummary current, List<SnapshotRow> rows,
                        SnapshotSummary previous, List<SnapshotRow> previousRows) {
        List<SnapshotRow> bad = rows.stream().filter(row -> isBad(row.grade())).toList();
        List<Report.BadDistrict> top = bad.stream()
                .sorted(Comparator.comparing(SnapshotRow::indexValue).reversed()
                        .thenComparing(SnapshotRow::districtName))
                .limit(TOP_LIMIT)
                .map(row -> new Report.BadDistrict(row.districtName(), row.grade(), row.indexValue()))
                .toList();
        return new Report(current.collectedAt(), current.acceptedRows(), current.rejectRate(),
                !bad.isEmpty(), bad.size(), top,
                previous == null ? null : compare(rows, previous.snapshotId(), previousRows));
    }

    /** '매우 나쁨'처럼 띄어 써도 같은 등급으로 본다. */
    private static boolean isBad(String grade) {
        return BAD_GRADES.contains(grade.replace(" ", ""));
    }

    /** 점검 등으로 빠진 구 때문에 평균이 흔들리지 않게 양쪽에 모두 있는 자치구만 비교한다. */
    private static Report.VsPrevious compare(List<SnapshotRow> rows, long previousId, List<SnapshotRow> previousRows) {
        Map<String, BigDecimal> before = previousRows.stream()
                .collect(Collectors.toMap(SnapshotRow::districtName, SnapshotRow::indexValue));
        List<BigDecimal> deltas = rows.stream().filter(row -> before.containsKey(row.districtName()))
                .map(row -> row.indexValue().subtract(before.get(row.districtName()))).toList();
        if (deltas.isEmpty()) return null;
        BigDecimal average = deltas.stream().reduce(BigDecimal.ZERO, BigDecimal::add)
                .divide(BigDecimal.valueOf(deltas.size()), 1, RoundingMode.HALF_UP);
        // 통합지수는 낮을수록 좋다
        String note = average.signum() < 0 ? "평균 지수 개선" : average.signum() > 0 ? "평균 지수 악화" : "평균 지수 변화 없음";
        return new Report.VsPrevious(previousId, average, note);
    }
}
