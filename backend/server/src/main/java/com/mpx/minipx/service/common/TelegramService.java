package com.mpx.minipx.service.common;

import java.time.Duration;
import java.util.Map;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

@Service
public class TelegramService {

    private static final Log log = LogFactory.getLog(TelegramService.class);
    private static final int MAX_TEXT_LENGTH = 4096;    // 텔레그램 메시지 최대 길이

    private final String botToken;
    private final String chatId;
    private final RestClient restClient;

    public TelegramService(
            @Value("${telegram.base-url}") String baseUrl,
            @Value("${telegram.bot-token}") String botToken,
            @Value("${telegram.chat-id}") String chatId) {
        this.botToken = botToken.trim();
        this.chatId = chatId.trim();

        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(5));
        requestFactory.setReadTimeout(Duration.ofSeconds(10));
        this.restClient = RestClient.builder().baseUrl(baseUrl).requestFactory(requestFactory).build();
    }

    /**
     * @메소드명: isEnabled
     * @작성자: KimSangMin
     * @생성일: 2026. 12. 29.
     * @설명: 텔레그램 설정 여부. 봇 토큰과 채팅방 ID가 모두 있어야 보낸다.
     */
    public boolean isEnabled() {
        return !botToken.isEmpty() && !chatId.isEmpty();
    }

    /**
     * @메소드명: sendMessage
     * @작성자: KimSangMin
     * @생성일: 2026. 12. 29.
     * @설명: 텔레그램 메시지 전송. 실패해도 예외를 던지지 않고 false를 돌려준다.
     */
    public boolean sendMessage(String text) {
        if (!isEnabled()) {
            return false;
        }
        String body = text.length() > MAX_TEXT_LENGTH ? text.substring(0, MAX_TEXT_LENGTH - 1) + "…" : text;
        try {
            restClient.post()
                    .uri("/bot{token}/sendMessage", botToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("chat_id", chatId, "text", body))
                    .retrieve()
                    .toBodilessEntity();
            return true;
        } catch (RestClientResponseException e) {
            log.warn("텔레그램 전송 실패: HTTP " + e.getStatusCode().value());
        } catch (Exception e) {
            // 예외 메시지에는 봇 토큰이 든 주소가 있으므로 종류만 남긴다
            log.warn("텔레그램 전송 실패: " + e.getClass().getSimpleName());
        }
        return false;
    }
}
