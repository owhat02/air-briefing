package com.saeyeon.airbriefing.report;

import com.saeyeon.airbriefing.snapshot.SnapshotRepository;
import com.saeyeon.airbriefing.snapshot.SnapshotRow;
import com.saeyeon.airbriefing.snapshot.SnapshotSummary;
import com.saeyeon.airbriefing.support.PostgresTestBase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ReportJobTest extends PostgresTestBase {
    private static final int REQUESTS = 20;

    @Autowired ReportJobService jobs;
    @Autowired ReportWorker worker;
    @Autowired SnapshotRepository snapshots;
    @Autowired TransactionTemplate transaction;
    @Autowired ObjectMapper json;
    @Autowired WebApplicationContext context;
    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    private long snapshot(String collectedAt, int rows) {
        return jdbc.queryForObject("""
                INSERT INTO snapshots (collected_at,total_rows,accepted_rows,rejected_rows,reject_rate,source)
                VALUES (?::timestamptz,?,?,0,0,'TEST') RETURNING id
                """, Long.class, collectedAt, rows, rows);
    }

    private void row(long snapshotId, String district, String grade, int index) {
        jdbc.update("""
                INSERT INTO snapshot_rows (snapshot_id,district_name,measured_at_raw,grade,index_value)
                VALUES (?,?,'202612161400',?,?)
                """, snapshotId, district, grade, index);
    }

    private long snapshotWithRow() {
        long id = snapshot("2026-12-16T14:05:00+09:00", 1);
        row(id, "중구", "보통", 60);
        return id;
    }

    private int jobCount() {
        return jdbc.queryForObject("SELECT count(*) FROM report_jobs", Integer.class);
    }

    private ResultActions requestReport(long snapshotId) throws Exception {
        return mvc.perform(post("/api/v1/reports").contentType(MediaType.APPLICATION_JSON)
                .content("{\"snapshotId\":" + snapshotId + "}"));
    }

    @Test
    void 요청부터_워커_처리와_결과_조회까지_이어진다() throws Exception {
        long before = snapshot("2026-12-16T13:05:00+09:00", 2);
        row(before, "중구", "보통", 90);
        row(before, "강남구", "보통", 80);
        long current = snapshot("2026-12-16T14:05:00+09:00", 2);
        row(current, "중구", "나쁨", 120);
        row(current, "강남구", "보통", 90);

        requestReport(current).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.created").value(true)).andExpect(jsonPath("$.status").value("queued"));
        UUID jobId = jdbc.queryForObject("SELECT id FROM report_jobs", UUID.class);
        mvc.perform(get("/api/v1/jobs/" + jobId)).andExpect(jsonPath("$.report").isEmpty());

        assertThat(worker.processNext()).isTrue();

        mvc.perform(get("/api/v1/jobs/" + jobId)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("done"))
                .andExpect(jsonPath("$.report.warningCount").value(1))
                .andExpect(jsonPath("$.report.badDistrictsTop[0].districtName").value("중구"))
                .andExpect(jsonPath("$.report.vsPrevious.previousSnapshotId").value(before))
                .andExpect(jsonPath("$.report.vsPrevious.indexDeltaAvg").value(20.0));
        assertThat(worker.processNext()).isFalse();
    }

    @Test
    void 완료된_작업은_200으로_재사용한다() throws Exception {
        long id = snapshotWithRow();
        requestReport(id).andExpect(status().isAccepted());
        worker.processNext();

        requestReport(id).andExpect(status().isOk())
                .andExpect(jsonPath("$.created").value(false)).andExpect(jsonPath("$.status").value("done"));
        assertThat(jobCount()).isEqualTo(1);
    }

    @Test
    void 저장된_행이_없으면_사유를_남기고_실패하며_다시_요청할_수_있다() {
        long id = snapshot("2026-12-16T14:05:00+09:00", 0);
        UUID first = jobs.request(id).jobId();

        worker.processNext();

        assertThat(jobs.find(first).status()).isEqualTo("failed");
        assertThat(jobs.find(first).reasonCode()).isEqualTo("EMPTY_ACCEPTED_ROWS");
        ReportJobService.Requested retry = jobs.request(id);
        assertThat(retry.created()).isTrue();
        assertThat(retry.jobId()).isNotEqualTo(first);
    }

    @Test
    void 집계_중_예외가_나면_failed로_끝나고_리포트는_남지_않는다() {
        UUID jobId = jobs.request(snapshotWithRow()).jobId();
        ReportBuilder broken = new ReportBuilder() {
            @Override
            public Report build(SnapshotSummary current, List<SnapshotRow> rows,
                                SnapshotSummary previous, List<SnapshotRow> previousRows) {
                throw new IllegalStateException("테스트용 오류");
            }
        };

        new ReportWorker(jdbc, transaction, snapshots, broken, json).processNext();

        assertThat(jobs.find(jobId).status()).isEqualTo("failed");
        assertThat(jobs.find(jobId).reasonCode()).isEqualTo("WORKER_ERROR");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reports", Integer.class)).isZero();
    }

    @Test
    void 처리_중에_서버가_꺼진_작업은_다시_대기로_돌려_처리한다() {
        UUID jobId = jobs.request(snapshotWithRow()).jobId();
        jdbc.update("UPDATE report_jobs SET status = 'running'");

        assertThat(worker.requeueInterrupted()).isEqualTo(1);
        worker.processNext();

        assertThat(jobs.find(jobId).status()).isEqualTo("done");
    }

    @Test
    void 동시에_20번_요청해도_작업은_하나다() throws Exception {
        long id = snapshotWithRow();

        assertThat(requestConcurrently(id, () -> {})).hasSize(1);
        assertThat(jobCount()).isEqualTo(1);
    }

    @Test
    void 워커가_작업을_끝내는_순간에_요청이_몰려도_작업은_하나다() throws Exception {
        for (int round = 0; round < 20; round++) {
            jdbc.execute("TRUNCATE snapshots RESTART IDENTITY CASCADE");
            long id = snapshotWithRow();

            // 작업이 없는 상태에서 시작해, 첫 작업이 생기자마자 워커가 done으로 바꾼다
            assertThat(requestConcurrently(id, () -> {
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
                while (!worker.processNext() && System.nanoTime() < deadline) Thread.onSpinWait();
            })).hasSize(1);
            assertThat(jobCount()).isEqualTo(1);
        }
    }

    private Set<UUID> requestConcurrently(long snapshotId, Runnable alongside) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(REQUESTS + 1);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<UUID>> results = new ArrayList<>();
            for (int i = 0; i < REQUESTS; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return jobs.request(snapshotId).jobId();
                }));
            }
            Future<?> other = pool.submit(() -> {
                start.await();
                alongside.run();
                return null;
            });
            start.countDown();
            other.get(20, TimeUnit.SECONDS);
            List<UUID> ids = new ArrayList<>();
            for (Future<UUID> result : results) ids.add(result.get(20, TimeUnit.SECONDS));
            return ids.stream().collect(Collectors.toSet());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void 없는_대상과_잘못된_입력은_404와_400으로_구분한다() throws Exception {
        requestReport(999).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("SNAPSHOT_NOT_FOUND"));
        mvc.perform(get("/api/v1/jobs/" + UUID.randomUUID()))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("JOB_NOT_FOUND"));
        mvc.perform(get("/api/v1/jobs/abc")).andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/reports").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
    }
}
