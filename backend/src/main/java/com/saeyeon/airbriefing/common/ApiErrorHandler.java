package com.saeyeon.airbriefing.common;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** 잘못된 파라미터 등 나머지 오류는 Spring 기본 처리(400 등)에 맡긴다. */
@RestControllerAdvice
public class ApiErrorHandler {
    public record ErrorResponse(String code) {}

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ErrorResponse> handle(ApiException exception) {
        return ResponseEntity.status(exception.status()).body(new ErrorResponse(exception.code()));
    }
}
