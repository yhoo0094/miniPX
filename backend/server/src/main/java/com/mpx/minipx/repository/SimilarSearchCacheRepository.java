package com.mpx.minipx.repository;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.util.DigestUtils;

import io.lettuce.core.ClientOptions;
import io.lettuce.core.SocketOptions;
import jakarta.annotation.PreDestroy;

/**
 * 비슷한 상품 검색 결과를 Redis에 저장한다.
 * - 검색어 벡터: 상품이 바뀌어도 그대로 쓸 수 있다.
 * - 유사도 검색 결과(상품일련번호와 점수): 상품 색인이 바뀌면 버전을 올려 새로 만들게 한다.
 * Redis에 문제가 생기면 저장된 값이 없는 것으로 처리해 검색은 계속된다.
 */
@Repository
public class SimilarSearchCacheRepository {

    private static final Log log = LogFactory.getLog(SimilarSearchCacheRepository.class);

    private static final String VERSION_KEY = "similar:version";
    private static final Duration VECTOR_TTL = Duration.ofDays(30);
    private static final Duration HITS_TTL = Duration.ofDays(1);
    private static final Duration REDIS_TIMEOUT = Duration.ofMillis(500);   // 캐시 때문에 검색이 오래 멈추지 않게 짧게 둔다
    private static final long RETRY_DELAY_MS = 30_000;                      // Redis 오류 후 다시 시도하기까지의 시간

    private final StringRedisTemplate redis;
    private final LettuceConnectionFactory connectionFactory;   // 직접 만든 연결(닫아야 한다)

    private volatile long retryAt = 0;                  // 이 시각까지는 Redis를 쓰지 않는다
    private volatile boolean invalidatePending = false; // 버전을 올리지 못해 다시 올려야 하는지 여부

    @Autowired
    public SimilarSearchCacheRepository(LettuceConnectionFactory common) {
        // 공통 연결은 대기 시간이 10초라 같은 서버로 대기 시간만 짧은 연결을 따로 만든다
        LettuceClientConfiguration config = LettuceClientConfiguration.builder()
                .commandTimeout(REDIS_TIMEOUT)
                .clientOptions(ClientOptions.builder()
                        .socketOptions(SocketOptions.builder().connectTimeout(REDIS_TIMEOUT).build())
                        .build())
                .build();
        this.connectionFactory = new LettuceConnectionFactory(common.getStandaloneConfiguration(), config);
        this.connectionFactory.afterPropertiesSet();
        this.connectionFactory.start();
        this.redis = new StringRedisTemplate(connectionFactory);
    }

    // 시험용
    SimilarSearchCacheRepository(StringRedisTemplate redis) {
        this.connectionFactory = null;
        this.redis = redis;
    }

    @PreDestroy
    void close() {
        if (connectionFactory != null) {
            connectionFactory.destroy();
        }
    }

    // 현재 상품 색인 버전. 캐시를 쓸 수 없으면 null
    public String getVersion() {
        return call(() -> {
            String version = redis.opsForValue().get(VERSION_KEY);
            return version == null ? "0" : version;
        });
    }

    // 검색어 벡터 조회. 없으면 null
    public float[] getVector(String queryKey) {
        String value = call(() -> redis.opsForValue().get(vectorKey(queryKey)));
        if (value == null) {
            return null;
        }
        ByteBuffer buffer = ByteBuffer.wrap(Base64.getDecoder().decode(value));
        float[] vector = new float[buffer.remaining() / Float.BYTES];
        buffer.asFloatBuffer().get(vector);
        return vector;
    }

    // 검색어 벡터 저장
    public void saveVector(String queryKey, float[] vector) {
        ByteBuffer buffer = ByteBuffer.allocate(vector.length * Float.BYTES);
        buffer.asFloatBuffer().put(vector);
        String value = Base64.getEncoder().encodeToString(buffer.array());
        call(() -> {
            redis.opsForValue().set(vectorKey(queryKey), value, VECTOR_TTL);
            return null;
        });
    }

    // 유사도 검색 결과 조회(id, score). 없으면 null
    public List<Map<String, Object>> getHits(String version, String queryKey) {
        String value = version == null ? null : call(() -> redis.opsForValue().get(hitsKey(version, queryKey)));
        if (value == null) {
            return null;
        }
        List<Map<String, Object>> hits = new ArrayList<>();
        for (String hit : value.split(",")) {
            if (hit.isEmpty()) continue;
            String[] parts = hit.split(":");
            hits.add(Map.of("id", Long.valueOf(parts[0]), "score", Double.valueOf(parts[1])));
        }
        return hits;
    }

    // 유사도 검색 결과 저장. version은 검색을 시작하기 전에 읽은 값이어야 한다
    public void saveHits(String version, String queryKey, List<Map<String, Object>> hits) {
        if (version == null) {
            return;
        }
        List<String> values = new ArrayList<>();
        for (Map<String, Object> hit : hits) {
            values.add(hit.get("id") + ":" + hit.get("score"));
        }
        call(() -> {
            redis.opsForValue().set(hitsKey(version, queryKey), String.join(",", values), HITS_TTL);
            return null;
        });
    }

    // 상품 색인이 바뀌었을 때 호출한다(캐시를 껐다 켤 때 옛 결과가 나오지 않도록 꺼져 있어도 호출한다). 이전 버전의 결과는 더 쓰이지 않고 보관 기간이 지나면 지워진다
    public void invalidateHits() {
        try {
            redis.opsForValue().increment(VERSION_KEY);
            invalidatePending = false;
        } catch (RuntimeException e) {
            invalidatePending = true;
            fail(e);
        }
    }

    // Redis 오류가 나면 잠시 쓰지 않고 null을 돌려준다
    private <T> T call(Supplier<T> action) {
        if (System.currentTimeMillis() < retryAt) {
            return null;
        }
        if (invalidatePending) {
            invalidateHits();
            if (invalidatePending) {
                return null;
            }
        }
        try {
            return action.get();
        } catch (RuntimeException e) {
            fail(e);
            return null;
        }
    }

    private void fail(RuntimeException e) {
        retryAt = System.currentTimeMillis() + RETRY_DELAY_MS;
        log.warn("비슷한 상품 캐시를 쓸 수 없어 30초 동안 캐시 없이 검색합니다: " + e.getClass().getSimpleName());
    }

    private String vectorKey(String queryKey) {
        return "similar:vector:" + hash(queryKey);
    }

    private String hitsKey(String version, String queryKey) {
        return "similar:hits:" + version + ":" + hash(queryKey);
    }

    // 검색어를 그대로 남기지 않고 키 길이도 일정하게 한다
    private String hash(String value) {
        return DigestUtils.md5DigestAsHex(value.getBytes(StandardCharsets.UTF_8));
    }
}
