package com.mpx.minipx.framework.exception;

import java.util.Map;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.mpx.minipx.framework.util.Constant;

/**
 * 임베딩 모델(OpenAI 또는 Mac mini의 Ollama)이 응답하지 않을 때의 예외
 */
public class EmbeddingUnavailableException extends RuntimeException {
    public EmbeddingUnavailableException(Throwable cause) {
        super("검색용 AI 모델이 응답하지 않아 처리하지 못했습니다. 잠시 후 다시 시도해주세요.", cause);
    }
}

@RestControllerAdvice
class EmbeddingUnavailableHandler {
    private static final Log log = LogFactory.getLog(EmbeddingUnavailableHandler.class);

    // 화면은 실패 결과(200)의 OUT_RESULT_MSG를 안내 문구로 보여준다
    @ExceptionHandler(EmbeddingUnavailableException.class)
    public ResponseEntity<Map<String, Object>> handle(EmbeddingUnavailableException exception) {
        log.error("임베딩 호출 실패", exception);
        return ResponseEntity.ok(Map.of(
                Constant.RESULT, Constant.RESULT_FAILURE,
                Constant.OUT_RESULT_MSG, exception.getMessage()));
    }
}
