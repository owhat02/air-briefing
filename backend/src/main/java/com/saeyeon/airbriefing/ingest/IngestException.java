package com.saeyeon.airbriefing.ingest;

import org.springframework.http.HttpStatus;

public class IngestException extends RuntimeException {
    private final String code;
    private final HttpStatus status;

    public IngestException(String code, HttpStatus status) {
        super(code);
        this.code = code;
        this.status = status;
    }

    public String code() { return code; }
    public HttpStatus status() { return status; }
}
