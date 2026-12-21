package com.mpx.minipx.framework.exception;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.mpx.minipx.framework.util.Constant;

public class OpenAIBlockedException extends RuntimeException {
    public OpenAIBlockedException() {
        super("시험 환경에서는 OpenAI 및 임베딩 기능을 사용할 수 없습니다.");
    }
}

@RestControllerAdvice
class OpenAIBlockedHandler {
    @ExceptionHandler(OpenAIBlockedException.class)
    public ResponseEntity<Map<String, Object>> handle(OpenAIBlockedException exception) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of(
                Constant.RESULT, Constant.RESULT_FAILURE,
                Constant.OUT_RESULT_MSG, exception.getMessage()));
    }
}
