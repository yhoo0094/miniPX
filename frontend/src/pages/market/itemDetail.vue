<template>
  <div class="order-container">
    <BaseToast ref="toastRef" />

    <h2 class="title">상품상세정보</h2>

    <form class="order-form" @submit.prevent="upsertItem">
      <div class="form-row">
        <label class="label">상품명</label>
        <div class="field-wrap">
          <label v-if="mode === 'view' && itemDetail" class="label">
            {{ itemDetail.itemNm }} <span v-if="itemDetail.unit > 1">{{ itemDetail.unit }}개</span>
          </label>
          <BaseInput v-else v-model="itemDetail.itemNm" />
        </div>
      </div>
      <div class="form-row">
        <label class="label">이미지</label>
        <div class="image-box" :class="{ 'is-modify': mode === 'modify' }" @click="triggerFileSelect">
          <div class="image-preview">
            <img v-if="itemDetail.imgPath" :src="itemDetail.imgPath" alt="상품 이미지 미리보기" />
            <img v-else :src="plusImage" alt="이미지 업로드" />
          </div>
        </div>
        <input ref="fileInputRef" type="file" accept="image/*" class="file-input-hidden" @change="handleImageChange" />
      </div>
      <div v-if="mode === 'view' && !isSoldOut" class="form-row">
        <label class="label">개수</label>
        <div class="field-wrap small cnt-box">
          <button type="button" class="cnt-btn" @click="decreaseCnt">−</button>
          <span class="cnt-value">{{ itemDetail.cnt }}</span>
          <button type="button" class="cnt-btn" @click="increaseCnt">+</button>
        </div>
      </div>
      <div v-if="mode === 'modify'" class="form-row">
        <label class="label">판매단위</label>
        <div class="field-wrap small cnt-box">
          <button type="button" class="cnt-btn" @click="decreaseUnit">−</button>
          <span class="cnt-value">{{ itemDetail.unit }}</span>
          <button type="button" class="cnt-btn" @click="increaseUnit">+</button>
        </div>
      </div>      
      <div class="form-row">
        <label class="label">가격</label>
        <div class="field-wrap">
          <label v-if="mode === 'view' && itemDetail" class="label">
            {{ sumPrice.toLocaleString() }}
            <span v-if="itemDetail.unit > 1">(개당 {{ Number(itemDetail.price).toLocaleString() }}원)</span>
          </label>
          <BaseInput v-else v-model="itemDetail.price" />
        </div>
      </div>
      <div v-if="mode === 'modify'" class="form-row">
        <label class="label">상품분류</label>
        <div class="field-wrap">
          <BaseDropdown label="분류" v-model="itemDetail.itemTypeCode" :options="categoryOptions" :showPlaceholder="true" class="category-dropdown"
            placeholderLabel="전체" @change="handleCategoryChange" 
            />
          <BaseDropdown label="상세분류" v-model="itemDetail.itemDtlTypeCode" :options="subCategoryOptions" :showPlaceholder="true"
            placeholderLabel="전체" :disabled="!itemDetail.itemTypeCode" />
        </div>
      </div>    
      <div v-if="mode === 'modify'" class="form-row">
        <label class="label">품절여부</label>
        <div class="field-wrap">
          <BaseToggle v-model="itemDetail.soldOutYn" onText="Y" offText="N" />
        </div>
      </div> 
      <div v-if="mode === 'modify'" class="form-row">
        <label class="label">사용여부</label>
        <div class="field-wrap">
          <BaseToggle v-model="itemDetail.useYn" onText="Y" offText="N" />
        </div>
      </div>                   

      <div class="form-row">
        <label class="label">상품설명</label>
        <div class="field-wrap">
          <BaseTextarea v-model="itemDetail.rmrk" :height="'10rem'" :readonly="mode === 'view'" :maxlength="1000" />
          <div v-if="authLv > 1 && mode === 'modify'" class="ai-draft" @paste="handleReferencePaste">
            <p class="ai-draft-guide">
              참고 자료(선택): 성분표가 보이는 이미지나 글을 넣으면 웹 검색 대신 그 내용으로 씁니다. 이미지는 아래 칸에 붙여넣기(Ctrl+V)해도 됩니다.
            </p>
            <BaseTextarea v-model="referenceText" height="5rem" :maxlength="5000" placeholder="참고할 글을 입력하거나 이미지를 붙여넣으세요." />
            <ul v-if="referenceImages.length > 0" class="reference-images">
              <li v-for="(image, index) in referenceImages" :key="image.url">
                <img :src="image.url" :alt="`참고 이미지 ${index + 1}`" />
                <button type="button" :aria-label="`참고 이미지 ${index + 1} 삭제`" @click="removeReferenceImage(index)">×</button>
                <span v-if="image.isSmall" class="ai-draft-warning">작은 이미지</span>
              </li>
            </ul>
            <p v-if="referenceImages.some(image => image.isSmall)" class="ai-draft-warning">
              이미지가 작아 글자를 읽지 못할 수 있습니다. 원본 크기의 이미지를 넣어주세요.
            </p>
            <div class="ai-draft-buttons">
              <BaseButton type="button" size="sm" variant="secondary" @click="referenceInputRef?.click()">
                이미지 추가
              </BaseButton>
              <BaseButton type="button" size="sm" variant="secondary" @click="generateDescription">
                AI로 설명 작성
              </BaseButton>
              <span class="ai-draft-guide">
                {{ hasReference ? '참고 자료로' : '웹에서 찾은 정보로' }} 초안을 씁니다. 내용을 확인한 뒤 저장해주세요.
              </span>
            </div>
            <input ref="referenceInputRef" type="file" accept="image/*" multiple class="file-input-hidden" @change="handleReferenceSelect" />

            <div v-if="draft" class="ai-draft-result">
              <p v-if="draft.otherProduct" class="ai-draft-warning">
                참고 자료가 다른 상품의 것으로 보입니다. 상품명을 꼭 확인해주세요.
              </p>
              <p v-if="draft.missing.length > 0" class="ai-draft-warning">
                정보를 찾을 수 없는 항목: {{ draft.missing.join(', ') }}
              </p>
              <div v-if="canSearchMissing" class="ai-draft-buttons">
                <BaseButton type="button" size="sm" variant="secondary" @click="searchMissing">
                  부족한 항목 웹에서 찾기
                </BaseButton>
                <span class="ai-draft-guide">
                  {{ draft.rmrk ? '지금 설명은 그대로 두고, 찾은 항목만 뒤에 붙입니다.' : '지금 설명을 웹에서 찾은 내용으로 바꿉니다.' }}
                </span>
              </div>
              <p v-if="draft.filled.length > 0" class="ai-draft-warning">
                웹에서 채운 항목: {{ draft.filled.join(', ') }} (아래 출처를 열어 같은 상품인지 확인해주세요)
              </p>
              <template v-if="draft.sources.length > 0">
                <p>참고한 출처 (저장되지 않습니다)</p>
                <ul>
                  <li v-for="url in draft.sources" :key="url">
                    <a :href="url" target="_blank" rel="noopener noreferrer">{{ url }}</a>
                  </li>
                </ul>
              </template>
              <template v-if="draft.readText">
                <p>AI가 이미지에서 읽은 글자 (저장되지 않습니다. 원본과 비교해주세요)</p>
                <pre class="ai-draft-read-text">{{ draft.readText }}</pre>
              </template>
            </div>
          </div>
        </div>
      </div>

      <!-- 버튼 -->
      <div class="form-actions">
        <BaseButton v-if="authLv > 1 && mode === 'view'" type="button" @click="changeToModify" class="action-btn">
          수정
        </BaseButton>        
        <BaseButton v-if="authLv > 1 && mode === 'modify'" type="submit" class="action-btn">
          저장
        </BaseButton>
        <BaseButton variant="danger" v-if="mode === 'modify'" type="button" @click="changeToView" class="action-btn">
          취소
        </BaseButton>           
        <span v-if="mode === 'view' && isSoldOut" class="sold-out-text">품절된 상품입니다.</span>
        <BaseButton v-if="mode === 'view' && !isSoldOut" type="button" @click="upsertBasket" class="action-btn">
          장바구니
        </BaseButton>
        <BaseButton v-if="mode === 'view' && !isSoldOut" type="button" @click="requestOrder" class="action-btn">
          구매요청
        </BaseButton>
      </div>
    </form>
  </div>
</template>

<script setup lang="ts">
import { ref, onMounted, computed, watch  } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import { useUserStore } from '@/stores/userStore';
import api from '@/plugins/axios';
import { convertToJpeg } from '@/utils/imageConvert';
import BaseInput from '@/components/common/BaseInput.vue';
import BaseTextarea from '@/components/common/BaseTextarea.vue';
import BaseButton from '@/components/common/BaseButton.vue';
import BaseToast from '@/components/common/BaseToast.vue';
import BaseToggle from '@/components/common/BaseToggle.vue';
import BaseDropdown from '@/components/common/BaseDropdown.vue';
import Constant from '@/constants/constant';
import { useUiStore } from '@/stores/uiStore';
import plusImage from '@/assets/img/upload_icon.png';
import type { ItemDetail } from '@/types/item/item.detail.type';
import type { ApiResponse } from '@/types/api/response';
import { getCodeList } from '@/api/code';

const route = useRoute();
const router = useRouter();
const userStore = useUserStore();
const uiStore = useUiStore();
const toastRef = ref();

//권한
const authLv = computed(() => userStore.currentAuthLv);
const itemSeq = route.query.itemSeq;

// 화면 모드
const mode = ref<'view' | 'modify'>('view');

// 저장된 품절 여부(수정 중 토글 값이 아니라 조회한 값을 기준으로 버튼을 숨긴다)
const isSoldOut = ref(false);

// 폼 데이터
const itemDetail = ref<ItemDetail>({} as ItemDetail);   // 조회 또는 초기화 전에는 빈 값
const DEFAULT_ITEM_DETAIL: ItemDetail = {
  itemSeq: '',
  itemNm: '',
  unit: 1,
  cnt: 1,
  price: 0,
  rmrk: '',
  itemTypeCode: '',
  itemDtlTypeCode: '',
  soldOutYn: 'N',
  useYn: 'Y',
  img: '',
  imgPath: '',
};
const sumPrice = computed(() => {
  // 수정한 값이 바로 반영되도록 조회 때 받은 unitPrice 대신 현재 값으로 계산
  const { price, unit, cnt } = itemDetail.value;
  return Number(price) * unit * cnt || 0;
});

// AI 설명 초안
interface DescriptionDraft {
  rmrk: string;
  sources: string[];
  missing: string[];   // 정보를 찾지 못한 항목
  filled: string[];   // 참고 자료에 없어 웹에서 채운 항목
  readText: string;   // 참고 이미지에서 읽은 글자
  otherProduct: boolean;   // 참고 자료가 다른 상품의 것으로 보이는지
}
const draft = ref<DescriptionDraft | null>(null);
// 웹 검색으로 쓴 초안(출처가 있는 초안)은 이미 웹에서 찾아본 것이므로 다시 찾지 않는다
const canSearchMissing = computed(() => !!draft.value && draft.value.missing.length > 0 && draft.value.sources.length === 0);

// AI 설명 참고 자료(초안을 쓸 때만 보내고 저장하지 않는다)
const MAX_REFERENCE_IMAGES = 3;
const referenceInputRef = ref<HTMLInputElement | null>(null);
const referenceText = ref('');
const referenceImages = ref<{ blob: Blob; url: string; isSmall: boolean }[]>([]);
const hasReference = computed(() => !!referenceText.value.trim() || referenceImages.value.length > 0);

// 이미지
const fileInputRef = ref<HTMLInputElement | null>(null);
const imageFile = ref<File | null>(null);

// 상태 선언
const categoryOptions = ref<{ codeDetailNm: string; codeDetail: string }[]>([]);
const subCategoryOptions = ref<{ codeDetailNm: string; codeDetail: string }[]>([]);
const subCategoryOptionsAll = ref<{ codeDetailNm: string; codeDetail: string }[]>([]);

// 서버에서 분류 목록 조회
const getCategoryOptionList = async () => {
  try {
    categoryOptions.value = await getCodeList('ITEM_TYPE_CODE');
    subCategoryOptionsAll.value = await getCodeList('ITEM_DTL_TYPE_CODE');
  } catch (error) {
    console.error('분류 조회 실패:', error);
  } finally {
    subCategoryOptions.value = subCategoryOptionsAll.value.filter(subCategoryOptionsAll =>
      subCategoryOptionsAll.codeDetail.startsWith(itemDetail.value.itemTypeCode)
    );    
  }
};

// 분류 선택
const handleCategoryChange = (option: { codeDetail: string }) => {
  //분류에서 '선택' 눌렀을 때
  if (!option.codeDetail) {
    subCategoryOptions.value = [];
    itemDetail.value.itemDtlTypeCode = '';
    return;
  }

  subCategoryOptions.value = subCategoryOptionsAll.value.filter(subCategoryOptionsAll =>
    subCategoryOptionsAll.codeDetail.startsWith(option.codeDetail)
  );

  // 상위 분류 바뀌면 하위 선택도 초기화
  itemDetail.value.itemDtlTypeCode = '';
};

// 상품상세 조회
const getItemDetail = async (itemSeq: unknown) => {
  uiStore.showLoading('상품 정보를 조회 중입니다...');

  try {
    const payload = { itemSeq };
    const response = await api.post('/itemDetail/getItemDetail', payload);
    const data = response.data?.OUT_DATA;
    if (!data) return;

    // 실제 응답 형식에 맞게 추출
    itemDetail.value = response.data?.OUT_DATA;
    itemDetail.value.imgPath = '/api/item/getItemImage?img=' + itemDetail.value.img;
    itemDetail.value.cnt = 1;
    isSoldOut.value = data.soldOutYn === 'Y';

    // 이미지 URL이 내려오는 경우
    if (data.img) {
      itemDetail.value.imgPath = `/api/item/getItemImage?img=` + data.img;
    }
  } catch (error) {
    console.error('상품 조회 실패:', error);
    toastRef.value?.showToast('상품 정보를 불러오지 못했습니다.');
  } finally {
    uiStore.hideLoading();
  }
};

// 이미지 영역 클릭 시 파일 선택
const triggerFileSelect = () => {
  if(mode.value === 'view') {return;}
  fileInputRef.value?.click();
};

// 이미지 선택 시
const handleImageChange = (event: Event) => {
  const target = event.target as HTMLInputElement;
  const file = target.files?.[0];

  if (!file) {
    imageFile.value = null;
    itemDetail.value.imgPath = '';
    return;
  }

  imageFile.value = file;
  itemDetail.value.imgPath = URL.createObjectURL(file);
};

// 유효성 체크
const validateForm = (): boolean => {
  if (!itemDetail.value.itemNm.trim()) {
    toastRef.value?.showToast('상품명을 입력하세요.');
    return false;
  }

  const countNum = Number(itemDetail.value.cnt);
  if (!countNum || countNum <= 0) {
    toastRef.value?.showToast('개수는 1개 이상이어야 합니다.');
    return false;
  }

  return true;
};

// 장바구니
const upsertBasket = async () => {
  if (isSoldOut.value) return;
  try {
    uiStore.showLoading('장바구니에 담는 중입니다...');

    const response = await api.post('/itemDetail/upsertBasket', itemDetail.value);

    if (response.data?.RESULT === Constant.RESULT_SUCCESS) {
      toastRef.value?.showToast("장바구니에 담았습니다 🛒");
    } else {
      toastRef.value?.showToast(response.data?.OUT_RESULT_MSG || '처리 실패');
    }
  } catch (error) {
    console.error(error);
    toastRef.value?.showToast('처리 중 오류가 발생했습니다');
  } finally {
    uiStore.hideLoading();
  }
};

// 구매요청
const requestOrder = async () => {
  if (isSoldOut.value) return;
  try {
    uiStore.showLoading('구매 요청 중입니다...');

    const response = await api.post('/itemDetail/requestOrder', itemDetail.value);

    if (response.data?.RESULT === Constant.RESULT_SUCCESS) {
      toastRef.value?.showToast('구매 요청이 완료되었습니다.');
    } else {
      toastRef.value?.showToast(response.data?.OUT_RESULT_MSG || '구매 요청 실패');
    }
  } catch (error) {
    console.error(error);
    toastRef.value?.showToast('구매 요청 중 오류가 발생했습니다');
  } finally {
    uiStore.hideLoading();
  }
};

// 참고 이미지 추가. AI가 받지 않는 형식(AVIF 등)이 있어 JPEG로 바꿔 담는다
const addReferenceImages = async (files: File[]) => {
  for (const file of files) {
    if (referenceImages.value.length >= MAX_REFERENCE_IMAGES) {
      toastRef.value?.showToast(`참고 이미지는 ${MAX_REFERENCE_IMAGES}장까지 넣을 수 있습니다.`);
      return;
    }
    try {
      const { blob, width, height } = await convertToJpeg(file);
      referenceImages.value.push({ blob, url: URL.createObjectURL(blob), isSmall: Math.max(width, height) < 600 });
    } catch (error) {
      console.error(error);
      toastRef.value?.showToast('이미지를 읽을 수 없습니다. 다른 파일을 사용해주세요.');
    }
  }
};

// 참고 이미지 파일 선택
const handleReferenceSelect = async (event: Event) => {
  const target = event.target as HTMLInputElement;
  const files = Array.from(target.files ?? []);
  target.value = '';   // 삭제한 파일을 다시 선택할 수 있게 한다
  await addReferenceImages(files);
};

// 참고 이미지 붙여넣기
const handleReferencePaste = async (event: ClipboardEvent) => {
  const files = Array.from(event.clipboardData?.files ?? []).filter(file => file.type.startsWith('image/'));
  if (files.length === 0) return;   // 글은 입력칸에 그대로 붙여넣는다
  event.preventDefault();
  await addReferenceImages(files);
};

// 참고 이미지 삭제
const removeReferenceImage = (index: number) => {
  const [removed] = referenceImages.value.splice(index, 1);
  URL.revokeObjectURL(removed.url);
};

// 초안과 참고 자료 비우기
const clearDraft = () => {
  draft.value = null;
  referenceText.value = '';
  referenceImages.value.forEach(image => URL.revokeObjectURL(image.url));
  referenceImages.value = [];
};

// AI 설명 요청에 공통으로 보내는 상품 정보
const createDraftForm = () => {
  const { itemNm, itemTypeCode, itemDtlTypeCode } = itemDetail.value;
  const formData = new FormData();
  formData.append('itemNm', itemNm);
  formData.append('itemTypeCodeNm', categoryOptions.value.find(code => code.codeDetail === itemTypeCode)?.codeDetailNm ?? '');
  formData.append('itemDtlTypeCodeNm', subCategoryOptionsAll.value.find(code => code.codeDetail === itemDtlTypeCode)?.codeDetailNm ?? '');
  return formData;
};

// 참고 자료에 없는 항목만 웹에서 찾아 지금 설명 뒤에 붙인다
const searchMissing = async () => {
  if (!draft.value) return;
  try {
    uiStore.showLoading('부족한 항목을 웹에서 찾는 중입니다. 최대 1분 정도 걸릴 수 있습니다...');

    const formData = createDraftForm();
    formData.append('sections', draft.value.missing.join(','));
    // 참고 자료를 읽지 못해 초안이 없으면 이전 설명에 붙이지 않고 새로 쓴다
    formData.append('rmrk', draft.value.rmrk ? itemDetail.value.rmrk ?? '' : '');
    formData.append('readText', draft.value.readText);

    const response = await api.post<ApiResponse<DescriptionDraft>>('/itemDetail/generateDescription', formData);

    if (response.data?.RESULT === Constant.RESULT_SUCCESS) {
      const { rmrk, sources, missing, filled } = response.data.OUT_DATA;
      itemDetail.value.rmrk = rmrk;
      draft.value = { ...draft.value, sources, missing, filled };
      toastRef.value?.showToast('웹에서 찾은 내용을 넣었습니다. 출처를 확인한 뒤 저장해주세요.');
    } else {
      toastRef.value?.showToast(response.data?.OUT_RESULT_MSG || '부족한 항목을 찾지 못했습니다.');
    }
  } catch (error) {
    console.error(error);
    toastRef.value?.showToast('부족한 항목을 찾는 중 오류가 발생했습니다.');
  } finally {
    uiStore.hideLoading();
  }
};

// AI로 설명 작성(참고 자료가 없으면 웹 검색). 입력칸만 채우고 저장은 하지 않는다
const generateDescription = async () => {
  if (!itemDetail.value.itemNm?.trim()) {
    toastRef.value?.showToast('상품명을 먼저 입력해주세요.');
    return;
  }
  if (itemDetail.value.rmrk?.trim() && !confirm('지금 입력된 상품설명을 AI 초안으로 바꾸시겠습니까?')) {
    return;
  }

  draft.value = null;
  try {
    uiStore.showLoading(`${hasReference.value ? '참고 자료를 읽고' : '웹에서 상품 정보를 찾아'} 설명을 작성 중입니다. 최대 1분 정도 걸릴 수 있습니다...`);

    const formData = createDraftForm();
    formData.append('referenceText', referenceText.value);
    referenceImages.value.forEach((image, index) => formData.append('referenceImages', image.blob, `reference${index + 1}.jpg`));

    const response = await api.post<ApiResponse<DescriptionDraft>>('/itemDetail/generateDescription', formData);

    if (response.data?.RESULT === Constant.RESULT_SUCCESS) {
      draft.value = response.data.OUT_DATA;
      if (draft.value.rmrk) {
        itemDetail.value.rmrk = draft.value.rmrk;
        toastRef.value?.showToast('초안을 작성했습니다. 내용을 확인한 뒤 저장해주세요.');
      } else {
        toastRef.value?.showToast('참고 자료에서 상품 정보를 읽지 못했습니다. 더 또렷한 자료를 넣거나 웹에서 찾아주세요.');
      }
    } else {
      toastRef.value?.showToast(response.data?.OUT_RESULT_MSG || 'AI 설명 작성에 실패했습니다.');
    }
  } catch (error) {
    console.error(error);
    toastRef.value?.showToast('AI 설명 작성 중 오류가 발생했습니다.');
  } finally {
    uiStore.hideLoading();
  }
};

// 저장
const upsertItem = async () => {
  if (!validateForm()) return;

  if (!confirm('저장하시겠습니까?')) {
    return;
  }

  try {
    uiStore.showLoading('저장 중입니다...');

    //값 바인딩
    const payload = {
      itemSeq: itemDetail.value.itemSeq,
      itemNm: itemDetail.value.itemNm,
      unit: itemDetail.value.unit,
      price: itemDetail.value.price,
      rmrk: itemDetail.value.rmrk,
      itemTypeCode: itemDetail.value.itemTypeCode,
      itemDtlTypeCode: itemDetail.value.itemDtlTypeCode,
      soldOutYn: itemDetail.value.soldOutYn,
      useYn: itemDetail.value.useYn,
    };
    const formData = new FormData();
    for (const key in payload) {
      formData.append(key, String(payload[key as keyof typeof payload]));
    }

    //이미지를 변경한 경우 파라미터에 추가
    if (imageFile.value) {
      formData.append('imageFile', imageFile.value);
    }

    const response = await api.post('/itemDetail/upsertItem',
                                    formData,
                                   {withCredentials: true,}); // ✅ 쿠키 쓰면 필수

    if (response.data?.[Constant.RESULT] === Constant.RESULT_SUCCESS) {
      // 신규 등록이면 채번된 번호를 반영해, 다시 저장해도 중복 등록되지 않게 한다
      const savedItemSeq = itemDetail.value.itemSeq || response.data.OUT_DATA.itemSeq;
      itemDetail.value.itemSeq = savedItemSeq;
      imageFile.value = null;
      changeToView();
      toastRef.value?.showToast('저장되었습니다.');

      // 새로고침해도 같은 상품이 열리도록 주소를 맞추고, 저장된 값으로 다시 조회
      await router.replace({ path: route.path, query: { itemSeq: savedItemSeq } });
      await getItemDetail(savedItemSeq);
    } else {
      toastRef.value?.showToast(
        response.data?.OUT_RESULT_MSG || '저장에 실패했습니다.'
      );
    }
  } catch (error) {
    console.error(error);
    toastRef.value?.showToast('저장 중 오류가 발생했습니다.');
  } finally {
    uiStore.hideLoading();
  }
};

// 수정 버튼 클릭
const changeToModify = () => {
  mode.value = 'modify';
};

// 취소 버튼 클릭
const changeToView = () => {
  mode.value = 'view';
  clearDraft();
};

//개수 증가
const increaseCnt = async () => {
  itemDetail.value.cnt++;
}

//개수 감소
const decreaseCnt = async () => {
  if(itemDetail.value.cnt > 1) {itemDetail.value.cnt--;}
}

//판매단위 증가
const increaseUnit = async () => {
  itemDetail.value.unit++;
}

//판매단위 감소
const decreaseUnit = async () => {
  if(itemDetail.value.unit > 1) {itemDetail.value.unit--;}
}

onMounted(() => {
  getCategoryOptionList();
  if (itemSeq) { 
    getItemDetail(itemSeq); 
  } else {
    itemDetail.value = { ...DEFAULT_ITEM_DETAIL };
    changeToModify();
  }
});
</script>

<style scoped>
.order-container {
  padding: 24px 28px;
  background: #f9fbff;
  border-radius: 16px;
  box-shadow: 0 8px 18px rgba(15, 23, 42, 0.08);
  box-sizing: border-box;
}

.title {
  margin: 0 0 18px;
  font-size: 1.3rem;
  font-weight: 700;
  color: #0f172a;
}

.order-form {
  background: #ffffff;
  border-radius: 12px;
  padding: 20px 22px 16px;
  border: 1px solid #e2e8f0;
}

.form-row {
  display: flex;
  align-items: flex-start;
  margin-bottom: 16px;
}

.label {
  width: 90px;
  font-size: 0.9rem;
  font-weight: bold;
  text-align: right;
  margin-right: 1rem;
}

.field-wrap {
  flex: 1;
  font-size: 0.9rem;
}

.ai-draft {
  margin-top: 0.5rem;
}

.ai-draft-guide {
  font-size: 0.8rem;
  color: #64748b;
}

.ai-draft-buttons {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.5rem;
  margin-top: 0.5rem;
}

.reference-images {
  display: flex;
  flex-wrap: wrap;
  gap: 0.5rem;
  margin: 0.5rem 0 0;
  padding: 0;
  list-style: none;
  font-size: 0.75rem;
  text-align: center;
}

.reference-images li {
  position: relative;
  width: 80px;
}

.reference-images img {
  display: block;
  width: 80px;
  height: 80px;
  object-fit: cover;
  border: 1px solid #cbd5e1;
  border-radius: 6px;
}

.reference-images button {
  position: absolute;
  top: 2px;
  right: 2px;
  width: 22px;
  height: 22px;
  padding: 0;
  border: none;
  border-radius: 50%;
  background: rgba(15, 23, 42, 0.7);
  color: #fff;
  line-height: 1;
  cursor: pointer;
}

.ai-draft-read-text {
  max-height: 12rem;
  margin: 0.25rem 0 0;
  padding: 0.5rem;
  overflow-y: auto;
  border: 1px solid #cbd5e1;
  border-radius: 6px;
  background: #fff;
  font-family: inherit;
  white-space: pre-wrap;
  word-break: break-all;
}

.ai-draft-result {
  margin-top: 0.5rem;
  font-size: 0.8rem;
  color: #64748b;
}

.ai-draft-warning {
  font-size: 0.8rem;
  color: #dc2626;
}

.ai-draft-result ul {
  margin: 0.25rem 0 0;
  padding-left: 1.25rem;
}

.ai-draft-result a {
  color: #2563eb;
  word-break: break-all;
}

.field-wrap.small {
  max-width: 220px;
}

.image-preview {
  text-align: center;
}

.image-preview img {
  width: 99%;
  height: 99%;
  object-fit: contain;
}

/* file input 완전 숨김 */
.file-input-hidden {
  display: none;
}

/* 이미지 박스 */
.image-box {
  width: 10rem;
  height: 10rem;
  border: 1px solid #b8c4d1;
  border-radius: 4px;
  display: flex;
  align-items: center;
  justify-content: center;
  background: #f9fafb;
  overflow: hidden;
}

.image-box.is-modify {
  cursor: pointer;
}

/* 개수 */
.cnt-box {
  display: flex;
  align-items: center;
  gap: 8px;
}

.cnt-btn {
  width: 28px;
  height: 28px;
  border-radius: 6px;
  border: 1px solid #cbd5e1;
  background: #f1f5f9;
  color: #0f172a;
  font-size: 1.1rem;
  font-weight: 700;
  display: flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
  transition: all 0.15s ease;
  box-shadow: 0 2px 4px rgba(15, 23, 42, 0.08);
}

.cnt-value {
  font-size: 0.9rem;
  font-weight: bold;
  width: 1rem;
  text-align: center;
}

.category-dropdown{
  margin-right: 0.5rem;
}

/* 버튼 영역 */
.form-actions {
  margin-top: 8px;
  display: flex;
  justify-content: flex-end;
  gap: 0.5rem;
}

.sold-out-text {
  align-self: center;
  font-weight: 700;
  color: #dc2626;
}

.action-btn{
  width: 7rem;
  height: 2.5rem;
}

/* 휴대폰 화면 */
@media (max-width: 600px) {
  .order-container {
    padding: 1rem 0.75rem;
  }

  .order-form {
    padding: 1rem 0.75rem;
  }

  .form-row > .label {
    width: 4.25rem;
    flex-shrink: 0;
    margin-right: 0.75rem;
  }

  .field-wrap {
    min-width: 0;
  }

  /* 조회 모드의 상품명, 가격 */
  .field-wrap > .label {
    width: auto;
    margin-right: 0;
    text-align: left;
  }

  .action-btn {
    flex: 1;
  }

  .cnt-btn {
    width: 36px;
    height: 36px;
  }
}
</style>
