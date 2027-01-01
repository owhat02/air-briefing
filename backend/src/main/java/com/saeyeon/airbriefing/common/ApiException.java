package com.saeyeon.airbriefing.common;

import org.springframework.http.HttpStatus;

/** 오류 코드와 HTTP 상태를 함께 전달하는 예외. */
public class ApiException extends RuntimeException {
    private final String code;
    private final HttpStatus status;

    public ApiException(String code, HttpStatus status) {
        super(code);
        this.code = code;
        this.status = status;
    }

    public String code() { return code; }
    public HttpStatus status() { return status; }
}
