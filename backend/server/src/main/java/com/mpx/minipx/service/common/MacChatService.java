package com.mpx.minipx.service.common;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.Set;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.openai.client.OpenAIClient;
import com.openai.client.okhttp.OpenAIOkHttpClient;
import com.openai.core.RequestOptions;
import com.openai.core.Timeout;
import com.openai.models.responses.Response;
import com.openai.models.responses.ResponseCreateParams;

/**
 * Mac mini(Ollama)의 상담 모델 호출. 관리자가 시험할 때만 쓴다.
 */
@Service
public class MacChatService {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(3);

    // 상담 내용을 보내도 되는 주소(개발 PC는 SSH 터널, 운영은 컨테이너에서 Mac으로 접속)
    private static final Set<String> OLLAMA_HOSTS = Set.of("127.0.0.1", "localhost", "host.docker.internal");

    private final URI loadUrl;
    private final String model;
    private final Duration timeout;
    private final String keepAlive;
    private final OpenAIClient client;
    private final HttpClient http = HttpClient.newBuilder()
        .version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(CONNECT_TIMEOUT)
        .build();
    private final ObjectMapper objectMapper = new ObjectMapper();

    public MacChatService(@Value("${mac-chat.base-url}") String baseUrl,
                          @Value("${mac-chat.model}") String model,
                          @Value("${mac-chat.timeout}") Duration timeout,
                          @Value("${mac-chat.keep-alive}") String keepAlive) {
        URI target = URI.create(baseUrl);
        if (!"http".equals(target.getScheme()) || target.getHost() == null || !OLLAMA_HOSTS.contains(target.getHost())) {
            throw new IllegalStateException("허용되지 않은 Ollama 주소입니다.");
        }
        this.loadUrl = URI.create(baseUrl + "/api/generate");
        this.model = model;
        this.timeout = timeout;
        this.keepAlive = keepAlive;
        // Ollama는 키를 확인하지 않는다. 실제 OpenAI 키를 보내지 않도록 정해진 글자를 넣는다
        this.client = OpenAIOkHttpClient.builder()
            .baseUrl(baseUrl + "/v1")
            .apiKey("ollama")
            .maxRetries(0)
            .build();
    }

    public String getModel() {
        return model;
    }

    /**
     * @메소드명: start
     * @작성자: KimSangMin
     * @생성일: 2027. 1. 1.
     * @설명: 상담 모델을 메모리에 올리고 답변을 끝내야 하는 시각(System.nanoTime 기준)을 돌려준다.
     *        keep_alive를 함께 보내 한동안 쓰지 않으면 상담 모델만 메모리에서 내려가게 한다.
     */
    public long start() throws IOException, InterruptedException {
        long deadline = System.nanoTime() + timeout.toNanos();
        String body = objectMapper.writeValueAsString(
            Map.of("model", model, "keep_alive", keepAlive, "stream", false));
        HttpResponse<Void> response = http.send(
            HttpRequest.newBuilder(loadUrl)
                .timeout(timeout)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build(),
            HttpResponse.BodyHandlers.discarding());
        if (response.statusCode() != 200) {
            throw new IOException("상담 모델을 올리지 못했습니다. 응답 코드: " + response.statusCode());
        }
        return deadline;
    }

    /**
     * @메소드명: respond
     * @작성자: KimSangMin
     * @생성일: 2027. 1. 1.
     * @설명: Mac mini 상담 모델에 요청한다. 남은 시간 안에 끝나지 않으면 요청을 끊는다.
     */
    public Response respond(ResponseCreateParams params, long deadline) {
        Duration remaining = Duration.ofNanos(deadline - System.nanoTime());
        if (remaining.toMillis() <= 0) {
            throw new IllegalStateException("Mac mini 상담 모델의 제한 시간을 넘겼습니다.");
        }
        return client.responses().create(params, RequestOptions.builder()
            .timeout(Timeout.builder().connect(CONNECT_TIMEOUT).request(remaining).build())
            .build());
    }
}
