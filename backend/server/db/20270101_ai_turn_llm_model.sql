-- AI 상담 답변마다 실제로 답한 모델을 남긴다(외부 API 또는 Mac mini)
-- 백엔드 배포 전에 한 번 실행한다. 이전 버전의 백엔드도 그대로 동작한다.
ALTER TABLE tb_ai_turn                      /*테이블_AI턴*/
    ADD COLUMN LLM_MODEL VARCHAR(50) NULL COMMENT '답변한 LLM모델' AFTER FINAL_ANSWER;

-- 확인: 한 건이 조회되어야 한다
SELECT COLUMN_NAME, COLUMN_TYPE, COLUMN_COMMENT
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE()
   AND TABLE_NAME   = 'tb_ai_turn'
   AND COLUMN_NAME  = 'LLM_MODEL';
