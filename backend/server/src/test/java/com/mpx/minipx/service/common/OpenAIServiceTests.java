package com.mpx.minipx.service.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mpx.minipx.dto.common.AiAnswerResult;
import com.mpx.minipx.entity.TbUser;
import com.mpx.minipx.repository.TbUserRepository;
import com.openai.client.okhttp.OpenAIOkHttpClient;
import com.sun.net.httpserver.HttpServer;

// DB와 외부 AI 없이 실행한다. AI는 PC 안의 가짜 서버로 대신한다.
class OpenAIServiceTests {

    private static final String MAPPER = "com.mpx.minipx.mapper.AiMapper.";
    private static final String ANSWER = """
        {"type":"message","id":"msg_1","role":"assistant","status":"completed",
         "content":[{"type":"output_text","text":"답변","annotations":[]}]}""";
    private static final String TOOL_CALL = """
        {"type":"function_call","id":"fc_1","call_id":"call_1","name":"AiGetItemList",
         "arguments":"{\\"itemNm\\":\\"라면\\"}","status":"completed"}""";
    // 도구 설명에 없는 분류를 AI가 지어내 함께 보낸 경우
    private static final String DETAIL_CALL = """
        {"type":"function_call","id":"fc_1","call_id":"call_1","name":"AiGetDetailItemList",
         "arguments":"{\\"userQuery\\":\\"탈모\\",\\"itemType\\":\\"화장품\\"}","status":"completed"}""";
    private static final String MANUAL_CALL = """
        {"type":"function_call","id":"fc_1","call_id":"call_1","name":"AiGetManualList",
         "arguments":"{\\"userQuery\\":\\"주문 방법\\",\\"manualDvcdNm\\":\\"주문방법\\"}","status":"completed"}""";

    private final ObjectMapper json = new ObjectMapper();
    private final BlockingQueue<JsonNode> requests = new LinkedBlockingQueue<>();
    private final Map<Long, Long> turnByToolCall = new ConcurrentHashMap<>();
    private volatile String toolCall = null;
    // 가짜 Mac mini: 받은 요청(주소, 내용, 인증 값)과 답변 방식
    private final BlockingQueue<JsonNode> macLoads = new LinkedBlockingQueue<>();
    private final BlockingQueue<JsonNode> macRequests = new LinkedBlockingQueue<>();
    private final List<String> macKeys = new CopyOnWriteArrayList<>();
    private final Map<Long, Map<String, Object>> finishedTurns = new ConcurrentHashMap<>();
    private volatile int macLoadStatus = 200;
    private volatile String macOutput = ANSWER.replace("답변", "맥 답변");
    private volatile long macDelay = 0;     // 툴 결과를 받은 뒤의 요청에만 적용
    private volatile boolean tokenOver = false;
    private HttpServer macServer;
    private TbUser user;
    private ExecutorService serverThreads;
    private HttpServer server;
    private SqlSessionTemplate sqlSession;
    private QdrantService qdrant;
    private OpenAIService service;

    @BeforeEach
    void setUp() throws Exception {
        serverThreads = Executors.newCachedThreadPool();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(serverThreads);
        server.createContext("/", exchange -> {
            JsonNode request = json.readTree(exchange.getRequestBody());
            requests.add(request);
            boolean hasOutput = request.get("input").toString().contains("function_call_output");
            byte[] body = ("""
                {"id":"resp_1","object":"response","created_at":1,"model":"test","status":"completed",
                 "parallel_tool_calls":true,"tool_choice":"auto","tools":[],"output":["""
                + (toolCall != null && !hasOutput ? toolCall : ANSWER) + "]}").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();

        macServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        macServer.setExecutor(serverThreads);
        macServer.createContext("/api/generate", exchange -> {
            macLoads.add(json.readTree(exchange.getRequestBody()));
            exchange.sendResponseHeaders(macLoadStatus, -1);
            exchange.close();
        });
        macServer.createContext("/v1/responses", exchange -> {
            JsonNode request = json.readTree(exchange.getRequestBody());
            macRequests.add(request);
            macKeys.add(exchange.getRequestHeaders().getFirst("Authorization"));
            boolean hasOutput = request.get("input").toString().contains("function_call_output");
            try {
                if (hasOutput) Thread.sleep(macDelay);
            } catch (InterruptedException e) {
                exchange.close();
                return;
            }
            byte[] body = ("""
                {"id":"resp_1","object":"response","created_at":1,"model":"test","status":"completed",
                 "parallel_tool_calls":true,"tool_choice":"auto","tools":[],"output":["""
                + (toolCall != null && !hasOutput ? toolCall : macOutput) + "]}").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        macServer.start();

        sqlSession = mock(SqlSessionTemplate.class);
        when(sqlSession.selectOne(anyString(), any())).thenAnswer(call -> switch (call.getArgument(0, String.class)) {
            case MAPPER + "isTokenOver" -> tokenOver;
            // 10번 세션의 주인은 1번 사용자다
            case MAPPER + "existsAiSession" -> Map.of("sessionId", 10L, "loginUserSeq", 1L).equals(call.getArgument(1)) ? 1 : 0;
            default -> null;
        });
        // 새로 만드는 세션, 턴, 툴 호출에 101번부터 번호를 붙인다
        AtomicLong sequence = new AtomicLong(100);
        when(sqlSession.insert(anyString(), any())).thenAnswer(call -> {
            Map<String, Object> row = call.getArgument(1);
            switch (call.getArgument(0, String.class)) {
                case MAPPER + "insertAiSession" -> row.put("sessionId", sequence.incrementAndGet());
                case MAPPER + "insertAiTurn" -> row.put("turnId", sequence.incrementAndGet());
                case MAPPER + "insertAiToolCall" -> {
                    long id = sequence.incrementAndGet();
                    row.put("toolCallId", id);
                    turnByToolCall.put(id, (Long) row.get("turnId"));
                }
                default -> { }
            }
            return 1;
        });

        when(sqlSession.update(anyString(), any())).thenAnswer(call -> {
            if (call.getArgument(0, String.class).endsWith("updateAiTurnFinish")) {
                Map<String, Object> row = call.getArgument(1);
                finishedTurns.put((Long) row.get("turnId"), row);
            }
            return 1;
        });

        user = new TbUser();
        user.setRoleSeq(3);
        user.setAiOpenYn("Y");
        TbUserRepository users = mock(TbUserRepository.class);
        when(users.findByUserSeq(anyLong())).thenReturn(user);

        qdrant = mock(QdrantService.class);
        service = new OpenAIService(
            Optional.of(OpenAIOkHttpClient.builder().apiKey("test").maxRetries(0)
                .baseUrl("http://127.0.0.1:" + server.getAddress().getPort()).build()),
            qdrant, "test");
        ReflectionTestUtils.setField(service, "sqlSession", sqlSession);
        ReflectionTestUtils.setField(service, "tbUserRepository", users);
        ReflectionTestUtils.setField(service, "macChatService", new MacChatService(
            "http://127.0.0.1:" + macServer.getAddress().getPort(), "mac-test", Duration.ofSeconds(2), "5m"));
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
        macServer.stop(0);
        serverThreads.shutdownNow();
    }

    private AiAnswerResult ask(long userSeq, Long sessionId) {
        return ask(userSeq, sessionId, null);
    }

    private AiAnswerResult ask(long userSeq, Long sessionId, String model) {
        Map<String, Object> inData = new HashMap<>();
        inData.put("loginUserSeq", userSeq);
        inData.put("sessionId", sessionId);
        inData.put("question", "질문");
        inData.put("model", model);
        return service.getAiAnswer(inData);
    }

    @Test
    void continuesOnlyOwnSession() {
        assertEquals(10L, ask(1L, 10L).getSessionId());
        assertTrue(ask(2L, 10L).getSessionId() > 100, "다른 사용자의 세션 번호를 보내면 새 세션을 만들어야 한다");
    }

    @Test
    void sendsPreviousAnswerAsAssistant() throws Exception {
        when(sqlSession.selectList(anyString(), any())).thenReturn(List.of(
            Map.of("EVENT_TYPE", "USER_MSG", "CONTENT_TEXT", "이전 질문"),
            Map.of("EVENT_TYPE", "ASSIST_MSG", "CONTENT_TEXT", "이전 답변")));

        ask(1L, 10L);

        JsonNode input = requests.poll(5, TimeUnit.SECONDS).get("input");
        assertEquals(3, input.size());
        assertEquals("user", input.get(0).get("role").asText());
        assertEquals("assistant", input.get(1).get("role").asText());
        assertEquals("이전 답변", input.get(1).get("content").asText());
        assertEquals("user", input.get(2).get("role").asText());
    }

    @Test
    void keepsToolResultsOfConcurrentTurnsApart() throws Exception {
        toolCall = TOOL_CALL;

        // 두 상담이 같은 호출 ID로 툴을 부른 뒤에야 결과를 저장하게 한다
        CyclicBarrier bothCalled = new CyclicBarrier(2);
        when(sqlSession.selectList(anyString(), any())).thenAnswer(call -> {
            if (call.getArgument(0, String.class).endsWith("aiGetItemList")) {
                bothCalled.await(10, TimeUnit.SECONDS);
                return List.of(Map.of("상품명", "라면"));
            }
            return List.of();
        });
        List<Long> savedToolCalls = new CopyOnWriteArrayList<>();
        when(sqlSession.update(anyString(), any())).thenAnswer(call -> {
            if (call.getArgument(0, String.class).endsWith("updateAiToolCallTiming")) {
                savedToolCalls.add((Long) call.<Map<String, Object>>getArgument(1).get("toolCallId"));
            }
            return 1;
        });

        CompletableFuture<AiAnswerResult> first = CompletableFuture.supplyAsync(() -> ask(1L, null));
        CompletableFuture<AiAnswerResult> second = CompletableFuture.supplyAsync(() -> ask(2L, null));
        assertEquals("답변", first.get(20, TimeUnit.SECONDS).getAnswer());
        assertEquals("답변", second.get(20, TimeUnit.SECONDS).getAnswer());

        assertEquals(2, turnByToolCall.size());
        assertEquals(turnByToolCall.keySet(), new HashSet<>(savedToolCalls), "툴 결과가 다른 상담에 저장되면 안 된다");
    }

    @Test
    void searchesAllItemsAndManualsEvenIfCategoryIsGiven() throws Exception {
        when(qdrant.searchItems(any(), anyInt(), isNull())).thenReturn(List.of(Map.of("id", 7, "score", 0.9)));
        when(qdrant.searchManuals(any(), anyInt(), isNull())).thenReturn(List.of(Map.of("id", 3, "score", 0.9)));
        when(sqlSession.selectList(anyString(), any())).thenAnswer(call -> switch (call.getArgument(0, String.class)) {
            case MAPPER + "aiGetDetailItemList" -> List.of(new HashMap<>(Map.of("상품일련번호", 7, "상품명", "탈모 샴푸")));
            case MAPPER + "aiGetDetailManualList" -> List.of(new HashMap<>(Map.of("매뉴얼일련번호", 3, "매뉴얼제목", "상품 구매 방법")));
            default -> List.of();
        });

        toolCall = DETAIL_CALL;
        ask(1L, null);
        requests.poll(5, TimeUnit.SECONDS);
        assertTrue(requests.poll(5, TimeUnit.SECONDS).get("input").toString().contains("탈모 샴푸"));

        toolCall = MANUAL_CALL;
        ask(1L, null);
        requests.poll(5, TimeUnit.SECONDS);
        assertTrue(requests.poll(5, TimeUnit.SECONDS).get("input").toString().contains("상품 구매 방법"));
    }

    @Test
    void usesExternalApiUnlessMacIsChosen() {
        AiAnswerResult result = ask(1L, null);

        assertEquals("api", result.getAnswerModel());
        assertFalse(result.isModelSwitched());
        assertEquals("test", requests.poll().get("model").asText());
        assertTrue(macLoads.isEmpty() && macRequests.isEmpty());
        assertEquals("test", finishedTurns.get(result.getTurnId()).get("llmModel"));
        verify(sqlSession).update(eq(MAPPER + "addAiTurnUsage"), any());
    }

    @Test
    void refusesMacForNonAdmin() {
        for (Integer role : new Integer[] {1, 2, null}) {
            user.setRoleSeq(role);
            assertTrue(ask(1L, null, "mac").getAnswer().contains("관리자만"));
        }
        assertTrue(macLoads.isEmpty() && macRequests.isEmpty() && requests.isEmpty());
        verify(sqlSession, never()).insert(anyString(), any());
    }

    @Test
    void answersWithMacWithoutUsingCredit() {
        toolCall = TOOL_CALL;
        tokenOver = true;

        AiAnswerResult result = ask(1L, null, "mac");

        assertEquals("맥 답변", result.getAnswer());
        assertEquals("mac", result.getAnswerModel());
        assertFalse(result.isModelSwitched());
        JsonNode load = macLoads.poll();
        assertEquals("mac-test", load.get("model").asText());
        assertEquals("5m", load.get("keep_alive").asText());
        assertEquals("mac-test", macRequests.poll().get("model").asText());
        assertEquals(List.of("Bearer ollama", "Bearer ollama"), macKeys, "실제 OpenAI 키를 보내면 안 된다");
        assertTrue(requests.isEmpty());
        assertEquals("mac-test", finishedTurns.get(result.getTurnId()).get("llmModel"));
        verify(sqlSession, never()).update(eq(MAPPER + "addAiTurnUsage"), any());
    }

    @Test
    void switchesToExternalApiWhenMacFails() {
        macLoadStatus = 404;
        assertSwitched(ask(1L, null, "mac"));
        assertTrue(macRequests.isEmpty());

        // 답변 없이 끝난 경우
        macLoadStatus = 200;
        macOutput = "";
        assertSwitched(ask(1L, null, "mac"));

        // Mac mini에 연결할 수 없는 경우
        macServer.stop(0);
        assertSwitched(ask(1L, null, "mac"));
    }

    @Test
    void switchesWithinTimeLimitAndStartsOver() {
        toolCall = TOOL_CALL;
        macDelay = 10_000;

        long started = System.nanoTime();
        AiAnswerResult result = ask(1L, null, "mac");
        long seconds = Duration.ofNanos(System.nanoTime() - started).toSeconds();

        assertSwitched(result);
        assertTrue(seconds < 6, "제한 시간(2초)을 넘기면 기다리지 않아야 한다: " + seconds + "초");
        assertEquals(2, macRequests.size());
        // Mac mini가 부른 툴 결과는 외부 API에 넘기지 않고 질문부터 다시 보낸다
        assertEquals(1, requests.poll().get("input").size());
    }

    @Test
    void doesNotSwitchWhenCreditIsUsedUp() {
        tokenOver = true;
        macLoadStatus = 500;

        AiAnswerResult result = ask(1L, null, "mac");

        assertTrue(result.getAnswer().contains("월간 질문한도"));
        assertFalse(result.isModelSwitched());
        assertTrue(requests.isEmpty());
        assertEquals("04", finishedTurns.get(result.getTurnId()).get("aiFinishRscd"));
    }

    @Test
    void sendsCounselOnlyToAllowedHost() {
        assertThrows(IllegalStateException.class,
            () -> new MacChatService("http://example.com:11434", "mac-test", Duration.ofSeconds(1), "5m"));
    }

    private void assertSwitched(AiAnswerResult result) {
        assertEquals("답변", result.getAnswer());
        assertEquals("api", result.getAnswerModel());
        assertTrue(result.isModelSwitched());
        Map<String, Object> turn = finishedTurns.get(result.getTurnId());
        assertEquals("test", turn.get("llmModel"));
        assertEquals("01", turn.get("aiFinishRscd"));
        assertEquals("MAC_SWITCHED", turn.get("errorCode"));
    }
}
