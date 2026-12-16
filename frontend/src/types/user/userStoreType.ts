import type { useUserStore } from '@/stores/userStore';

// 스토어 정의에서 타입을 가져온다 (따로 적으면 실제 스토어와 어긋날 수 있음)
export type PiniaUserStoreType = ReturnType<typeof useUserStore>;
