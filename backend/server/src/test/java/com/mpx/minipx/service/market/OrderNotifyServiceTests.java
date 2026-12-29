package com.mpx.minipx.service.market;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mpx.minipx.entity.TbUser;
import com.mpx.minipx.framework.config.AsyncConfig;
import com.mpx.minipx.repository.TbUserRepository;
import com.mpx.minipx.service.common.QdrantService;
import com.mpx.minipx.service.common.TelegramService;
import com.sun.net.httpserver.HttpServer;

// DB와 텔레그램 없이 실행한다. 텔레그램은 PC 안의 가짜 서버로 대신한다.
class OrderNotifyServiceTests {

    private static final String PREFIX = "com.mpx.minipx.mapper.";
    private final BlockingQueue<JsonNode> messages = new LinkedBlockingQueue<>();
    private final BlockingQueue<String> paths = new LinkedBlockingQueue<>();
    private volatile int status = 200;
    private HttpServer server;
    private AnnotationConfigApplicationContext context;
    private SqlSessionTemplate sqlSession;

    @Configuration
    @EnableTransactionManagement
    @Import({ AsyncConfig.class, OrderNotifyService.class })
    static class Config {
        // DB 없이 커밋과 롤백 시점만 흉내 낸다
        @Bean
        PlatformTransactionManager transactionManager() {
            return new AbstractPlatformTransactionManager() {
                @Override protected Object doGetTransaction() { return new Object(); }
                @Override protected void doBegin(Object tx, org.springframework.transaction.TransactionDefinition d) { }
                @Override protected void doCommit(DefaultTransactionStatus s) { }
                @Override protected void doRollback(DefaultTransactionStatus s) { }
            };
        }
    }

    @BeforeEach
    void setUp() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            paths.add(exchange.getRequestURI().getPath());
            messages.add(new ObjectMapper().readTree(exchange.getRequestBody()));
            byte[] body = "{}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();

        sqlSession = mock(SqlSessionTemplate.class);
        when(sqlSession.insert(anyString(), any())).thenReturn(1);
        when(sqlSession.update(anyString(), any())).thenReturn(1);
        when(sqlSession.delete(anyString(), any())).thenReturn(1);
        when(sqlSession.selectList(org.mockito.ArgumentMatchers.eq(PREFIX + "ItemDetailMapper.getItemDetail"), any()))
                .thenReturn(List.of(Map.of("itemNm", "새우깡")));
        when(sqlSession.selectList(org.mockito.ArgumentMatchers.eq(PREFIX + "BasketMapper.getBasketList"), any()))
                .thenReturn(List.of(
                        Map.of("itemSeq", 1L, "itemNm", "콜라", "price", 1000, "cnt", 6, "unit", 6),
                        Map.of("itemSeq", 2L, "itemNm", "비누", "price", 500, "cnt", 2, "unit", 1),
                        Map.of("itemSeq", 3L, "itemNm", "주문 안 함", "price", 9, "cnt", 9, "unit", 1)));

        TbUser user = mock(TbUser.class);
        when(user.getUserNm()).thenReturn("홍길동");
        TbUserRepository users = mock(TbUserRepository.class);
        when(users.findByUserSeq(7L)).thenReturn(user);
        TbUser guest = mock(TbUser.class);
        when(guest.getRoleSeq()).thenReturn(2);
        when(users.findByUserSeq(8L)).thenReturn(guest);

        context = new AnnotationConfigApplicationContext();
        context.registerBean(SqlSessionTemplate.class, () -> sqlSession);
        context.registerBean(TbUserRepository.class, () -> users);
        context.registerBean(TelegramService.class, () -> telegram("시험토큰"));
        context.register(Config.class);
        context.refresh();
    }

    @AfterEach
    void tearDown() {
        context.close();
        server.stop(0);
    }

    private TelegramService telegram(String token) {
        return new TelegramService("http://127.0.0.1:" + server.getAddress().getPort(), token, "100");
    }

    private String nextText() throws InterruptedException {
        JsonNode message = messages.poll(5, TimeUnit.SECONDS);
        return message == null ? null : message.get("text").asText();
    }

    private Map<String, Object> basketInput() {
        // 실제 요청처럼 Integer로 넣는다
        return new HashMap<>(Map.of("userSeq", 7, "itemSeqList", List.of(1, 2)));
    }

    private BasketService basketService() {
        BasketService service = new BasketService(context);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "sqlSession", sqlSession);
        return service;
    }

    @Test
    void 상품상세_주문은_낱개_수량과_금액을_보낸다() throws Exception {
        ItemDetailService service = new ItemDetailService(mock(QdrantService.class), context);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "sqlSession", sqlSession);
        service.requestOrder(new HashMap<>(Map.of("userSeq", 7, "itemSeq", 1, "price", 1200, "unit", 10, "cnt", 2)));

        assertEquals("🛒 새 주문이 들어왔습니다.\n주문자: 홍길동\n\n- 새우깡 20개 / 24,000원\n\n합계: 24,000원", nextText());
        assertEquals("/bot시험토큰/sendMessage", paths.poll());
    }

    @Test
    void 장바구니_주문은_커밋된_뒤에_고른_상품만_보낸다() throws Exception {
        TransactionTemplate tx = new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
        tx.executeWithoutResult(s -> {
            try {
                basketService().insertOrder(basketInput());
                assertNull(messages.poll(500, TimeUnit.MILLISECONDS), "커밋 전에는 보내면 안 된다");
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        assertEquals("🛒 새 주문이 들어왔습니다.\n주문자: 홍길동\n\n- 콜라 6개 / 6,000원\n- 비누 2개 / 1,000원\n\n합계: 7,000원", nextText());
    }

    @Test
    void 장바구니_주문이_롤백되면_보내지_않는다() throws Exception {
        TransactionTemplate tx = new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
        tx.executeWithoutResult(s -> {
            try {
                basketService().insertOrder(basketInput());
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
            s.setRollbackOnly();
        });
        assertNull(messages.poll(1, TimeUnit.SECONDS));
    }

    @Test
    void 신규상품_주문은_요청_내용을_보낸다() throws Exception {
        ItemNewService service = new ItemNewService(context);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "sqlSession", sqlSession);
        service.insertNewOrder(new HashMap<>(Map.of("userSeq", 7, "itemNm", "<신상> 과자", "cnt", "3", "newOrderDtl", "매운맛")), null);

        assertEquals("🆕 신규상품 주문이 들어왔습니다.\n주문자: 홍길동\n\n- <신상> 과자 3개\n\n요청 내용: 매운맛", nextText());
    }

    @Test
    void 게스트_주문은_보내지_않는다() throws Exception {
        ItemDetailService service = new ItemDetailService(mock(QdrantService.class), context);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "sqlSession", sqlSession);
        service.requestOrder(new HashMap<>(Map.of("userSeq", 8, "itemSeq", 1, "price", 1200, "unit", 10, "cnt", 2)));

        assertNull(messages.poll(1, TimeUnit.SECONDS));
    }

    @Test
    void 전송에_실패하거나_설정이_없으면_예외_없이_끝난다() {
        status = 500;
        assertFalse(telegram("시험토큰").sendMessage("내용"));
        assertFalse(telegram("").sendMessage("내용"));
        assertEquals(1, messages.size());

        TelegramService stopped = telegram("시험토큰");
        server.stop(0);
        assertFalse(stopped.sendMessage("내용"));
    }

    @Test
    void 긴_문구는_텔레그램_제한에_맞게_자른다() {
        assertTrue(telegram("시험토큰").sendMessage("가".repeat(5000)));
        assertEquals(4096, messages.poll().get("text").asText().length());
    }
}
