package com.mpx.minipx.service.common;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.core.env.Environment;

import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.web.reactive.function.client.ClientRequest;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.BodyInserters;
import org.springframework.web.reactive.function.client.WebClient;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mpx.minipx.controller.common.BaseController;
import com.mpx.minipx.framework.util.Constant;
import com.mpx.minipx.framework.config.OpenAIConfig;
import com.mpx.minipx.framework.exception.EmbeddingUnavailableException;
import com.mpx.minipx.framework.exception.OpenAIBlockedException;
import com.mpx.minipx.repository.SimilarSearchCacheRepository;

import reactor.netty.http.client.HttpClient;

@Service
public class QdrantService {
	protected static final Log log = LogFactory.getLog(BaseController.class);	
	
    private final WebClient webClient;
    private final WebClient embedWebClient;
    private final ObjectMapper objectMapper;    
    private final String model;
    private final String queryPrefix;        // 모델이 권장하는 검색어 앞 문구(없으면 빈 값)
    private final String itemCollection;     // 모델마다 벡터가 달라 컬렉션도 따로 쓴다
    private final String manualCollection;
    private final Duration embeddingTimeout;

    // Mac mini의 Ollama로 허용하는 주소(개발 PC는 SSH 터널, 운영은 컨테이너에서 Mac으로 접속)
    private static final Set<String> OLLAMA_HOSTS = Set.of("127.0.0.1", "localhost", "host.docker.internal");
    
    @Autowired
    private SqlSessionTemplate sqlSession;    

    @Autowired
    private SimilarSearchCacheRepository similarSearchCache;

    public QdrantService(
            Environment environment,
            @Value("${qdrant.api-key:${QDRANT_API_KEY:}}") String qdrantApiKey,
            @Value("${qdrant.base-url}") String baseUrl,

            ObjectMapper objectMapper

    ) {
        boolean macTest = OpenAIConfig.isMacTest(environment);

        if (macTest && qdrantApiKey.isBlank()) {
            throw new IllegalStateException("시험 환경에는 Qdrant API 키가 필요합니다.");
        }

        WebClient.Builder qdrant = newClientBuilder().baseUrl(baseUrl);
        if (!qdrantApiKey.isBlank()) {
            // 키를 사용하는 경우 설정 주소와 실제 요청 목적지를 모두 검사한다.
            if (!"http://qdrant:6333".equals(baseUrl) && !"http://qdrant:6333/".equals(baseUrl)) {
                throw new IllegalStateException("허용되지 않은 Qdrant 인증 주소입니다.");
            }
            qdrant.filter((request, next) -> {
                URI target = request.url();
                if (!"http".equals(target.getScheme()) || !"qdrant:6333".equals(target.getRawAuthority())) {
                    throw new IllegalStateException("허용되지 않은 Qdrant 요청 목적지입니다.");
                }
                return next.exchange(ClientRequest.from(request)
                        .headers(headers -> headers.set("api-key", qdrantApiKey))
                        .build());
            });
        }
        this.webClient = qdrant.build();
        this.objectMapper = objectMapper;

        // 임베딩을 계산할 곳: openai 또는 ollama(Mac mini)
        String provider = environment.getRequiredProperty("embedding.provider").trim();
        if (!Set.of("openai", "ollama").contains(provider)) {
            throw new IllegalStateException("embedding.provider는 openai 또는 ollama만 쓸 수 있습니다.");
        }
        String prefix = "embedding." + provider + ".";
        this.itemCollection = environment.getRequiredProperty(prefix + "item-collection");
        this.manualCollection = environment.getRequiredProperty(prefix + "manual-collection");
        this.queryPrefix = environment.getProperty(prefix + "query-prefix", "");
        this.embeddingTimeout = environment.getRequiredProperty("embedding.timeout", Duration.class);

        // 시험 환경에서는 임베딩 설정을 읽거나 임베딩 클라이언트를 생성하지 않는다.
        if (macTest) {
            this.embedWebClient = null;
            this.model = null;
            return;
        }
        String embeddingUrl = environment.getRequiredProperty(prefix + "base-url");
        WebClient.Builder embedding = newClientBuilder()
                .baseUrl(embeddingUrl)
                .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE);
        if ("openai".equals(provider)) {
            // OpenAI 키는 OpenAI로 보낼 때만 넣는다
            if (!"https://api.openai.com/v1".equals(embeddingUrl)) {
                throw new IllegalStateException("허용되지 않은 OpenAI 주소입니다.");
            }
            embedding.defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + environment.getRequiredProperty("openai.api-key"));
        } else {
            URI target = URI.create(embeddingUrl);
            if (!"http".equals(target.getScheme()) || target.getHost() == null || !OLLAMA_HOSTS.contains(target.getHost())) {
                throw new IllegalStateException("허용되지 않은 Ollama 주소입니다.");
            }
        }
        this.embedWebClient = embedding.build();
        this.model = environment.getRequiredProperty(prefix + "model");
        log.info("임베딩 설정: " + provider + " / " + model + " / " + itemCollection + ", " + manualCollection);
    }

    public void requireEmbeddingAllowed() {
        if (embedWebClient == null) {
            throw new OpenAIBlockedException();
        }
    }

    private static WebClient.Builder newClientBuilder() {
        return WebClient.builder()
                .clientConnector(new ReactorClientHttpConnector(HttpClient.create().followRedirect(false)));
    }

    /**
     * @메소드명: searchItems
     * @작성자: KimSangMin
     * @생성일: 2025. 12. 17.
     * @설명: Qdrant 상품 검색
     */
    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> searchItems(float[] vector, int topK, String itemTypeCodeNm) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("vector", vector);
        body.put("limit", topK);
        body.put("with_payload", true);

        if (itemTypeCodeNm != null && !itemTypeCodeNm.isBlank()) {
            Map<String, Object> filter = Map.of(
                "must", List.of(
                    Map.of(
                        "key", "itemTypeCodeNm",
                        "match", Map.of("value", itemTypeCodeNm)
                    )
                )
            );
            body.put("filter", filter);
        }

        Map<String, Object> resp = webClient.post()
            .uri("/collections/" + itemCollection + "/points/search")
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue(body)
            .retrieve()
            .bodyToMono(new ParameterizedTypeReference<Map<String, Object>>() {})
            .block();

        if (resp == null) return List.of();
        Object result = resp.get("result");
        return (result instanceof List) ? (List<Map<String, Object>>) result : List.of();
    }
    
    /**
     * @메소드명: searchManuals
     * @작성자: KimSangMin
     * @생성일: 2026. 1. 9.
     * @설명: Qdrant 매뉴얼 검색
     */
    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> searchManuals(float[] vector, int topK, String manualDvcdNm) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("vector", vector);
        body.put("limit", topK);
        body.put("with_payload", true);

        if (manualDvcdNm != null && !manualDvcdNm.isBlank()) {
            Map<String, Object> filter = Map.of(
                "must", List.of(
                    Map.of(
                        "key", "manualDvcdNm",
                        "match", Map.of("value", manualDvcdNm)
                    )
                )
            );
            body.put("filter", filter);
        }

        Map<String, Object> resp = webClient.post()
            .uri("/collections/" + manualCollection + "/points/search")
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue(body)
            .retrieve()
            .bodyToMono(new ParameterizedTypeReference<Map<String, Object>>() {})
            .block();

        if (resp == null) return List.of();
        Object result = resp.get("result");
        return (result instanceof List) ? (List<Map<String, Object>>) result : List.of();
    }    
    
    /**
     * @메소드명: qdrantUpsertItem
     * @작성자: KimSangMin
     * @생성일: 2025. 12. 20.
     * @설명: Qdrant 상품정보 저장(임베딩)
     */
    public Map<String, Object> qdrantUpsertItem(Map<String, Object> inData) {
        requireEmbeddingAllowed();
        Map<String, Object> result = new HashMap<>();
        //코드명 조회 떄문에 select 필요
        Map<String, Object> item = sqlSession.selectOne("com.mpx.minipx.mapper.QdrantMapper.qdrantSelectItem", inData);

        String text = buildEmbeddingTextItem(item);
        float[] vector = embed(text);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("itemSeq", item.get("itemSeq"));
        payload.put("itemTypeCodeNm", item.get("itemTypeCodeNm"));
        payload.put("itemDtlTypeCodeNm", item.get("itemDtlTypeCodeNm"));
        payload.put("text", text);

        Map<String, Object> point = new LinkedHashMap<>();
        point.put("id", item.get("itemSeq"));
        point.put("vector", vector);
        point.put("payload", payload);

        upsertPoints(List.of(point), itemCollection);
        similarSearchCache.invalidateHits();

        result.put("success", true);
        return result;
    }    
    
    /**
     * @메소드명: qdrantUpsertManual
     * @작성자: KimSangMin
     * @생성일: 2026. 1. 8.
     * @설명: Qdrant 매뉴얼 정보 저장(임베딩)
     */
    public Map<String, Object> qdrantUpsertManual(Map<String, Object> inData) {
        requireEmbeddingAllowed();
        Map<String, Object> result = new HashMap<>();
        
        //코드명 조회 떄문에 select 필요
        Map<String, Object> manual = sqlSession.selectOne("com.mpx.minipx.mapper.QdrantMapper.qdrantSelectManual", inData);

        String text = buildEmbeddingTextManual(manual);
        float[] vector = embed(text);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("manualSeq", manual.get("manualSeq"));
        payload.put("manualDvcdNm", manual.get("manualDvcdNm"));
        payload.put("text", text);

        Map<String, Object> point = new LinkedHashMap<>();
        point.put("id", manual.get("manualSeq"));
        point.put("vector", vector);
        point.put("payload", payload);

        upsertPoints(List.of(point), manualCollection);

        result.put("success", true);
        return result;
    }
    
    /**
     * @메소드명: upsertAllItem
     * @작성자: KimSangMin
     * @생성일: 2025. 12. 17.
     * @설명: 모든 상품 정보를 Qdrant에 저장
     */    
    public Map<String, Object> upsertAllItem(Map<String, Object> inData) {
        requireEmbeddingAllowed();
    	Map<String, Object> result = new HashMap<>();
    	
    	//상품 조회
        List<Map<String, Object>> rows = sqlSession.selectList("com.mpx.minipx.mapper.QdrantMapper.qdrantSelectItem");

        //벡터를 모두 만든 뒤에 컬렉션을 바꾼다(중간에 실패해도 기존 색인이 남는다)
        List<Map<String, Object>> points = new ArrayList<>(rows.size());
        for (int i = 0; i < rows.size(); i++) {
        	Map<String, Object> p = rows.get(i);

            String text = buildEmbeddingTextItem(p);
            float[] vec = embed(text);

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("itemSeq", p.get("itemSeq"));
            payload.put("itemTypeCodeNm", p.get("itemTypeCodeNm"));
            payload.put("itemDtlTypeCodeNm", p.get("itemDtlTypeCodeNm"));
            payload.put("text", text);

            Map<String, Object> point = new LinkedHashMap<>();
            point.put("id", p.get("itemSeq"));
            point.put("vector", vec);
            point.put("payload", payload);

            points.add(point);
        }
        try {
            replaceCollection(itemCollection, points, List.of("itemTypeCodeNm", "itemDtlTypeCodeNm"));
        } finally {
            similarSearchCache.invalidateHits();   // 중간에 실패해도 색인은 이미 바뀌었을 수 있다
        }
        
        result.put(Constant.RESULT, Constant.RESULT_SUCCESS);
        result.put("total", rows.size());
        result.put("msg", rows.size() + "건 저장하였습니다.");
    	return result;        
    }
    
    /**
     * @메소드명: upsertAllManual
     * @작성자: KimSangMin
     * @생성일: 2026. 1. 9.
     * @설명: 모든 매뉴얼 정보를 Qdrant에 저장
     */
    public Map<String, Object> upsertAllManual(Map<String, Object> inData) {
        requireEmbeddingAllowed();
    	Map<String, Object> result = new HashMap<>();
    	
    	//매뉴얼 조회
        List<Map<String, Object>> rows = sqlSession.selectList("com.mpx.minipx.mapper.QdrantMapper.qdrantSelectManual");

        //벡터를 모두 만든 뒤에 컬렉션을 바꾼다(중간에 실패해도 기존 색인이 남는다)
        List<Map<String, Object>> points = new ArrayList<>(rows.size());
        for (int i = 0; i < rows.size(); i++) {
        	Map<String, Object> manual = rows.get(i);

            String text = buildEmbeddingTextManual(manual);
            float[] vector = embed(text);

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("manualSeq", manual.get("manualSeq"));
            payload.put("manualDvcdNm", manual.get("manualDvcdNm"));
            payload.put("text", text);

            Map<String, Object> point = new LinkedHashMap<>();
            point.put("id", manual.get("manualSeq"));
            point.put("vector", vector);
            point.put("payload", payload);

            points.add(point);
        }
        replaceCollection(manualCollection, points, List.of("manualDvcdNm"));
        
        result.put(Constant.RESULT, Constant.RESULT_SUCCESS);
        result.put("total", rows.size());
        result.put("msg", rows.size() + "건 저장하였습니다.");
    	return result;        
    }       
    
    /**
     * @메소드명: replaceCollection
     * @작성자: KimSangMin
     * @생성일: 2026. 12. 23.
     * @설명: 컬렉션을 새로 만들고 데이터 전체를 저장(벡터 크기는 모델이 만든 값에 맞춘다)
     */
    private void replaceCollection(String collectionName, List<Map<String, Object>> points, List<String> indexFields) {
        int size = points.isEmpty() ? embed("준비").length : ((float[]) points.get(0).get("vector")).length;

        //기존 컬렉션 제거(없으면 Qdrant가 그대로 성공 처리)
        webClient.delete()
            .uri("/collections/" + collectionName)
            .retrieve()
            .toBodilessEntity()
            .block();

        //컬렉션 생성
        webClient.put()
            .uri("/collections/" + collectionName)
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue(Map.of("vectors", Map.of("size", size, "distance", "Cosine")))
            .retrieve()
            .toBodilessEntity()
            .block();

        //인덱스 생성
        for (String field : indexFields) {
            createKeywordIndex(collectionName, field);
        }

        //데이터 적재
        final int batchSize = 10;
        for (int start = 0; start < points.size(); start += batchSize) {
            upsertPoints(points.subList(start, Math.min(start + batchSize, points.size())), collectionName);
        }
        log.info("저장 완료(" + collectionName + ", " + points.size() + "건)");
    }

    /**
     * @메소드명: qdrantDeleteItem
     * @작성자: KimSangMin
     * @생성일: 2026. 12. 23.
     * @설명: Qdrant 상품 삭제
     */
    public void qdrantDeleteItem(Object itemSeq) {
        qdrantDeletePoint(itemSeq, itemCollection);
        similarSearchCache.invalidateHits();
    }

    /**
     * @메소드명: qdrantDeleteManual
     * @작성자: KimSangMin
     * @생성일: 2026. 12. 23.
     * @설명: Qdrant 매뉴얼 삭제
     */
    public void qdrantDeleteManual(Object manualSeq) {
        qdrantDeletePoint(manualSeq, manualCollection);
    }

    /**
     * @메소드명: qdrantDeletePoint
     * @작성자: KimSangMin
     * @생성일: 2025. 12. 22.
     * @설명: Qdrant 데이터 삭제
     */
    private void qdrantDeletePoint(Object seq, String collection_name) {
        try {
            Map<String, Object> body = Map.of(
                "points", List.of(Long.valueOf(String.valueOf(seq)))
            );

            webClient.post()
                .uri("/collections/" + collection_name + "/points/delete?wait=true")
                .header(HttpHeaders.CONTENT_TYPE, "application/json")
                .accept(MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .retrieve()
                .toBodilessEntity()
                .block();

        } catch (Exception e) {
            throw new RuntimeException("Qdrant delete failed", e);
        }
    }
    
    /**
     * @메소드명: upsertPoints
     * @작성자: KimSangMin
     * @생성일: 2025. 12. 17.
     * @설명: Qdrant에 데이터 저장
     */
    public void upsertPoints(List<Map<String, Object>> points, String collection_name) {
        try {
            Map<String, Object> body = Map.of("points", points);

            byte[] jsonBytes = objectMapper.writeValueAsBytes(body); // ✅ UTF-8 바이트로 생성됨

            webClient.put()
                    .uri("/collections/" + collection_name + "/points?wait=true")
                    .header(HttpHeaders.CONTENT_TYPE, "application/json; charset=UTF-8")
                    .accept(MediaType.APPLICATION_JSON)
                    .body(BodyInserters.fromResource(new ByteArrayResource(jsonBytes)))
                    .retrieve()
                    .toBodilessEntity()
                    .block();

        } catch (Exception e) {
            throw new RuntimeException("Qdrant upsert failed", e);
        }
    }    
    
    /**
     * @메소드명: buildEmbeddingTextItem
     * @작성자: KimSangMin
     * @생성일: 2025. 12. 17.
     * @설명: 상품 임베딩 텍스트 생성
     *        상품명과 분류만 넣는다. 상품 설명(RMRK)은 여러 상품이 같은 문구를 써서
     *        넣으면 오히려 유사도 검색 정확도가 떨어진다. 형식을 바꾸면 전체 색인을 다시 만들어야 한다.
     */
    private String buildEmbeddingTextItem(Map p) {
        return String.format(
            "상품명: %s / 분류: %s > %s",
            nullToEmpty((String)p.get("itemNm")),
            nullToEmpty((String)p.get("itemTypeCodeNm")),
            nullToEmpty((String)p.get("itemDtlTypeCodeNm"))
        );
    }

    /**
     * @메소드명: buildItemSearchText
     * @작성자: KimSangMin
     * @생성일: 2026. 12. 19.
     * @설명: 상품 목록 검색어를 상품 임베딩 텍스트와 같은 형식으로 만든다(유사도 정확도 향상)
     *        모델이 권장하는 검색어 형식이 따로 있으면 embedQuery에서 그 형식을 쓰므로 그대로 둔다.
     */
    public String buildItemSearchText(String keyword) {
        return queryPrefix.isEmpty() ? "상품명: " + keyword : keyword;
    }
    
    /**
     * @메소드명: buildEmbeddingTextManual
     * @작성자: KimSangMin
     * @생성일: 2026. 1. 8.
     * @설명: 매뉴얼 임베딩 텍스트 생성
     */
    private String buildEmbeddingTextManual(Map p) {
        // 너무 길게 하지 말고, 핵심 필드만
        return String.format(
            "manualTitle:%s | manualDvcdNm:%s | manualContent:%s",
            nullToEmpty((String)p.get("manualTitle")),
            nullToEmpty((String)p.get("manualDvcdNm")),
            nullToEmpty((String)p.get("manualContent"))
        );
    }    

    /**
     * @메소드명: nullToEmpty
     * @작성자: KimSangMin
     * @생성일: 2025. 12. 17.
     * @설명: null 방지
     */
    private String nullToEmpty(String s) {
        return (s == null) ? "" : s.trim();
    }
    
    /**
     * @메소드명: createKeywordIndex
     * @작성자: KimSangMin
     * @생성일: 2025. 12. 17.
     * @설명: 컬렉션에 인덱스 생성
     */
    private void createKeywordIndex(String collectionName, String field) {
	  Map<String, Object> idx = Map.of(
	    "field_name", field,
	    "field_schema", "keyword"
	  );

	  webClient.put()
	    .uri("/collections/" + collectionName + "/index")
	    .contentType(MediaType.APPLICATION_JSON)
	    .bodyValue(idx)
	    .retrieve()
	    .toBodilessEntity()
	    .block();
	}    
    
    /**
     * @메소드명: embedQuery
     * @작성자: KimSangMin
     * @생성일: 2026. 12. 23.
     * @설명: 검색어 임베딩 처리(모델이 권장하는 문구를 앞에 붙인다)
     */
    public float[] embedQuery(String query) {
        return embed(queryPrefix + query);
    }

    /**
     * @메소드명: getQueryKey
     * @작성자: KimSangMin
     * @생성일: 2026. 12. 29.
     * @설명: 검색어 임베딩을 구분하는 값(모델이나 색인, 검색어 형식이 바뀌면 달라진다)
     */
    public String getQueryKey(String query) {
        return itemCollection + "|" + model + "|" + queryPrefix + query;
    }

    /**
     * @메소드명: embed
     * @작성자: KimSangMin
     * @생성일: 2025. 12. 17.
     * @설명: 저장할 문자열 임베딩 처리. 검색어는 embedQuery를 쓴다.
     */
    @SuppressWarnings("unchecked")
    private float[] embed(String text) {
        requireEmbeddingAllowed();
        Map<String, Object> body = Map.of(
                "model", model,
                "input", text
        );

        Map<String, Object> resp;
        try {
            resp = embedWebClient.post()
                    .uri("/embeddings")
                    .bodyValue(body)
                    .retrieve()
                    .bodyToMono(new ParameterizedTypeReference<Map<String, Object>>() {})
                    .timeout(embeddingTimeout)
                    .block();
        } catch (Exception e) {
            throw new EmbeddingUnavailableException(e);
        }

        if (resp == null) throw new IllegalStateException("Embeddings response is null");

        // resp.data[0].embedding => List<Number>
        List<Map<String, Object>> data = (List<Map<String, Object>>) resp.get("data");
        if (data == null || data.isEmpty()) throw new IllegalStateException("Embeddings data empty");

        List<Number> emb = (List<Number>) data.get(0).get("embedding");
        if (emb == null || emb.isEmpty()) throw new IllegalStateException("Embedding empty");

        float[] vec = new float[emb.size()];
        for (int i = 0; i < emb.size(); i++) {
            vec[i] = emb.get(i).floatValue();
        }
        return vec;
    }    
}
    
