package com.saeyeon.airbriefing.ingest;

import com.saeyeon.airbriefing.support.AirPayloads;
import com.saeyeon.airbriefing.support.PostgresTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static com.saeyeon.airbriefing.support.AirPayloads.row;
import static com.saeyeon.airbriefing.support.AirPayloads.validRows;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IngestServiceTest extends PostgresTestBase {
    @Autowired
    IngestService ingestService;

    private int count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class);
    }

    @Test
    void 정상_응답_25개_자치구를_스냅샷으로_저장한다() {
        SEOUL.reply(200, AirPayloads.ok(validRows()));

        IngestResponse response = ingestService.ingest();

        assertThat(response.totalRows()).isEqualTo(25);
        assertThat(response.acceptedRows()).isEqualTo(25);
        assertThat(response.rejectedRows()).isZero();
        assertThat(response.rejectRate()).isEqualByComparingTo("0");
        assertThat(count("snapshots")).isEqualTo(1);
        assertThat(count("snapshot_rows")).isEqualTo(25);
        assertThat(SEOUL.lastPath()).isEqualTo("/test-key/json/ListAirQualityByDistrictService/1/25");

        Map<String, Object> saved = jdbc.queryForMap(
                "SELECT grade, index_value, pm10, o3 FROM snapshot_rows WHERE district_name = '강남구'");
        assertThat(saved.get("grade")).isEqualTo("보통");
        assertThat((BigDecimal) saved.get("index_value")).isEqualByComparingTo("62");
        assertThat((BigDecimal) saved.get("o3")).isEqualByComparingTo("0.021");
    }

    @Test
    void 필수값_누락_하이픈_숫자오류_중복_행은_탈락으로_센다() {
        List<Map<String, String>> rows = new java.util.ArrayList<>(validRows().subList(0, 21));
        Map<String, String> blankDistrict = row(" ", 50);
        Map<String, String> dashIndex = row("서초구", 50);
        dashIndex.put("CAI", "-");
        Map<String, String> badNumber = row("강남구", 50);
        badNumber.put("PM", "12a");
        Map<String, String> missingGrade = row("송파구", 50);
        missingGrade.remove("CAI_GRD");
        Map<String, String> duplicate = row("종로구", 99);
        Map<String, String> optionalDash = row("강동구", 55);
        optionalDash.put("FPM", "-");
        rows.addAll(List.of(blankDistrict, dashIndex, badNumber, missingGrade, duplicate, optionalDash));
        SEOUL.reply(200, AirPayloads.ok(rows));

        IngestResponse response = ingestService.ingest();

        // 27행 중 정상 21 + 선택값만 '-'인 강동구 1 = 22, 탈락 5
        assertThat(response.totalRows()).isEqualTo(27);
        assertThat(response.acceptedRows()).isEqualTo(22);
        assertThat(response.rejectedRows()).isEqualTo(5);
        assertThat(response.rejectRate()).isEqualByComparingTo("0.1852");

        Map<String, Object> snapshot = jdbc.queryForMap("SELECT * FROM snapshots");
        assertThat(snapshot.get("total_rows")).isEqualTo(27);
        assertThat(snapshot.get("rejected_rows")).isEqualTo(5);
        assertThat(snapshot.get("raw_result_code")).isEqualTo("INFO-000");
        // 중복은 처음 들어온 종로구 값을 남긴다
        assertThat(jdbc.queryForObject(
                "SELECT index_value FROM snapshot_rows WHERE district_name = '종로구'", BigDecimal.class))
                .isEqualByComparingTo("40");
        assertThat(jdbc.queryForObject(
                "SELECT pm25 FROM snapshot_rows WHERE district_name = '강동구'", BigDecimal.class)).isNull();
    }

    @Test
    void 유효한_행이_하나도_없으면_422로_끝내고_아무것도_저장하지_않는다() {
        Map<String, String> bad = row("중구", 50);
        bad.put("CAI", "");
        SEOUL.reply(200, AirPayloads.ok(List.of(bad)));

        assertThatThrownBy(() -> ingestService.ingest())
                .isInstanceOfSatisfying(IngestException.class, e -> {
                    assertThat(e.code()).isEqualTo("NO_VALID_ROWS");
                    assertThat(e.status()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
                });
        assertThat(count("snapshots")).isZero();
    }

    @Test
    void 다음_측정분은_기존_스냅샷을_덮어쓰지_않고_새로_쌓는다() {
        SEOUL.reply(200, AirPayloads.ok(validRows("202612161400")))
             .reply(200, AirPayloads.ok(validRows("202612161500")));

        IngestResponse first = ingestService.ingest();
        IngestResponse second = ingestService.ingest();

        assertThat(first.created()).isTrue();
        assertThat(second.created()).isTrue();
        assertThat(second.snapshotId()).isNotEqualTo(first.snapshotId());
        assertThat(second.measuredAt()).isEqualTo("202612161500");
        assertThat(count("snapshots")).isEqualTo(2);
        assertThat(count("snapshot_rows")).isEqualTo(50);
    }

    @Test
    void 같은_측정분을_다시_수집하면_저장하지_않고_기존_스냅샷을_돌려준다() {
        SEOUL.reply(200, AirPayloads.ok(validRows())).reply(200, AirPayloads.ok(validRows()));

        IngestResponse first = ingestService.ingest();
        IngestResponse again = ingestService.ingest();

        assertThat(first.created()).isTrue();
        assertThat(again.created()).isFalse();
        assertThat(again.snapshotId()).isEqualTo(first.snapshotId());
        assertThat(again.acceptedRows()).isEqualTo(25);
        assertThat(count("snapshots")).isEqualTo(1);
        assertThat(count("snapshot_rows")).isEqualTo(25);
    }

    @Test
    void 같은_측정분이라도_값이_정정되면_새_스냅샷으로_남긴다() {
        List<Map<String, String>> corrected = validRows();
        corrected.get(0).put("PM", "41");
        SEOUL.reply(200, AirPayloads.ok(validRows())).reply(200, AirPayloads.ok(corrected));

        IngestResponse first = ingestService.ingest();
        IngestResponse second = ingestService.ingest();

        assertThat(second.created()).isTrue();
        assertThat(second.measuredAt()).isEqualTo(first.measuredAt());
        assertThat(count("snapshots")).isEqualTo(2);
        assertThat(jdbc.queryForList(
                "SELECT pm10 FROM snapshot_rows WHERE district_name = '종로구' ORDER BY snapshot_id", BigDecimal.class))
                .extracting(BigDecimal::toPlainString).containsExactly("38.00", "41.00");
    }

    @Test
    void 숫자_표기만_다르면_같은_내용으로_본다() {
        List<Map<String, String>> sameValue = validRows();
        sameValue.forEach(r -> r.put("CBMX", "0.50"));
        SEOUL.reply(200, AirPayloads.ok(validRows())).reply(200, AirPayloads.ok(sameValue));

        ingestService.ingest();
        IngestResponse again = ingestService.ingest();

        assertThat(again.created()).isFalse();
        assertThat(count("snapshots")).isEqualTo(1);
    }

    @Test
    void 측정_시각이_섞이면_가장_늦은_시각을_스냅샷_측정_시각으로_쓴다() {
        List<Map<String, String>> rows = validRows("202612161500");
        rows.get(3).put("MSRMT_YMD", "202612161400");
        SEOUL.reply(200, AirPayloads.ok(rows));

        IngestResponse response = ingestService.ingest();

        assertThat(response.measuredAt()).isEqualTo("202612161500");
        assertThat(jdbc.queryForObject("SELECT measured_at_raw FROM snapshots", String.class)).isEqualTo("202612161500");
    }

    @Test
    void 서버_오류는_3번까지_재시도한다() {
        SEOUL.reply(500, "{}").reply(503, "{}").reply(200, AirPayloads.ok(validRows()));

        IngestResponse response = ingestService.ingest();

        assertThat(response.acceptedRows()).isEqualTo(25);
        assertThat(SEOUL.hits()).isEqualTo(3);
    }

    @Test
    void 서버_오류가_3번_이어지면_원천_오류로_끝낸다() {
        SEOUL.reply(500, "{}").reply(500, "{}").reply(500, "{}");

        assertThatThrownBy(() -> ingestService.ingest())
                .isInstanceOfSatisfying(IngestException.class,
                        e -> assertThat(e.code()).isEqualTo("SEOUL_API_ERROR"));
        assertThat(SEOUL.hits()).isEqualTo(3);
        assertThat(count("snapshots")).isZero();
    }

    @Test
    void HTTP_401은_재시도하지_않고_인증_오류로_끝낸다() {
        SEOUL.reply(401, "{}");

        assertThatThrownBy(() -> ingestService.ingest())
                .isInstanceOfSatisfying(IngestException.class,
                        e -> assertThat(e.code()).isEqualTo("SEOUL_AUTH_ERROR"));
        assertThat(SEOUL.hits()).isEqualTo(1);
    }

    @Test
    void 인증키가_틀리면_서울시가_주는_INFO_100을_인증_오류로_돌려준다() {
        SEOUL.reply(200, AirPayloads.topLevelResult("INFO-100", "인증키가 유효하지 않습니다."));

        assertThatThrownBy(() -> ingestService.ingest())
                .isInstanceOfSatisfying(IngestException.class,
                        e -> assertThat(e.code()).isEqualTo("SEOUL_AUTH_ERROR"));
        assertThat(count("snapshots")).isZero();
    }

    @Test
    void 측정값만_점검중이면_null로_저장하고_행은_남긴다() {
        List<Map<String, String>> rows = new java.util.ArrayList<>(validRows());
        rows.get(0).put("PM", "점검중");
        rows.get(0).put("FPM", "점검중");
        SEOUL.reply(200, AirPayloads.ok(rows));

        IngestResponse response = ingestService.ingest();

        assertThat(response.acceptedRows()).isEqualTo(25);
        Map<String, Object> saved = jdbc.queryForMap(
                "SELECT pm10, pm25, index_value FROM snapshot_rows WHERE district_name = '종로구'");
        assertThat(saved.get("pm10")).isNull();
        assertThat(saved.get("pm25")).isNull();
        assertThat((BigDecimal) saved.get("index_value")).isEqualByComparingTo("40");
    }

    @Test
    void 통합지수까지_점검중이면_필수값_누락으로_탈락한다() {
        List<Map<String, String>> rows = new java.util.ArrayList<>(validRows());
        rows.get(0).put("CAI", "점검중");
        SEOUL.reply(200, AirPayloads.ok(rows));

        IngestResponse response = ingestService.ingest();

        assertThat(response.acceptedRows()).isEqualTo(24);
        assertThat(response.rejectedRows()).isEqualTo(1);
    }

    @Test
    void 실제_응답_샘플_20261216을_그대로_처리한다() throws Exception {
        String body = new String(getClass().getResourceAsStream("/fixtures/seoul_air_20261216_2200.json").readAllBytes(),
                java.nio.charset.StandardCharsets.UTF_8);
        SEOUL.reply(200, body);

        IngestResponse response = ingestService.ingest();

        // 성북구·양천구: 통합지수(CAI)와 등급이 빈 값으로 와서 탈락
        assertThat(response.totalRows()).isEqualTo(25);
        assertThat(response.acceptedRows()).isEqualTo(23);
        assertThat(response.rejectedRows()).isEqualTo(2);
        assertThat(jdbc.queryForList("SELECT district_name FROM snapshot_rows", String.class))
                .doesNotContain("성북구", "양천구").contains("종로구", "강남구");
    }

    @Autowired
    IngestController ingestController;

    @Test
    void 새_스냅샷은_201_이미_있는_측정분은_200으로_응답한다() {
        SEOUL.reply(200, AirPayloads.ok(validRows())).reply(200, AirPayloads.ok(validRows()));

        assertThat(ingestController.ingest().getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(ingestController.ingest().getStatusCode()).isEqualTo(HttpStatus.OK);
    }
}
