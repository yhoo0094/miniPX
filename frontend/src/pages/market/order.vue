<template>
  <BaseToast ref="toastRef" />

  <div class="order-page-wrap">
    <div class="order-header">
      <div class="order-title-main">
        <span class="order-title-pill">
          주문내역({{ orders.length }})
        </span>
        <span class="order-title-menual">주문 내역을 조회할 수 있습니다.</span>
      </div>
      <div class="order-unpaid">
        <span class="unpaid-label">미결제 금액</span>
        <span class="unpaid-amount">
          {{ unpaidAmount.toLocaleString() }}원
        </span>
      </div>      
    </div>

    <!-- 검색 조건 영역 -->
    <section class="order-search">
      <div class="search-row">
        <div class="search-group">
          <label class="search-label">주문일</label>
          <input type="date" v-model="searchForm.startDate" class="search-input date" />
          <span class="search-tilde">~</span>
          <input type="date" v-model="searchForm.endDate" class="search-input date" />
          <BaseDropdown label="주문상태" v-model="searchForm.orderStatusCode" :options="orderStatusCodes" @change="searchOrders"
            :showPlaceholder="true" placeholderLabel="전체" />
        </div>
        <div class="search-group flex">
          <BaseInput height="2.125rem" v-model="searchForm.itemNm" class="search-text" placeholder="상품명 입력" @keydown.enter.prevent="searchOrders" />
          <BaseButton width="5rem" height="2.125rem" @click="searchOrders" type="button">검색</BaseButton>
        </div>
      </div>
    </section>

    <!-- 주문 내역 리스트 -->
    <section class="order-list">
      <article class="order-card" v-for="order in orders" :key="order.orderSeq">
        <div class="order-image-box" @click="clickItemCard(order.orderDvcd, order.itemSeq, order.orderSeq)">
          <img v-if="order.imgFile" :src="order.imgFile" alt="상품 이미지" class="order-image" />
          <span v-else class="order-no-image">이미지</span>
        </div>
        <div class="order-main-info">
          <div class="field-row">
            <span class="field-label">상품명</span>
            <span class="field-cont" :title="order.itemNm">{{ order.itemNm }}</span>
          </div>
          <div class="field-row">
            <span class="field-label">가격</span>
            <span class="field-cont">
              {{ (order.price * order.cnt).toLocaleString() }}원<span v-if="order.cnt > 1">(개당 {{ order.price.toLocaleString() }}원)</span>
            </span>
          </div>
          <div class="field-row">
            <span class="field-label">개수</span>
            <span class="field-cont">{{ order.cnt }}</span>
          </div>
          <div class="field-row">
            <span class="field-label">주문일시</span>
            <span class="field-cont">{{ order.orderDtti }}</span>
          </div>
          <div class="field-row">
            <span class="field-label">주문상태</span>
            <span class="field-cont" :class="{ 'red-text': order.orderStatusCode === '03' }">
              {{ order.orderStatusCodeNm }}
            </span>
          </div>
          <!-- 버튼 영역(01:구매요청, 02:배송중, 03:미결제, 04:송금완료, 11:구매완료, 12:품절, 91:취소) -->
          <div class="order-actions">
            <BaseButton v-if="order.orderStatusCode == '01' && order.orderDvcd == '02'" class="action-button"
                @click="clickItemCard(order.orderDvcd, order.itemSeq, order.orderSeq)" type="button">
              수정하기
            </BaseButton>           
            <BaseButton v-if="order.orderStatusCode == '01'" class="action-button"
                @click="cancelOrder(order)" variant="danger" type="button">
              주문취소
            </BaseButton>     
            <BaseButton v-if="order.orderStatusCode == '03'" class="action-button"
                @click="paymentCompleted(order)" variant="primary" type="button"
                title="송금을 완료한 후 눌러주세요.">
              송금완료
            </BaseButton>                 
          </div>
        </div>


      </article>

      <div v-if="orders.length === 0" class="order-empty">
        주문 내역이 없습니다.
      </div>
    </section>
  </div>
</template>

<script setup lang="ts">
import { ref, onMounted } from 'vue';
import api from '@/plugins/axios';
import type { ApiResponse } from '@/types/api/response';
import Constant from '@/constants/constant';
import BaseInput from '@/components/common/BaseInput.vue';
import BaseButton from '@/components/common/BaseButton.vue';
import BaseToast from '@/components/common/BaseToast.vue';
import BaseDropdown from '@/components/common/BaseDropdown.vue';
import { useUiStore } from '@/stores/uiStore';
import { getCodeList } from '@/api/code';
import router from '@/router';

const uiStore = useUiStore();
const toastRef = ref();
const unpaidAmount = ref<number>(0);

/** 주문 1건 정보 */
interface Order {
  orderDvcd: string;
  orderSeq: number;
  itemSeq: number;
  itemNm: string;
  price: number;
  cnt: number;
  orderDtti: string;        // yyyy-MM-dd 형태 문자열
  orderStatusCode: string;
  orderStatusCodeNm: string;
  orderStatusNm: string;    // 화면 표시용 상태명
  imgFile?: string;
}

/** 검색조건 폼 */
interface OrderSearchForm {
  startDate: string;
  endDate: string;
  orderStatusCode: string;
  itemNm: string;
}

const orders = ref<Order[]>([]);

const searchForm = ref<OrderSearchForm>({
  startDate: '',
  endDate: '',
  orderStatusCode: '',
  itemNm: '',
});

// 상태 선언
const orderStatusCodes = ref<{ codeDetailNm: string; codeDetail: string }[]>([]);

/** 날짜 기본값: 올해 1/1 ~ 12/31 */
const initDefaultDates = () => {
  const now = new Date();
  const year = now.getFullYear();

  const start = `${year}-01-01`;
  const end = `${year}-12-31`;

  searchForm.value.startDate = start;
  searchForm.value.endDate = end;
};

/** 주문 이미지 경로 (이미지가 없으면 undefined) */
const getOrderImageUrl = (orderDvcd: string, img?: string): string | undefined => {
  if (!img) return undefined;
  return orderDvcd === '01' ? `/api/item/getItemImage?img=${img}` : `/api/itemNew/getItemNewImage?img=${img}`;
};

/** 주문 목록 조회 */
const searchOrders = async () => {
  try {
    uiStore.showLoading('주문 내역을 조회 중입니다...');

    const payload = {
      startDate: searchForm.value.startDate,
      endDate: searchForm.value.endDate,
      orderStatusCode: searchForm.value.orderStatusCode,
      itemNm: searchForm.value.itemNm,
    };

    // TODO: 실제 API URL로 변경
    const res = await api.post<ApiResponse<any[]>>('/order/getOrderList', payload);
    const list = res.data.OUT_DATA['list'] || [];

    orders.value = list.map((row) => {
      // 백엔드 필드명에 맞게 매핑
      const orderStatusCode = row.orderStatusCode;
      const orderStatusNm = row.orderStatusNm ?? row.orderStatusName ?? '';

      return {
        orderDvcd: row.orderDvcd,
        orderSeq: row.orderSeq,
        itemSeq: row.itemSeq,
        itemNm: row.itemNm,
        img: row.img,
        price: row.price,
        cnt: row.cnt ?? 1,
        orderDtti: row.orderDtti, // 'YYYY-MM-DD' 로 내려온다고 가정
        orderStatusCode,
        orderStatusCodeNm: row.orderStatusCodeNm,
        orderStatusNm,
        imgFile: getOrderImageUrl(row.orderDvcd, row.img),
      } as Order;
    });

    //미결제 금액 합계
    unpaidAmount.value = res.data.OUT_DATA['unpaidAmount'] || 0;
  } catch (e) {
    console.error(e);
    toastRef.value?.showToast('주문 내역 조회 중 오류가 발생했습니다.');
  } finally {
    uiStore.hideLoading();
  }
};

/** 주문취소 */
const cancelOrder = async (order: Order) => {
  if (!confirm('해당 주문을 취소하시겠습니까?')) {
    return;
  }

  try {
    uiStore.showLoading('주문 취소 중입니다...');
    const payload = {
      orderSeq: order.orderSeq,
      orderDvcd: order.orderDvcd,
    };
    const response = await api.post('/order/cancelOrder', payload);

    if (response.data?.RESULT === Constant.RESULT_SUCCESS) {
      toastRef.value?.showToast('주문이 취소되었습니다.');
      await searchOrders();
    } else {
      toastRef.value?.showToast(
        response.data?.OUT_RESULT_MSG || '주문 취소에 실패했습니다.'
      );
    }
  } catch (e) {
    console.error(e);
    toastRef.value?.showToast('주문 취소 중 오류가 발생했습니다.');
  } finally {
    uiStore.hideLoading();
  }
};

/** 송금완료 */
const paymentCompleted = async (order: Order) => {
  if (!confirm('송금 완료 처리하시겠습니까?')) {
    return;
  }

  try {
    uiStore.showLoading('처리 중입니다...');
    const payload = {
      orderSeq: order.orderSeq,
      orderDvcd: order.orderDvcd,
    };
    const response = await api.post('/order/paymentCompleted', payload);

    if (response.data?.RESULT === Constant.RESULT_SUCCESS) {
      toastRef.value?.showToast('송금 완료 처리되었습니다.');
      await searchOrders();
    } else {
      toastRef.value?.showToast(
        response.data?.OUT_RESULT_MSG || '처리에 실패했습니다.'
      );
    }
  } catch (e) {
    console.error(e);
    toastRef.value?.showToast('처리 중 오류가 발생했습니다.');
  } finally {
    uiStore.hideLoading();
  }
};

//상품 상세보기
const clickItemCard = (orderDvcd: string, itemSeq: number, orderSeq: number) => {
  const path = (orderDvcd === '01') ? '/market/itemDetail' : '/market/itemNew';
  const query = (orderDvcd === '01') ? { itemSeq: itemSeq } : { orderSeq: orderSeq };
  router.push({
    path: path,
    query: query
  });
};

onMounted(async () => {
  //공통코드 조회
  orderStatusCodes.value = await getCodeList('ORDER_STATUS_CODE');

  initDefaultDates();
  await searchOrders();
});
</script>

<style scoped>
/* =======================
   전체 페이지 래퍼
   ======================= */
.order-page-wrap {
  padding: 1.25rem 1.5rem;
  box-sizing: border-box;
  background: #f9fbff;
  border-radius: 1rem;
  box-shadow: 0 0.5rem 1.125rem rgba(15, 23, 42, 0.08);
}

/* =======================
   미결제 금액 표시
   ======================= */
.order-unpaid {
  display: inline-flex;
  align-items: center;
  gap: 0.5rem;
  padding: 0.375rem 0.75rem;
  border-radius: 0.8rem;
  background: #fff1f2;
  border: 0.125rem solid #fecdd3;
}

.unpaid-label {
  font-size: 0.85rem;
  font-weight: 600;
  color: #000000;
}

.unpaid-amount {
  font-size: 1rem;
  font-weight: 800;
  color: #e40e0e;
}

/* =======================
   검색 영역
   ======================= */
.order-search {
  margin-bottom: 1.125rem;
}

.search-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.625rem;
  padding: 0.75rem 1rem;
  border-radius: 0.875rem;
  border: 0.0625rem solid #e2e8f0;
  background-color: #ffffff;
  box-shadow: 0 0.25rem 0.625rem rgba(15, 23, 42, 0.06);
}

.search-label {
  font-size: 0.9rem;
  font-weight: 600;
  color: #475569;
}

.search-text {
  flex: 1;
}

.search-input {
  border-radius: 0.5rem;
  border: 0.0625rem solid #cbd5e1;
  padding: 0.25rem 0.5rem;
  font-size: 0.9rem;
  background: #f8fafc;
  outline: none;
  transition: border-color 0.15s ease, box-shadow 0.15s ease, background 0.15s ease;
}

.search-input:focus {
  border-color: #3b82f6;
  background: #ffffff;
  box-shadow: 0 0 0 0.0625rem rgba(59, 130, 246, 0.2);
}

.search-input.date {
  width: 8rem;
}

.search-tilde {
  margin: 0 0.25rem;
  font-size: 0.9rem;
  color: #6b7280;
}

/* 검색 입력 + 버튼 그룹 */
.search-group {
  display: flex;
  align-items: center;
  gap: 0.5rem;
  flex-wrap: nowrap;
  white-space: nowrap;
}

.flex{
  flex: 1;
}

/* =======================
   주문 카드 리스트
   ======================= */
.order-list {
  margin-top: 0.25rem;
  display: flex;
  flex-direction: column;
  gap: 0.75rem;
}

/* 개별 주문 카드 */
.order-card {
  display: flex;
  gap: 1rem;
  padding: 0.75rem 0.875rem;
  border-radius: 0.875rem;
  border: 0.0625rem solid #e2e8f0;
  background-color: #ffffff;
  box-shadow: 0 0.25rem 0.625rem rgba(15, 23, 42, 0.06);
  box-sizing: border-box;
  transition: transform 0.15s ease, box-shadow 0.15s ease, border-color 0.15s ease;
}

/* 이미지 영역 */
.order-image-box {
  width: 10rem;
  min-width: 10rem;
  height: 10rem;
  border-radius: 0.75rem;
  border: 0.0625rem solid #e2e8f0;
  background: #f8fafc;
  display: flex;
  align-items: center;
  justify-content: center;
  overflow: hidden;
  box-sizing: border-box;
  cursor: pointer;
}

.order-image {
  max-width: 100%;
  max-height: 100%;
  object-fit: contain;
}

.order-image:hover {
  transform: scale(1.1);
  transition: transform 0.2s ease, box-shadow 0.2s ease;
}

.order-no-image {
  font-size: 0.85rem;
  color: #64748b;
  padding: 0.375rem 0.625rem;
  border-radius: 62.4375rem;
  background: rgba(15, 23, 42, 0.04);
  border: 0.0625rem dashed #cbd5e1;
}

/* 상품 정보 영역 */
.order-main-info {
  flex: 1;
  display: flex;
  flex-direction: column;
  gap: 0.5rem;
  min-width: 0;
}

.field-row {
  display: flex;
  align-items: center;
  gap: 0.8rem;
  min-width: 0;
}

.field-label {
  width: 3.75rem;
  font-size: 0.9rem;
  font-weight: bold;
  color: #475569;
}

.field-cont {
  font-size: 0.9rem;
  font-weight: 600;
  color: #0f172a;
  white-space: nowrap;    /* 한 줄 */
  overflow: hidden;       /* 넘침 숨김 */
  text-overflow: ellipsis;/* ... 처리 */  
  flex: 1; 
  min-width: 0;
}

.red-text {
  color: red;
}

/* 주문 취소 버튼 영역 */
.order-actions {
  display: flex;
  justify-content: end;
  gap: 0.5rem;
}

.action-button {
  width: 6rem;
  height: 2.125rem;
  font-size: 0.9rem;
}

/* 비어 있을 때 */
.order-empty {
  padding: 1.5rem 0;
  text-align: center;
  font-size: 0.9rem;
  color: #9ca3af;
}

/* =======================
   상단 주문내역 헤더
   ======================= */
.order-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 0 1rem 1rem;
}

.order-title-main {
  display: flex;
  align-items: baseline;
}

.order-title-pill {
  display: inline-flex;
  align-items: center;
  padding: 0.375rem 0.875rem;
  font-size: 1.3rem;
  font-weight: bold;
  letter-spacing: 0.02rem;
}

.order-title-menual {
 font-size: 0.7rem;
 font-weight: bold;
 flex: 1;
}

/* 휴대폰 화면 */
@media (max-width: 600px) {
  .order-page-wrap {
    padding: 1rem 0.75rem;
  }

  .order-header {
    padding: 0 0 0.75rem;
  }

  .order-header {
    flex-direction: column;
    align-items: stretch;
    gap: 0.5rem;
  }

  .order-title-main {
    flex-direction: column;
  }

  .order-title-pill {
    padding: 0.25rem 0;
  }

  .order-unpaid {
    justify-content: center;
  }

  .search-row {
    padding: 0.75rem;
  }

  .search-group {
    width: 100%;
    flex-wrap: wrap;
  }

  .search-group.flex {
    flex: 1 1 100%;
    flex-wrap: nowrap;
  }

  .search-label {
    flex: 1 0 100%;
  }

  .search-input.date {
    flex: 1;
    width: auto;
    min-width: 0;
    min-height: 36px;
    box-sizing: border-box;
    font-size: 16px;
  }

  .search-tilde {
    margin: 0;
  }

  .search-group > .dropdown-container {
    flex: 1 0 100%;
  }

  .search-group > .dropdown-container :deep(.dropdown-button) {
    width: 100%;
  }

  .order-card {
    gap: 0.75rem;
    padding: 0.75rem;
  }

  .order-image-box {
    width: 5.5rem;
    min-width: 5.5rem;
    height: 5.5rem;
  }

  .field-label {
    flex-shrink: 0;
  }

  /* 상품명을 줄이지 않고 모두 보여 준다 */
  .field-cont {
    white-space: normal;
  }
}
</style>

