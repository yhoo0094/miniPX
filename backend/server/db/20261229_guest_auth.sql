-- 게스트(ROLE_SEQ 2)의 메뉴 권한을 일반 사용자(ROLE_SEQ 1)와 같게 맞춘다
-- 이전 값(98)은 관리자 메뉴 접속과 상품·매뉴얼 수정까지 허용한다.
-- 게스트 계정을 만들기 전에 한 번 실행한다. 여러 번 실행해도 결과가 같다.
INSERT INTO tb_auth                         /*테이블_권한*/
     ( MNU_SEQ                              /*메뉴일련번호*/
     , ROLE_SEQ                             /*권한그룹일련번호*/
     , AUTH_GRADE                           /*권한등급(0:없음, 1:읽기, 2 이상:읽기/쓰기)*/
     , AUTH_NM                              /*권한명*/
     , FST_REG_SEQ                          /*최초등록자일련번호*/
     , FST_REG_DTTI                         /*최초등록일시*/
     , LST_UPD_SEQ                          /*최종수정자일련번호*/
     , LST_UPD_DTTI                         /*최종수정일시*/
     )
SELECT M.MNU_SEQ
     , '2'
     , IF(M.URL = '/info/pwchng', 0, IFNULL(A.AUTH_GRADE, 0))    /*함께 쓰는 계정이라 비밀번호는 바꿀 수 없다*/
     , '게스트'
     , 1
     , NOW()
     , 1
     , NOW()
  FROM tb_mnu M
  LEFT JOIN tb_auth A
    ON A.MNU_SEQ = M.MNU_SEQ
   AND A.ROLE_SEQ = '1'
    ON DUPLICATE KEY UPDATE
       AUTH_GRADE   = VALUES(AUTH_GRADE)
     , AUTH_NM      = VALUES(AUTH_NM)
     , LST_UPD_SEQ  = VALUES(LST_UPD_SEQ)
     , LST_UPD_DTTI = VALUES(LST_UPD_DTTI);

-- 확인: 관리자 메뉴와 비밀번호변경은 0, 나머지는 1이어야 한다
SELECT M.MNU_SEQ, M.URL, M.MNU_NM, A.AUTH_GRADE
  FROM tb_mnu M
  JOIN tb_auth A
    ON A.MNU_SEQ = M.MNU_SEQ
 WHERE A.ROLE_SEQ = '2'
 ORDER BY M.MNU_SEQ;
