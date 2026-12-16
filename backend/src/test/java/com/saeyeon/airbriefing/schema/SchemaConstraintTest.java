package com.saeyeon.airbriefing.schema;

import com.saeyeon.airbriefing.support.PostgresTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** V1 스키마의 제약이 실제 PostgreSQL에서 막히는지 확인한다. */
class SchemaConstraintTest extends PostgresTestBase {

    private long snapshot(int total, int accepted, int rejected, String rate) {
        return jdbc.queryForObject("""
                INSERT INTO snapshots (collected_at,total_rows,accepted_rows,rejected_rows,reject_rate,source)
                VALUES (now(),?,?,?,?::numeric,'TEST') RETURNING id
                """, Long.class, total, accepted, rejected, rate);
    }

    private void row(long snapshotId, String district) {
        jdbc.update("""
                INSERT INTO snapshot_rows (snapshot_id,district_name,measured_at_raw,grade,index_value)
                VALUES (?,?,'202612161400','보통',60)
                """, snapshotId, district);
    }

    private UUID job(long snapshotId, String status) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO report_jobs (id,snapshot_id,status) VALUES (?,?,?)", id, snapshotId, status);
        return id;
    }

    @Test
    void 정상과_탈락의_합이_전체와_다르면_저장되지_않는다() {
        assertThatThrownBy(() -> snapshot(25, 20, 3, "0.12"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("snapshots_row_counts_match");
    }

    @Test
    void 탈락률은_0과_1_사이여야_한다() {
        assertThatThrownBy(() -> snapshot(25, 20, 5, "1.5"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void 한_스냅샷에_같은_자치구는_한_번만_들어간다() {
        long first = snapshot(2, 2, 0, "0");
        row(first, "중구");

        assertThatThrownBy(() -> row(first, "중구"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("snapshot_rows_one_district");

        long second = snapshot(1, 1, 0, "0");
        assertThatCode(() -> row(second, "중구")).doesNotThrowAnyException();
    }

    @Test
    void 스냅샷마다_진행_중인_리포트_작업은_하나뿐이다() {
        long id = snapshot(1, 1, 0, "0");
        job(id, "queued");

        assertThatThrownBy(() -> job(id, "running"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("uq_report_jobs_one_active_per_snapshot");
    }

    @Test
    void 끝난_작업이_있어도_새_작업은_만들_수_있다() {
        long id = snapshot(1, 1, 0, "0");
        job(id, "done");
        job(id, "failed");

        assertThatCode(() -> job(id, "queued")).doesNotThrowAnyException();
    }

    @Test
    void 작업_상태는_정해진_값만_허용한다() {
        long id = snapshot(1, 1, 0, "0");

        assertThatThrownBy(() -> job(id, "paused"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void 작업_하나에_리포트는_하나만_저장된다() {
        long id = snapshot(1, 1, 0, "0");
        UUID jobId = job(id, "done");
        jdbc.update("INSERT INTO reports (job_id,payload) VALUES (?,'{}'::jsonb)", jobId);

        assertThatThrownBy(() -> jdbc.update("INSERT INTO reports (job_id,payload) VALUES (?,'{}'::jsonb)", jobId))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void 스냅샷을_지우면_딸린_행과_작업도_함께_지워진다() {
        long id = snapshot(1, 1, 0, "0");
        row(id, "중구");
        job(id, "queued");

        jdbc.update("DELETE FROM snapshots WHERE id = ?", id);

        org.assertj.core.api.Assertions.assertThat(
                jdbc.queryForObject("SELECT count(*) FROM snapshot_rows", Integer.class)).isZero();
        org.assertj.core.api.Assertions.assertThat(
                jdbc.queryForObject("SELECT count(*) FROM report_jobs", Integer.class)).isZero();
    }

    @Test
    void 측정_시각과_내용_해시가_같은_스냅샷은_두_번_저장되지_않는다() {
        String insert = """
                INSERT INTO snapshots (collected_at,total_rows,accepted_rows,rejected_rows,reject_rate,source,measured_at_raw,content_hash)
                VALUES (now(),1,1,0,0,'TEST',?,?)
                """;
        String hash = "a".repeat(64);
        jdbc.update(insert, "202612161400", hash);

        assertThatThrownBy(() -> jdbc.update(insert, "202612161400", hash))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("uq_snapshots_measurement_content");
        assertThatCode(() -> jdbc.update(insert, "202612161400", "b".repeat(64))).doesNotThrowAnyException();
        assertThatCode(() -> jdbc.update(insert, "202612161500", hash)).doesNotThrowAnyException();
    }
}
