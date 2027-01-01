package com.saeyeon.airbriefing.snapshot;

import com.saeyeon.airbriefing.support.PostgresTestBase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class SnapshotApiTest extends PostgresTestBase {
    @Autowired WebApplicationContext context;
    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    private long snapshot(String collectedAt) {
        return jdbc.queryForObject("""
                INSERT INTO snapshots (collected_at,total_rows,accepted_rows,rejected_rows,reject_rate,source,measured_at_raw)
                VALUES (?::timestamptz,25,23,2,0.08,'TEST','202612161400') RETURNING id
                """, Long.class, collectedAt);
    }

    @Test
    void 목록은_최신순이고_전체_건수를_함께_준다() throws Exception {
        snapshot("2026-12-16T13:05:00+09:00");
        long latest = snapshot("2026-12-16T14:05:00+09:00");

        mvc.perform(get("/api/v1/snapshots?limit=1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2)).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].snapshotId").value(latest))
                .andExpect(jsonPath("$.items[0].rejectRate").value(0.08));
    }

    @Test
    void 날짜는_한국_시간_자정을_기준으로_나눈다() throws Exception {
        snapshot("2026-12-15T23:59:59+09:00");
        long first = snapshot("2026-12-16T00:00:00+09:00"); // UTC로는 15일 15시
        long last = snapshot("2026-12-16T23:59:59+09:00");
        snapshot("2026-12-17T00:00:00+09:00");

        mvc.perform(get("/api/v1/snapshots?date=2026-12-16")).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.items[0].snapshotId").value(last))
                .andExpect(jsonPath("$.items[1].snapshotId").value(first));
        mvc.perform(get("/api/v1/snapshots?date=2026-12-20")).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(0)).andExpect(jsonPath("$.items").isEmpty());
    }

    @Test
    void 상세는_자치구_행을_포함하고_결측값은_null이다() throws Exception {
        long id = snapshot("2026-12-16T14:05:00+09:00");
        jdbc.update("""
                INSERT INTO snapshot_rows (snapshot_id,district_name,measured_at_raw,grade,index_value,pm10)
                VALUES (?,'중구','202612161400','보통',60,NULL)
                """, id);

        mvc.perform(get("/api/v1/snapshots/" + id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.snapshot.acceptedRows").value(23))
                .andExpect(jsonPath("$.rows[0].districtName").value("중구"))
                .andExpect(jsonPath("$.rows[0].pm10").isEmpty());
    }

    @Test
    void 없는_스냅샷은_404_잘못된_조건은_400이다() throws Exception {
        mvc.perform(get("/api/v1/snapshots/999")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("SNAPSHOT_NOT_FOUND"));
        mvc.perform(get("/api/v1/snapshots?date=20261216")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/snapshots?limit=0")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/snapshots?limit=101")).andExpect(status().isBadRequest());
    }

    @Test
    void 헬스와_API_문서가_열린다() throws Exception {
        mvc.perform(get("/api/v1/health")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"));
        mvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/v1/snapshots']").exists());
    }
}
