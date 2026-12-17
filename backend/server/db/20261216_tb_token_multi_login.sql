-- 기기별 로그인 유지: tb_token의 기본키를 사용자(USER_ID)에서 로그인 단위(TOKEN_ID)로 변경
-- 백엔드 배포 직전에 한 번 실행한다. 배포 후 기존 로그인은 모두 풀리므로 한 번씩 다시 로그인해야 한다.
ALTER TABLE tb_token
    ADD COLUMN TOKEN_ID VARCHAR(36) NULL COMMENT '로그인 기기별 토큰아이디' FIRST;

-- 기존 행은 새 방식에서 쓰이지 않으므로 중복되지 않는 값만 채운다 (USER_ID당 1건)
-- MySQL Workbench의 안전 업데이트 모드에서 막히지 않도록 잠시 끈다
SET @old_safe_updates = @@SQL_SAFE_UPDATES;
SET SQL_SAFE_UPDATES = 0;
UPDATE tb_token SET TOKEN_ID = USER_ID;
SET SQL_SAFE_UPDATES = @old_safe_updates;

ALTER TABLE tb_token
    MODIFY COLUMN TOKEN_ID VARCHAR(36) NOT NULL COMMENT '로그인 기기별 토큰아이디' FIRST,
    DROP PRIMARY KEY,
    ADD PRIMARY KEY (TOKEN_ID),
    ADD INDEX IDX_TB_TOKEN_USER_ID (USER_ID);

-- TOKEN 컬럼은 더 이상 사용하지 않는다. 이전 버전으로 되돌릴 때를 위해 남겨 둔다.
