-- 게스트(ROLE_SEQ 2)가 비밀번호변경 메뉴를 쓸 수 있게 권한을 0에서 1로 바꾼다
-- 20261229_guest_auth.sql의 이전 내용(비밀번호변경 0)을 이미 실행한 DB에만 필요하다.
-- 한 건만 바뀌며, 여러 번 실행해도 결과가 같다.
UPDATE tb_auth A                            /*테이블_권한*/
  JOIN tb_mnu M                             /*테이블_메뉴*/
    ON M.MNU_SEQ = A.MNU_SEQ                /*메뉴일련번호*/
   SET A.AUTH_GRADE   = 1                   /*권한등급(0:없음, 1:읽기, 2 이상:읽기/쓰기)*/
     , A.LST_UPD_SEQ  = 1                   /*최종수정자일련번호*/
     , A.LST_UPD_DTTI = NOW()               /*최종수정일시*/
 WHERE M.URL        = '/info/pwchng'        /*메뉴경로*/
   AND A.ROLE_SEQ   = '2'                   /*권한그룹일련번호*/
   AND A.AUTH_GRADE = 0;

-- 확인: 한 건이 조회되고 AUTH_GRADE가 1이어야 한다
SELECT M.MNU_SEQ, M.URL, M.MNU_NM, A.ROLE_SEQ, A.AUTH_GRADE
  FROM tb_mnu M
  JOIN tb_auth A
    ON A.MNU_SEQ = M.MNU_SEQ
 WHERE M.URL      = '/info/pwchng'
   AND A.ROLE_SEQ = '2';
