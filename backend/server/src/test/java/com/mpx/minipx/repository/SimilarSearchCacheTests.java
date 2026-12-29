package com.mpx.minipx.repository;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mpx.minipx.service.admin.MngPoliService;
import com.mpx.minipx.service.common.QdrantService;
import com.mpx.minipx.service.market.ItemService;
import com.sun.net.httpserver.HttpServer;

// 비슷한 상품 캐시를 확인한다. DB, Redis, Qdrant 없이 실행한다.
class SimilarSearchCacheTests {

    private static final float[] VECTOR = { 0.1f, -0.25f, 1.0f / 3 };

    private final Map<String, String> store = new HashMap<>();   // Redis 대신 쓰는 저장소
    private boolean redisDown = false;
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final QdrantService qdrant = mock(QdrantService.class);
    private final SqlSessionTemplate sqlSession = mock(SqlSessionTemplate.class);
    private final MngPoliService poli = new MngPoliService();
    private String poliVal = "Y";   // tb_poli의 캐시 사용 여부

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenAnswer(call -> {
            if (redisDown) throw new RedisConnectionFailureException("시험");
            return values;
        });
        when(values.get(anyString())).thenAnswer(call -> store.get((String) call.getArgument(0)));
        doAnswer(call -> store.put(call.getArgument(0), call.getArgument(1)))
                .when(values).set(anyString(), anyString(), any(Duration.class));
        when(values.increment(anyString())).thenAnswer(call ->
                Long.valueOf(store.merge(call.getArgument(0), "1", (a, b) -> String.valueOf(Long.parseLong(a) + 1))));

        when(qdrant.buildItemSearchText(anyString())).thenAnswer(call -> call.getArgument(0));
        when(qdrant.getQueryKey(anyString())).thenAnswer(call -> call.getArgument(0));
        when(qdrant.embedQuery(anyString())).thenReturn(VECTOR);
        when(qdrant.searchItems(any(), anyInt(), any())).thenReturn(List.of(
                Map.of("id", 5, "score", 0.81234567), Map.of("id", 3, "score", 0.8), Map.of("id", 9, "score", 0.1)));
        when(sqlSession.selectList(anyString(), any())).thenReturn(List.of(Map.of("itemSeq", 5)));
        when(sqlSession.selectOne(contains("getPoliVal"), any())).thenAnswer(call -> {
            if ("오류".equals(poliVal)) throw new IllegalStateException("시험");
            return poliVal;
        });
        ReflectionTestUtils.setField(poli, "sqlSession", sqlSession);
    }

    private ItemService itemService(SimilarSearchCacheRepository cache) {
        ItemService service = new ItemService(qdrant, cache, poli);
        ReflectionTestUtils.setField(service, "sqlSession", sqlSession);
        ReflectionTestUtils.setField(service, "similarMinScore", 0.42);
        ReflectionTestUtils.setField(service, "similarScoreGap", 0.07);
        ReflectionTestUtils.setField(service, "similarLimit", 10);
        return service;
    }

    private void search(ItemService service, String itemNm) {
        Map<String, Object> result = service.getSimilarItemList(new HashMap<>(Map.of("itemNm", itemNm)));
        assertEquals(List.of(Map.of("itemSeq", 5)), result.get("OUT_DATA"));
    }

    private void verifyCalls(int embeddings, int searches) {
        verify(qdrant, times(embeddings)).embedQuery(anyString());
        verify(qdrant, times(searches)).searchItems(any(), anyInt(), any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void 같은_검색어는_다시_계산하지_않고_같은_상품을_DB에서_읽는다() {
        ItemService service = itemService(new SimilarSearchCacheRepository(redis));
        search(service, "라면");
        search(service, " 라면 ");
        verifyCalls(1, 1);

        ArgumentCaptor<Object> params = ArgumentCaptor.forClass(Object.class);
        verify(sqlSession, times(2)).selectList(anyString(), params.capture());
        for (Object param : params.getAllValues()) {
            assertEquals(List.of(5L, 3L), ((Map<String, Object>) param).get("itemSeqList"));
        }
    }

    @Test
    void 상품이_바뀌면_벡터는_다시_쓰고_검색만_새로_한다() {
        SimilarSearchCacheRepository cache = new SimilarSearchCacheRepository(redis);
        ItemService service = itemService(cache);
        search(service, "라면");
        cache.invalidateHits();
        search(service, "라면");
        verifyCalls(1, 2);

        ArgumentCaptor<float[]> vectors = ArgumentCaptor.forClass(float[].class);
        verify(qdrant, times(2)).searchItems(vectors.capture(), anyInt(), any());
        assertArrayEquals(VECTOR, vectors.getAllValues().get(1));
    }

    @Test
    void 검색_중에_상품이_바뀌면_그_결과를_다시_쓰지_않는다() {
        SimilarSearchCacheRepository cache = new SimilarSearchCacheRepository(redis);
        ItemService service = itemService(cache);
        when(qdrant.embedQuery(anyString())).thenAnswer(call -> {
            cache.invalidateHits();
            return VECTOR;
        });
        search(service, "라면");
        search(service, "라면");
        verifyCalls(1, 2);
    }

    @Test
    void Redis에_문제가_있어도_검색하고_복구되면_옛_결과를_버린다() {
        SimilarSearchCacheRepository cache = new SimilarSearchCacheRepository(redis);
        ItemService service = itemService(cache);
        search(service, "라면");

        redisDown = true;
        cache.invalidateHits();   // 상품이 바뀌었지만 버전을 올리지 못한다
        search(service, "라면");
        verifyCalls(2, 2);

        redisDown = false;
        ReflectionTestUtils.setField(cache, "retryAt", 0L);   // 30초가 지난 상태
        search(service, "라면");
        verifyCalls(2, 3);
    }

    @Test
    void 캐시를_끄면_바로_쓰지_않고_켜면_꺼진_동안_바뀐_상품을_반영한다() {
        SimilarSearchCacheRepository cache = new SimilarSearchCacheRepository(redis);
        ItemService service = itemService(cache);
        search(service, "라면");

        poliVal = "N";
        search(service, "라면");
        search(service, "라면");
        verifyCalls(3, 3);

        cache.invalidateHits();   // 꺼져 있는 동안 상품이 바뀐다
        poliVal = "Y";
        search(service, "라면");
        verifyCalls(3, 4);
    }

    @Test
    void 정책이_없거나_읽지_못하면_캐시를_쓴다() {
        ItemService service = itemService(new SimilarSearchCacheRepository(redis));
        poliVal = null;
        search(service, "라면");
        poliVal = "오류";
        search(service, "라면");
        verifyCalls(1, 1);
    }

    @Test
    void 긴_검색어는_저장하지_않는다() {
        ItemService service = itemService(new SimilarSearchCacheRepository(redis));
        search(service, "가".repeat(51));
        assertEquals(Map.of(), store);
        verify(qdrant, never()).getQueryKey(anyString());
    }

    @Test
    void 상품을_색인하거나_지우면_저장된_결과를_버린다() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            exchange.getRequestBody().readAllBytes();
            byte[] body = "{\"data\":[{\"embedding\":[0.1,0.2]}]}".getBytes();
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort();
            MockEnvironment environment = new MockEnvironment()
                    .withProperty("embedding.provider", "ollama").withProperty("embedding.timeout", "5s")
                    .withProperty("embedding.ollama.base-url", url).withProperty("embedding.ollama.model", "시험모델")
                    .withProperty("embedding.ollama.item-collection", "items").withProperty("embedding.ollama.manual-collection", "manuals");
            environment.setConversionService(new ApplicationConversionService());
            SimilarSearchCacheRepository cache = mock(SimilarSearchCacheRepository.class);
            QdrantService service = new QdrantService(environment, "", url, new ObjectMapper());
            ReflectionTestUtils.setField(service, "sqlSession", sqlSession);
            ReflectionTestUtils.setField(service, "similarSearchCache", cache);
            Map<String, Object> item = Map.of("itemSeq", 5, "itemNm", "라면", "itemTypeCodeNm", "식품", "itemDtlTypeCodeNm", "면류");
            when(sqlSession.selectOne(anyString(), any())).thenReturn(item);
            when(sqlSession.selectList(anyString())).thenReturn(List.of(item));

            service.qdrantUpsertItem(Map.of("itemSeq", 5));
            verify(cache, times(1)).invalidateHits();
            service.qdrantDeleteItem(5);
            verify(cache, times(2)).invalidateHits();
            service.upsertAllItem(Map.of());
            verify(cache, times(3)).invalidateHits();
        } finally {
            server.stop(0);
        }
    }
}
