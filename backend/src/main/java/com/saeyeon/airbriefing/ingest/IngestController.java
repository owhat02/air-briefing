package com.saeyeon.airbriefing.ingest;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/ingest")
public class IngestController {
    private final IngestService ingestService;

    public IngestController(IngestService ingestService) {
        this.ingestService = ingestService;
    }

    /** 새 스냅샷이면 201, 이미 저장된 측정분이면 200과 기존 스냅샷을 돌려준다. */
    @PostMapping
    public ResponseEntity<IngestResponse> ingest() {
        IngestResponse response = ingestService.ingest();
        return ResponseEntity.status(response.created() ? HttpStatus.CREATED : HttpStatus.OK).body(response);
    }
}
