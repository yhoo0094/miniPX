-- 비슷한 상품 검색 캐시(Redis) 사용 여부를 정책으로 추가한다
-- 관리자홈에서 켜고 끌 수 있다. 이미 있으면 추가하지 않으므로 여러 번 실행해도 결과가 같다.
INSERT INTO tb_poli                         /*테이블_정책*/
     ( POLI_CODE                            /*정책분류코드(01:사용자, 02:검색)*/
     , POLI_NM                              /*정책명*/
     , POLI_VAL                             /*정책값*/
     , RMRK                                 /*정책비고*/
     , FST_REG_SEQ                          /*최초등록자일련번호*/
     , FST_REG_DTTI                         /*최초등록일시*/
     , LST_UPD_SEQ                          /*최종수정자일련번호*/
     , LST_UPD_DTTI                         /*최종수정일시*/
     )
SELECT '02'
     , 'SIMILAR_CACHE_YN'
     , 'Y'
     , '비슷한 상품 검색 캐시 사용 여부(Y/N)'
     , 1
     , NOW()
     , 1
     , NOW()
  FROM DUAL
 WHERE NOT EXISTS (SELECT 1 FROM tb_poli WHERE POLI_NM = 'SIMILAR_CACHE_YN');

-- 확인: 한 건이 조회되어야 한다
SELECT POLI_SEQ, POLI_CODE, POLI_NM, POLI_VAL, RMRK
  FROM tb_poli
 WHERE POLI_NM = 'SIMILAR_CACHE_YN';
