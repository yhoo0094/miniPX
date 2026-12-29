package com.mpx.minipx.service.market;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import com.mpx.minipx.dto.market.OrderCreatedEvent;
import com.mpx.minipx.entity.TbUser;
import com.mpx.minipx.framework.util.Constant;
import com.mpx.minipx.repository.TbUserRepository;
import com.mpx.minipx.service.common.TelegramService;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class OrderNotifyService {

    private static final Log log = LogFactory.getLog(OrderNotifyService.class);

    private final TelegramService telegramService;
    private final TbUserRepository tbUserRepository;
    private final SqlSessionTemplate sqlSession;

    /**
     * @메소드명: notifyOrderCreated
     * @작성자: KimSangMin
     * @생성일: 2026. 12. 29.
     * @설명: 새 주문을 텔레그램으로 알림
     *        - 주문 저장이 확정된 뒤 별도 스레드에서 보내므로, 알림이 늦거나 실패해도 주문에는 영향이 없다.
     *        - 트랜잭션 없이 저장하는 주문도 있어 fallbackExecution을 켠다.
     *        - 게스트 주문은 실제 주문이 아니므로 알리지 않는다.
     */
    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void notifyOrderCreated(OrderCreatedEvent event) {
        if (!telegramService.isEnabled()) {
            return;
        }
        try {
            TbUser user = tbUserRepository.findByUserSeq(Long.valueOf(String.valueOf(event.userSeq())));
            if (user != null && Integer.valueOf(Constant.ROLE_GUEST).equals(user.getRoleSeq())) {
                return;
            }
            telegramService.sendMessage(buildMessage(event, user));
        } catch (Exception e) {
            log.warn("주문 알림 작성 실패", e);
        }
    }

    /**
     * @메소드명: buildMessage
     * @작성자: KimSangMin
     * @생성일: 2026. 12. 29.
     * @설명: 주문 알림 문구 생성
     */
    private String buildMessage(OrderCreatedEvent event, TbUser user) {
        boolean isNewItem = "02".equals(event.orderDvcd());

        StringBuilder sb = new StringBuilder();
        sb.append(isNewItem ? "🆕 신규상품 주문이 들어왔습니다." : "🛒 새 주문이 들어왔습니다.");
        sb.append("\n주문자: ").append(user == null ? "알 수 없음" : user.getUserNm()).append("\n");

        BigDecimal total = BigDecimal.ZERO;
        for (Map<String, Object> item : event.items()) {
            BigDecimal cnt = item.get("cnt") != null
                    ? toNumber(item.get("cnt"))
                    : toNumber(item.get("unit")).multiply(toNumber(item.get("unitCnt")));
            sb.append("\n- ").append(getItemNm(item)).append(" ").append(format(cnt)).append("개");
            if (!isNewItem) {
                BigDecimal amount = toNumber(item.get("price")).multiply(cnt);
                total = total.add(amount);
                sb.append(" / ").append(format(amount)).append("원");
            }
        }

        if (!isNewItem) {
            sb.append("\n\n합계: ").append(format(total)).append("원");
        } else if (event.newOrderDtl() != null && !String.valueOf(event.newOrderDtl()).isBlank()) {
            sb.append("\n\n요청 내용: ").append(event.newOrderDtl());
        }
        return sb.toString();
    }

    // 상품명이 없으면 상품일련번호로 조회한다
    private String getItemNm(Map<String, Object> item) {
        if (item.get("itemNm") != null) {
            return String.valueOf(item.get("itemNm"));
        }
        List<Map<String, Object>> list = sqlSession.selectList("com.mpx.minipx.mapper.ItemDetailMapper.getItemDetail", item);
        return list.isEmpty() ? "상품번호 " + item.get("itemSeq") : String.valueOf(list.get(0).get("itemNm"));
    }

    private BigDecimal toNumber(Object value) {
        return value == null ? BigDecimal.ZERO : new BigDecimal(String.valueOf(value).trim());
    }

    private String format(BigDecimal value) {
        return String.format("%,.0f", value);
    }
}
