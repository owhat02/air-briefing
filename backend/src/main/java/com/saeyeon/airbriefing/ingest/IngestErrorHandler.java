package com.saeyeon.airbriefing.ingest;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class IngestErrorHandler {
    public record ErrorResponse(String code) {}

    @ExceptionHandler(IngestException.class)
    public ResponseEntity<ErrorResponse> handle(IngestException exception) {
        return ResponseEntity.status(exception.status()).body(new ErrorResponse(exception.code()));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleUnexpected(Exception exception) {
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(new ErrorResponse("INGEST_FAILED"));
    }
}
