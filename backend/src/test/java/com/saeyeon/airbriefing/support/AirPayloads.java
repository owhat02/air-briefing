package com.saeyeon.airbriefing.support;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** 서울시 ListAirQualityByDistrictService 응답 모양을 흉내 낸 테스트 데이터. */
public final class AirPayloads {
    public static final List<String> DISTRICTS = List.of(
            "종로구", "중구", "용산구", "성동구", "광진구", "동대문구", "중랑구", "성북구", "강북구", "도봉구",
            "노원구", "은평구", "서대문구", "마포구", "양천구", "강서구", "구로구", "금천구", "영등포구", "동작구",
            "관악구", "서초구", "강남구", "송파구", "강동구");

    private AirPayloads() {}

    /** 정상 측정값 한 행. 필요한 필드만 덮어써서 오류 행을 만든다. */
    public static Map<String, String> row(String district, int index) {
        Map<String, String> row = new LinkedHashMap<>();
        row.put("MSRMT_YMD", "202612161400");
        row.put("MSRSTN_PBADMS_CD", "111123");
        row.put("MSRSTN_NM", district);
        row.put("CAI", String.valueOf(index));
        row.put("CAI_GRD", index <= 50 ? "좋음" : "보통");
        row.put("CRST_SBSTN", "PM-2.5");
        row.put("NTDX", "0.032");
        row.put("OZON", "0.021");
        row.put("CBMX", "0.5");
        row.put("SPDX", "0.003");
        row.put("PM", "38");
        row.put("FPM", "21");
        return row;
    }

    public static List<Map<String, String>> validRows() {
        List<Map<String, String>> rows = new ArrayList<>();
        for (int i = 0; i < DISTRICTS.size(); i++) {
            rows.add(row(DISTRICTS.get(i), 40 + i));
        }
        return rows;
    }

    /** 측정 시각만 바꾼 25개 구 정상 데이터 (예: 다음 시간 측정분). */
    public static List<Map<String, String>> validRows(String measuredAt) {
        List<Map<String, String>> rows = validRows();
        rows.forEach(r -> r.put("MSRMT_YMD", measuredAt));
        return rows;
    }

    public static String ok(List<Map<String, String>> rows) {
        String body = rows.stream().map(AirPayloads::json).collect(Collectors.joining(","));
        return "{\"ListAirQualityByDistrictService\":{\"list_total_count\":" + rows.size()
                + ",\"RESULT\":{\"CODE\":\"INFO-000\",\"MESSAGE\":\"정상 처리되었습니다\"},\"row\":[" + body + "]}}";
    }

    /** 인증키 오류일 때 서울시 API는 서비스 이름 없이 최상위 RESULT만 돌려준다. */
    public static String topLevelResult(String code, String message) {
        return "{\"RESULT\":{\"CODE\":\"" + code + "\",\"MESSAGE\":\"" + message + "\"}}";
    }

    private static String json(Map<String, String> row) {
        return row.entrySet().stream()
                .map(e -> "\"" + e.getKey() + "\":" + (e.getValue() == null ? "null" : "\"" + e.getValue() + "\""))
                .collect(Collectors.joining(",", "{", "}"));
    }
}
