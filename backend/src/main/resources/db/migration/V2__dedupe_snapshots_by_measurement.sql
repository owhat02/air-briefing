-- 같은 측정분을 여러 번 수집해도 스냅샷이 중복으로 쌓이지 않게 한다.
-- measured_at_raw: 응답 행 중 가장 늦은 측정 시각 (yyyyMMddHHmm)
-- content_hash: 정상 행을 자치구 순으로 정렬해 만든 SHA-256. 같은 측정분이라도 값이 바뀌면(원천 정정) 새 스냅샷으로 남긴다.
ALTER TABLE snapshots ADD COLUMN measured_at_raw VARCHAR(64);
ALTER TABLE snapshots ADD COLUMN content_hash CHAR(64);

-- 기존 스냅샷은 측정 시각만 채운다. 해시가 NULL이면 UNIQUE 비교에서 빠지므로 기존 중복 데이터와 충돌하지 않는다.
UPDATE snapshots s
SET measured_at_raw = (SELECT max(r.measured_at_raw) FROM snapshot_rows r WHERE r.snapshot_id = s.id);

CREATE UNIQUE INDEX uq_snapshots_measurement_content
    ON snapshots (measured_at_raw, content_hash);
CREATE INDEX idx_snapshots_measured_at ON snapshots (measured_at_raw DESC);
