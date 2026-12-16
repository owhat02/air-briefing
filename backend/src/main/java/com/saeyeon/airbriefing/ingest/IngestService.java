package com.saeyeon.airbriefing.ingest;

import tools.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Service
public class IngestService {
    private static final String SOURCE = "SEOUL_OPENAPI";
    private final JdbcTemplate jdbc;
    private final RestClient restClient;
    private final String apiKey;
    private final String baseUrl;

    public IngestService(JdbcTemplate jdbc, @Value("${seoul.openapi.key:}") String apiKey,
                         @Value("${seoul.openapi.base-url:http://openapi.seoul.go.kr:8088}") String baseUrl) {
        this.jdbc = jdbc;
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3)).build());
        factory.setReadTimeout(Duration.ofSeconds(10));
        this.restClient = RestClient.builder().requestFactory(factory).build();
        this.apiKey = apiKey;
        this.baseUrl = baseUrl;
    }

    @Transactional
    public IngestResponse ingest() {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IngestException("SEOUL_AUTH_ERROR", HttpStatus.BAD_GATEWAY);
        }
        JsonNode payload = fetch();
        JsonNode service = payload.path("ListAirQualityByDistrictService");
        // 인증키 오류 등은 서비스 이름 없이 최상위 RESULT로 온다
        JsonNode result = service.has("RESULT") ? service.path("RESULT") : payload.path("RESULT");
        String resultCode = result.path("CODE").asString("");
        if (!"INFO-000".equals(resultCode)) {
            String code = "INFO-100".equals(resultCode) || resultCode.contains("AUTH") || resultCode.contains("KEY")
                    ? "SEOUL_AUTH_ERROR" : "SEOUL_API_ERROR";
            throw new IngestException(code, HttpStatus.BAD_GATEWAY);
        }
        JsonNode rows = service.path("row");
        if (!rows.isArray()) {
            throw new IngestException("SEOUL_API_ERROR", HttpStatus.BAD_GATEWAY);
        }

        int total = rows.size();
        List<AirRow> accepted = new ArrayList<>();
        Set<String> districts = new HashSet<>();
        for (JsonNode row : rows) {
            AirRow parsed = parse(row);
            if (parsed != null && districts.add(parsed.districtName())) accepted.add(parsed);
        }
        int rejected = total - accepted.size();
        if (accepted.isEmpty()) {
            throw new IngestException("NO_VALID_ROWS", HttpStatus.UNPROCESSABLE_ENTITY);
        }
        OffsetDateTime collectedAt = OffsetDateTime.now(ZoneOffset.UTC);
        BigDecimal rate = total == 0 ? BigDecimal.ZERO
                : BigDecimal.valueOf(rejected).divide(BigDecimal.valueOf(total), 4, RoundingMode.HALF_UP);
        try {
            Long id = jdbc.queryForObject("""
                    INSERT INTO snapshots (collected_at,total_rows,accepted_rows,rejected_rows,reject_rate,source,raw_result_code)
                    VALUES (?,?,?,?,?,?,?) RETURNING id
                    """, Long.class, Timestamp.from(collectedAt.toInstant()), total, accepted.size(), rejected,
                    rate, SOURCE, resultCode);
            for (AirRow row : accepted) {
                jdbc.update("""
                        INSERT INTO snapshot_rows (snapshot_id,district_name,measured_at_raw,grade,index_value,pm10,pm25,o3,no2,co,so2,pollutant)
                        VALUES (?,?,?,?,?,?,?,?,?,?,?,?)
                        """, id, row.districtName(), row.measuredAt(), row.grade(), row.indexValue(), row.pm10(),
                        row.pm25(), row.o3(), row.no2(), row.co(), row.so2(), row.pollutant());
            }
            return new IngestResponse(id, collectedAt, total, accepted.size(), rejected, rate);
        } catch (DataAccessException exception) {
            throw new IngestException("INGEST_FAILED", HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    private JsonNode fetch() {
        String uri = UriComponentsBuilder.fromUriString(baseUrl).pathSegment(apiKey, "json", "ListAirQualityByDistrictService", "1", "25")
                .build().toUriString();
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                ResponseEntity<JsonNode> response = restClient.get().uri(uri).retrieve().toEntity(JsonNode.class);
                if (response.getStatusCode().is4xxClientError()) {
                    String code = response.getStatusCode().value() == 401 || response.getStatusCode().value() == 403
                            ? "SEOUL_AUTH_ERROR" : "SEOUL_API_ERROR";
                    throw new IngestException(code, HttpStatus.BAD_GATEWAY);
                }
                if (response.getStatusCode().is5xxServerError()) {
                    if (attempt < 2) continue;
                    throw new IngestException("SEOUL_API_ERROR", HttpStatus.BAD_GATEWAY);
                }
                if (response.getBody() == null) throw new IngestException("SEOUL_API_ERROR", HttpStatus.BAD_GATEWAY);
                return response.getBody();
            } catch (ResourceAccessException exception) {
                if (attempt == 2) throw new IngestException("SEOUL_TIMEOUT", HttpStatus.GATEWAY_TIMEOUT);
            } catch (org.springframework.web.client.HttpStatusCodeException exception) {
                if (exception.getStatusCode().is4xxClientError()) {
                    String code = exception.getStatusCode().value() == 401 || exception.getStatusCode().value() == 403
                            ? "SEOUL_AUTH_ERROR" : "SEOUL_API_ERROR";
                    throw new IngestException(code, HttpStatus.BAD_GATEWAY);
                }
                if (!exception.getStatusCode().is5xxServerError() || attempt == 2)
                    throw new IngestException("SEOUL_API_ERROR", HttpStatus.BAD_GATEWAY);
            }
        }
        throw new IngestException("SEOUL_API_ERROR", HttpStatus.BAD_GATEWAY);
    }

    private AirRow parse(JsonNode row) {
        try {
            // 서울시 ListAirQualityByDistrictService 응답 필드 (2026-12 실제 응답 기준)
            String district = required(row, "MSRSTN_NM");     // 측정소(자치구)
            String measuredAt = required(row, "MSRMT_YMD");    // 측정 일시 yyyyMMddHHmm
            String grade = required(row, "CAI_GRD");           // 통합대기환경지수 등급
            BigDecimal index = new BigDecimal(required(row, "CAI"));
            return new AirRow(district, measuredAt, grade, index, optional(row, "PM"), optional(row, "FPM"),
                    optional(row, "OZON"), optional(row, "NTDX"), optional(row, "CBMX"), optional(row, "SPDX"),
                    text(row, "CRST_SBSTN"));
        } catch (RuntimeException exception) {
            return null;
        }
    }

    private String required(JsonNode row, String key) {
        String value = text(row, key);
        if (value == null) throw new IllegalArgumentException("missing required field");
        return value;
    }

    /** 측정소 점검 중에는 값이 "점검중"으로 온다. '-'·빈 값과 같이 결측(null)으로 본다. */
    private static final Set<String> MISSING_MARKERS = Set.of("-", "점검중");

    private String text(JsonNode row, String key) {
        String value = row.path(key).asString("").trim();
        return value.isEmpty() || MISSING_MARKERS.contains(value) ? null : value;
    }

    private BigDecimal optional(JsonNode row, String key) {
        String value = text(row, key);
        return value == null ? null : new BigDecimal(value);
    }

    private record AirRow(String districtName, String measuredAt, String grade, BigDecimal indexValue,
                          BigDecimal pm10, BigDecimal pm25, BigDecimal o3, BigDecimal no2,
                          BigDecimal co, BigDecimal so2, String pollutant) {}
}
