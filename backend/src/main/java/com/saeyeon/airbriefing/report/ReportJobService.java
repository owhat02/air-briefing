package com.saeyeon.airbriefing.report;

import com.saeyeon.airbriefing.common.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.UUID;

@Service
public class ReportJobService {
    public record Requested(UUID jobId, long snapshotId, String status, boolean created) {}

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public ReportJobService(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /**
     * queued·running·done 작업이 있으면 그대로 돌려주고, 없거나 failed뿐이면 새로 만든다.
     * 스냅샷 행을 잠가 같은 스냅샷의 요청을 한 줄로 세운다. 부분 고유 인덱스는 queued·running만 막으므로,
     * 잠금이 없으면 확인과 저장 사이에 기존 작업이 done이 됐을 때 두 번째 작업이 생길 수 있다.
     */
    @Transactional
    public Requested request(long snapshotId) {
        if (jdbc.queryForList("SELECT id FROM snapshots WHERE id = ? FOR UPDATE", Long.class, snapshotId).isEmpty()) {
            throw new ApiException("SNAPSHOT_NOT_FOUND", HttpStatus.NOT_FOUND);
        }
        List<Requested> reusable = jdbc.query("""
                SELECT id, status FROM report_jobs
                WHERE snapshot_id = ? AND status IN ('queued', 'running', 'done')
                ORDER BY created_at DESC LIMIT 1
                """, (rs, i) -> new Requested(rs.getObject("id", UUID.class), snapshotId, rs.getString("status"), false),
                snapshotId);
        if (!reusable.isEmpty()) return reusable.get(0);

        UUID jobId = UUID.randomUUID();
        jdbc.update("INSERT INTO report_jobs (id, snapshot_id, status) VALUES (?, ?, 'queued')", jobId, snapshotId);
        return new Requested(jobId, snapshotId, "queued", true);
    }

    public ReportJob find(UUID jobId) {
        return jdbc.query("""
                SELECT j.id, j.snapshot_id, j.status, j.reason_code, r.payload::text AS payload
                FROM report_jobs j LEFT JOIN reports r ON r.job_id = j.id
                WHERE j.id = ?
                """, (rs, i) -> new ReportJob(rs.getObject("id", UUID.class), rs.getLong("snapshot_id"),
                        rs.getString("status"), rs.getString("reason_code"),
                        rs.getString("payload") == null ? null : json.readTree(rs.getString("payload"))), jobId)
                .stream().findFirst()
                .orElseThrow(() -> new ApiException("JOB_NOT_FOUND", HttpStatus.NOT_FOUND));
    }
}
