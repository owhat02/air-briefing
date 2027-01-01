package com.saeyeon.airbriefing.report;

import com.saeyeon.airbriefing.snapshot.SnapshotRepository;
import com.saeyeon.airbriefing.snapshot.SnapshotRow;
import com.saeyeon.airbriefing.snapshot.SnapshotSummary;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.UUID;

/** queued 작업을 하나씩 가져와 브리핑을 만든다. 실행 주기는 ReportScheduler가 정한다. */
@Component
public class ReportWorker {
    private static final Logger log = LoggerFactory.getLogger(ReportWorker.class);

    private record Claimed(UUID jobId, long snapshotId) {}

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;
    private final SnapshotRepository snapshots;
    private final ReportBuilder builder;
    private final ObjectMapper json;

    public ReportWorker(JdbcTemplate jdbc, TransactionTemplate transaction, SnapshotRepository snapshots,
                        ReportBuilder builder, ObjectMapper json) {
        this.jdbc = jdbc;
        this.transaction = transaction;
        this.snapshots = snapshots;
        this.builder = builder;
        this.json = json;
    }

    /** 처리 도중 서버가 꺼져 running으로 남은 작업을 되돌린다. 서버가 한 대라는 전제에서만 안전하다. */
    public int requeueInterrupted() {
        return jdbc.update("UPDATE report_jobs SET status = 'queued', updated_at = now() WHERE status = 'running'");
    }

    /** @return 처리할 작업이 있었으면 true */
    public boolean processNext() {
        List<Claimed> claimed = jdbc.query("""
                UPDATE report_jobs SET status = 'running', updated_at = now()
                WHERE id = (SELECT id FROM report_jobs WHERE status = 'queued'
                            ORDER BY created_at LIMIT 1 FOR UPDATE SKIP LOCKED)
                RETURNING id, snapshot_id
                """, (rs, i) -> new Claimed(rs.getObject("id", UUID.class), rs.getLong("snapshot_id")));
        if (claimed.isEmpty()) return false;

        Claimed job = claimed.get(0);
        try {
            SnapshotSummary current = snapshots.findById(job.snapshotId()).orElseThrow();
            List<SnapshotRow> rows = snapshots.findRows(current.snapshotId());
            if (rows.isEmpty()) {
                fail(job, "EMPTY_ACCEPTED_ROWS");
                return true;
            }
            SnapshotSummary previous = snapshots.findPrevious(current).orElse(null);
            List<SnapshotRow> previousRows = previous == null ? List.of() : snapshots.findRows(previous.snapshotId());
            String payload = json.writeValueAsString(builder.build(current, rows, previous, previousRows));
            // 리포트 저장과 done 변경을 묶어, done인데 리포트가 없는 상태를 만들지 않는다
            transaction.executeWithoutResult(status -> {
                jdbc.update("INSERT INTO reports (job_id, payload) VALUES (?, ?::jsonb)", job.jobId(), payload);
                jdbc.update("UPDATE report_jobs SET status = 'done', updated_at = now() WHERE id = ?", job.jobId());
            });
            log.info("report job done: jobId={}", job.jobId());
        } catch (RuntimeException exception) {
            log.error("report job failed: jobId={}", job.jobId(), exception);
            fail(job, "WORKER_ERROR");
        }
        return true;
    }

    private void fail(Claimed job, String reasonCode) {
        jdbc.update("UPDATE report_jobs SET status = 'failed', reason_code = ?, updated_at = now() WHERE id = ?",
                reasonCode, job.jobId());
    }
}
