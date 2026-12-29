package com.mpx.minipx.dto.market;

import java.util.List;
import java.util.Map;

/**
 * 주문이 등록되었음을 알리는 이벤트
 *
 * @param userSeq     주문자 사용자일련번호
 * @param orderDvcd   주문구분코드(01:등록 상품, 02:신규상품 주문)
 * @param items       주문 상품. 낱개 수량은 cnt로 넣고, 없으면 unit * unitCnt로 계산한다.
 * @param newOrderDtl 신규상품 주문의 요청 내용(등록 상품 주문은 null)
 */
public record OrderCreatedEvent(Object userSeq, String orderDvcd, List<Map<String, Object>> items, Object newOrderDtl) {
}
