  <template>
    <BaseToast ref="toastRef" />
    <div class="buttonArea">
      <BaseButton 
        @click="upsertAllItem" 
        class="button"
        type="button"
        width="10rem"
        >upsertAllItem</BaseButton>
      <BaseButton 
        @click="upsertAllManual" 
        class="button"
        type="button"
        width="10rem"
        >upsertAllManual</BaseButton>        
    </div> 
    <div v-if="similarCacheYn" class="settingArea">
      <div>
        <div class="settingTitle">
          비슷한 상품 검색 캐시
          <span class="settingState" :class="{ on: similarCacheYn === 'Y' }">
            {{ similarCacheYn === 'Y' ? '켜짐' : '꺼짐' }}
          </span>
        </div>
        <div class="settingDesc">같은 검색어를 다시 검색할 때 저장된 결과를 사용합니다. 바꾸면 다음 검색부터 적용됩니다.</div>
      </div>
      <BaseButton
        @click="updateSimilarCache"
        type="button"
        width="6rem"
        :variant="similarCacheYn === 'Y' ? 'secondary' : 'primary'"
        >{{ similarCacheYn === 'Y' ? '끄기' : '켜기' }}</BaseButton>
    </div>
  </template>
  
  <script setup lang="ts">
  import { onMounted, ref } from 'vue';
  import { useRouter } from 'vue-router';
  import { useUserStore } from '@/stores/userStore';
  import BaseButton from '@/components/common/BaseButton.vue';
  import BaseToast from '@/components/common/BaseToast.vue';
  import api from '@/plugins/axios';
  import Constant from '@/constants/constant';
  import { useUiStore } from '@/stores/uiStore';
  import type { ApiResponse } from '@/types/api/response';

  const router = useRouter();  
  const userStore = useUserStore();
  const toastRef = ref();
  const uiStore = useUiStore();

  // ✅ ref 타입 명시
  const question = ref<string>('');
  const answer = ref<string>('');

  // 비슷한 상품 검색 캐시 사용 여부(조회 전이거나 조회하지 못하면 빈 값)
  const similarCacheYn = ref<'' | 'Y' | 'N'>('');

  onMounted(() => {
    getSimilarCache();
  });

  //비슷한 상품 검색 캐시 설정 조회
  const getSimilarCache = async() => {
    try {
      const response = await api.post<ApiResponse<{ useYn: 'Y' | 'N' }>>('/mngPoli/getSimilarCache', {});
      if (response.data?.RESULT === Constant.RESULT_SUCCESS) {
        similarCacheYn.value = response.data.OUT_DATA.useYn;
      } else {
        toastRef.value?.showToast(
          response.data?.OUT_RESULT_MSG || '검색 캐시 설정을 조회하지 못했습니다.'
        );
      }
    } catch (e) {
      console.error(e);
      toastRef.value?.showToast('검색 캐시 설정 조회 중 오류가 발생했습니다.');
    }
  }

  //비슷한 상품 검색 캐시 켜기·끄기
  const updateSimilarCache = async() => {
    const useYn = similarCacheYn.value === 'Y' ? 'N' : 'Y';
    try {
      uiStore.showLoading('처리 중입니다...');
      const response = await api.post<ApiResponse<{ useYn: 'Y' | 'N' }>>('/mngPoli/updateSimilarCache', { useYn });
      if (response.data?.RESULT === Constant.RESULT_SUCCESS) {
        similarCacheYn.value = useYn;
        toastRef.value?.showToast(useYn === 'Y' ? '검색 캐시를 켰습니다.' : '검색 캐시를 껐습니다.');
      } else {
        toastRef.value?.showToast(
          response.data?.OUT_RESULT_MSG || '처리 실패했습니다.'
        );
      }
    } catch (e) {
      console.error(e);
      toastRef.value?.showToast('처리 중 오류가 발생했습니다.');
    } finally {
      uiStore.hideLoading();
    }
  }

  //상품 Qdrant 재설정
  const upsertAllItem = async() => {
    try {    
      uiStore.showLoading('처리 중입니다...');
      const response = await api.post('/qdrant/upsertAllItem', {});
      if (response.data?.RESULT === Constant.RESULT_SUCCESS) {
        toastRef.value?.showToast('처리 완료했습니다.');
      } else {
        toastRef.value?.showToast(
          response.data?.OUT_RESULT_MSG || '처리 실패했습니다.'
        );
      }         
    } catch (e) {
      console.error(e);
      toastRef.value?.showToast('처리 중 오류가 발생했습니다.');
    } finally {
      uiStore.hideLoading();
    }        
  }

  //매뉴얼 Qdrant 재설정
  const upsertAllManual = async() => {
    try {    
      uiStore.showLoading('처리 중입니다...');
      const response = await api.post('/qdrant/upsertAllManual', {});
      if (response.data?.RESULT === Constant.RESULT_SUCCESS) {
        toastRef.value?.showToast('처리 완료했습니다.');
      } else {
        toastRef.value?.showToast(
          response.data?.OUT_RESULT_MSG || '처리 실패했습니다.'
        );
      }         
    } catch (e) {
      console.error(e);
      toastRef.value?.showToast('처리 중 오류가 발생했습니다.');
    } finally {
      uiStore.hideLoading();
    }        
  }  
  </script>
  
  <style scoped>
    .buttonArea {
      display: flex;
      gap: 1rem;
    }

    .settingArea {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: 1rem;
      max-width: 40rem;
      margin-top: 1.5rem;
      padding: 1rem 1.25rem;
      border: 1px solid #d5dce8;
      border-radius: 0.5rem;
    }

    .settingArea .base-button {
      flex-shrink: 0;
    }

    .settingTitle {
      font-weight: 600;
    }

    .settingState {
      margin-left: 0.5rem;
      color: #8a94a3;
    }

    .settingState.on {
      color: #1f7a4d;
    }

    .settingDesc {
      margin-top: 0.25rem;
      font-size: 0.85rem;
      color: #5b6676;
      word-break: keep-all;
    }
  </style>
  