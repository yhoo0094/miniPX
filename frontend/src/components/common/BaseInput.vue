<template>
  <div class="base-input" :style="wrapperStyle">
    <label v-if="label" :for="id">{{ label }}</label>
    <input
      :id="id"
      :type="props.type"
      :value="modelValue"
      :placeholder="placeholder"
      :disabled="disabled"
      :readonly="readonly"
      :maxlength="(props.type === 'text' || props.type === 'password') ? props.maxlength : undefined"
      :min="type === 'number' ? min : undefined"
      :max="type === 'number' ? max : undefined"
      :step="type === 'number' ? step : undefined"
      :style="{
        ...styleProp,
        textAlign: inputAlign
      }"
      @input="onInput"
    />
  </div>
</template>

<script setup lang="ts">
import { ref, computed } from 'vue';

// ✅ Props 타입 정의
interface Props {
  id?: string;
  label?: string;
  type?: 'text' | 'number' | 'password' | 'date';
  modelValue: string | number;
  placeholder?: string;
  disabled?: boolean;
  readonly?: boolean;
  width?: string | number;
  height?: string | number;
  padding?: string | number;
  align?: 'left' | 'center' | 'right';
  display?: 'flex' | 'inline-flex' | 'block';
  maxlength?: number;

  /* 숫자 전용 옵션 */
  min?: number;
  max?: number;
  step?: number;
  numberOnly?: boolean; 
}

const props = withDefaults(defineProps<Props>(), {
  maxlength: 100,
  type: 'text',
});

  // ✅ Emits 타입 정의
  const emit = defineEmits<{
    (e: 'update:modelValue', value: string | number): void;
  }>();
  
  /* base-input(wrapper)에 적용될 style */
  const wrapperStyle = computed(() => ({
    display: props.display ?? 'flex',
  }));

  // 버튼의 width와 height 값 계산 (매개변수 값이 없으면 기본값 사용)
  const styleProp = computed(() => {
    return {
      width: props.width,  
      height: props.height, 
      padding: props.padding, 
      textAlign: inputAlign.value,
    };
  });

  //입력 제어 로직
  const onInput = (e: Event) => {
    const target = e.target as HTMLInputElement;
    let value: string | number = target.value;

    if (props.type === 'number' || props.numberOnly) {
      //숫자 타입일 때
      value = value.replace(/[^0-9]/g, '');
      emit('update:modelValue', value === '' ? '' : Number(value));
    } else {
      emit('update:modelValue', value);
    }
  };  

  //정렬 로직
  const inputAlign = computed(() => {
    if (props.align) return props.align;
    if (props.type === 'number' || props.numberOnly) return 'right';
    return 'left';
  });
</script>

<style scoped>
.base-input {
  display: flex;
  flex-direction: column; /* label 위, input 아래 자연스럽게 배치 */
  /* flex: 1; */
}

/* label 스타일 */
.base-input label {
  font-size: 0.85rem;
  font-weight: 600;
  color: #0c254d;
  margin-bottom: 0.35rem;
}

/* input 스타일 */
.base-input input {
  height: 2rem;
  padding: 0 0.75rem;
  border: 1.5px solid #b8c4d1;
  border-radius: 8px;
  font-size: 1rem;
  outline: none;
  transition: all 0.2s ease;
  background-color: #f8fbff;
  /* flex: 1; */
}

/* placeholder */
.base-input input::placeholder {
  color: #9aa5b1;
}

/* focus 스타일 */
.base-input input:focus {
  border-color: #0c7bce;
  background-color: #ffffff;
  box-shadow: 0 0 0 3px rgba(12, 123, 206, 0.15);
}

/* hover 스타일 */
.base-input input:hover {
  border-color: #7a8ea5;
}

/* readonly 기본 상태 */
.base-input input[readonly] {
  background-color: #f3f4f6;
  cursor: default;
}

/* readonly + focus → 효과 제거 */
.base-input input[readonly]:focus {
  border-color: #b8c4d1;
  background-color: #f3f4f6;
  box-shadow: none;
}

/* readonly + hover → 효과 제거 */
.base-input input[readonly]:hover {
  border-color: #b8c4d1;
}

/* 휴대폰 화면 */
@media (max-width: 600px) {
  .base-input {
    min-width: 0;
  }

  /* 16px보다 작으면 아이폰이 입력할 때 화면을 확대한다 */
  .base-input input {
    width: 100%;
    min-height: 36px;
    padding: 0 0.5rem;
    box-sizing: border-box;
    font-size: 16px;
  }

  /* 날짜는 글자를 직접 입력하지 않으므로 잘리지 않게 원래 크기로 둔다 */
  .base-input input[type='date'] {
    font-size: 1rem;
  }
}
</style>
