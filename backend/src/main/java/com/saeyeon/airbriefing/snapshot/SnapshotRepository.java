package com.saeyeon.airbriefing.snapshot;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

@Repository
public class SnapshotRepository {
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final String COLUMNS =
            "id, measured_at_raw, collected_at, total_rows, accepted_rows, rejected_rows, reject_rate";
    private static final RowMapper<SnapshotSummary> SUMMARY = (rs, i) -> new SnapshotSummary(
            rs.getLong("id"), rs.getString("measured_at_raw"), rs.getObject("collected_at", OffsetDateTime.class),
            rs.getInt("total_rows"), rs.getInt("accepted_rows"), rs.getInt("rejected_rows"),
            rs.getBigDecimal("reject_rate"));

    private final JdbcTemplate jdbc;

    public SnapshotRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<SnapshotSummary> findPage(LocalDate date, int limit, int offset) {
        if (date == null) {
            return jdbc.query("SELECT " + COLUMNS + " FROM snapshots ORDER BY collected_at DESC, id DESC LIMIT ? OFFSET ?",
                    SUMMARY, limit, offset);
        }
        return jdbc.query("SELECT " + COLUMNS + " FROM snapshots WHERE collected_at >= ? AND collected_at < ?"
                        + " ORDER BY collected_at DESC, id DESC LIMIT ? OFFSET ?",
                SUMMARY, startOf(date), startOf(date.plusDays(1)), limit, offset);
    }

    public long count(LocalDate date) {
        if (date == null) {
            return jdbc.queryForObject("SELECT count(*) FROM snapshots", Long.class);
        }
        return jdbc.queryForObject("SELECT count(*) FROM snapshots WHERE collected_at >= ? AND collected_at < ?",
                Long.class, startOf(date), startOf(date.plusDays(1)));
    }

    public Optional<SnapshotSummary> findById(long id) {
        return jdbc.query("SELECT " + COLUMNS + " FROM snapshots WHERE id = ?", SUMMARY, id).stream().findFirst();
    }

    /** 수집 시각이 더 이른 스냅샷 중 가장 최근 것. */
    public Optional<SnapshotSummary> findPrevious(SnapshotSummary current) {
        return jdbc.query("SELECT " + COLUMNS + " FROM snapshots WHERE collected_at < ?"
                + " ORDER BY collected_at DESC, id DESC LIMIT 1", SUMMARY, current.collectedAt()).stream().findFirst();
    }

    public List<SnapshotRow> findRows(long snapshotId) {
        return jdbc.query("SELECT * FROM snapshot_rows WHERE snapshot_id = ? ORDER BY id",
                (rs, i) -> new SnapshotRow(rs.getString("district_name"), rs.getString("measured_at_raw"),
                        rs.getString("grade"), rs.getBigDecimal("index_value"), rs.getBigDecimal("pm10"),
                        rs.getBigDecimal("pm25"), rs.getBigDecimal("o3"), rs.getBigDecimal("no2"),
                        rs.getBigDecimal("co"), rs.getBigDecimal("so2"), rs.getString("pollutant")), snapshotId);
    }

    /** DB에는 UTC로 저장되므로 한국 날짜의 0시를 기준으로 범위를 자른다. */
    private static OffsetDateTime startOf(LocalDate date) {
        return date.atStartOfDay(SEOUL).toOffsetDateTime();
    }
}
