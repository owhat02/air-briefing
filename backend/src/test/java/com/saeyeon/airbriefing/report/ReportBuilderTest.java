package com.saeyeon.airbriefing.report;

import com.saeyeon.airbriefing.snapshot.SnapshotRow;
import com.saeyeon.airbriefing.snapshot.SnapshotSummary;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class ReportBuilderTest {
    private final ReportBuilder builder = new ReportBuilder();

    private static SnapshotSummary snapshot(long id) {
        return new SnapshotSummary(id, "202612161400", OffsetDateTime.parse("2026-12-16T14:05:00+09:00"),
                25, 24, 1, new BigDecimal("0.0400"));
    }

    private static SnapshotRow row(String district, String grade, int index) {
        return new SnapshotRow(district, "202612161400", grade, BigDecimal.valueOf(index),
                null, null, null, null, null, null, null);
    }

    @Test
    void 나쁨_이상인_구만_경고로_세고_지수가_높은_순으로_보여준다() {
        Report report = builder.build(snapshot(1), List.of(row("중구", "보통", 100), row("강남구", "나쁨", 101),
                row("마포구", "매우나쁨", 260), row("영등포구", "매우 나쁨", 251)), null, List.of());

        assertThat(report.warning()).isTrue();
        assertThat(report.warningCount()).isEqualTo(3);
        assertThat(report.badDistrictsTop()).extracting(Report.BadDistrict::districtName)
                .containsExactly("마포구", "영등포구", "강남구");
        assertThat(report.vsPrevious()).isNull();
    }

    @Test
    void 나쁜_구가_없으면_경고가_꺼진다() {
        Report report = builder.build(snapshot(1), List.of(row("중구", "보통", 100)), null, List.of());

        assertThat(report.warning()).isFalse();
        assertThat(report.warningCount()).isZero();
        assertThat(report.badDistrictsTop()).isEmpty();
    }

    @Test
    void 상위_목록은_5개까지지만_경고_건수는_전체를_센다() {
        List<SnapshotRow> rows = IntStream.range(0, 7).mapToObj(i -> row("구" + i, "나쁨", 110 + i)).toList();

        Report report = builder.build(snapshot(1), rows, null, List.of());

        assertThat(report.warningCount()).isEqualTo(7);
        assertThat(report.badDistrictsTop()).extracting(Report.BadDistrict::districtName)
                .containsExactly("구6", "구5", "구4", "구3", "구2");
    }

    @Test
    void 직전_대비는_양쪽에_모두_있는_자치구만_비교한다() {
        Report report = builder.build(snapshot(2),
                List.of(row("중구", "보통", 60), row("강남구", "보통", 70), row("송파구", "보통", 95)),
                snapshot(1), List.of(row("중구", "보통", 65), row("강남구", "보통", 72), row("마포구", "좋음", 10)));

        // (-5 + -2) / 2 = -3.5, 송파구와 마포구는 한쪽에만 있어 제외
        assertThat(report.vsPrevious().previousSnapshotId()).isEqualTo(1);
        assertThat(report.vsPrevious().indexDeltaAvg()).isEqualByComparingTo("-3.5");
        assertThat(report.vsPrevious().note()).isEqualTo("평균 지수 개선");
    }

    @Test
    void 공통_자치구가_없으면_비교하지_않는다() {
        Report report = builder.build(snapshot(2), List.of(row("중구", "보통", 60)),
                snapshot(1), List.of(row("마포구", "좋음", 10)));

        assertThat(report.vsPrevious()).isNull();
    }
}
