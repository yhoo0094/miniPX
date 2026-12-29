package com.mpx.minipx.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import com.mpx.minipx.entity.TbUser;
import com.mpx.minipx.repository.RedisPermissionRepository;
import com.mpx.minipx.repository.TbUserRepository;
import com.mpx.minipx.service.admin.MngUserService;
import com.mpx.minipx.service.common.AuthService;
import com.mpx.minipx.service.common.OpenAIService;
import com.mpx.minipx.service.common.QdrantService;
import com.mpx.minipx.service.common.UserService;

// 권한 변경과 게스트 제한을 확인한다. DB와 Redis 없이 실행한다.
class GuestAccountTests {

    private final SqlSessionTemplate sqlSession = mock(SqlSessionTemplate.class);
    private final TbUserRepository users = mock(TbUserRepository.class);
    private final AuthService authService = mock(AuthService.class);
    private final RedisPermissionRepository permissions = mock(RedisPermissionRepository.class);
    private final TbUser user = mock(TbUser.class);
    private MngUserService mngUserService;

    @BeforeEach
    void setUp() {
        when(sqlSession.selectOne(contains("countUserId"), any())).thenReturn(Map.of("cnt", 0));
        when(sqlSession.selectList(contains("getRoleList"))).thenReturn(List.of(
                Map.of("codeDetail", 1), Map.of("codeDetail", 2), Map.of("codeDetail", 3)));
        when(sqlSession.update(anyString(), any())).thenReturn(1);
        when(user.getUserSeq()).thenReturn(7L);
        when(user.getUserId()).thenReturn("tester");
        when(user.getRoleSeq()).thenReturn(1);
        when(user.getPwInitYn()).thenReturn("N");
        when(users.findByUserSeq(7L)).thenReturn(user);
        when(users.findByUserId("tester")).thenReturn(user);

        mngUserService = new MngUserService();
        ReflectionTestUtils.setField(mngUserService, "sqlSession", sqlSession);
        ReflectionTestUtils.setField(mngUserService, "tbUserRepository", users);
        ReflectionTestUtils.setField(mngUserService, "authService", authService);
        ReflectionTestUtils.setField(mngUserService, "redisPermissionRepository", permissions);
    }

    private Map<String, Object> update(Object roleSeq, int loginUserSeq) {
        Map<String, Object> inData = new HashMap<>(Map.of("userSeq", 7, "userId", "tester", "useYn", "Y", "loginUserSeq", loginUserSeq));
        if (roleSeq != null) {
            inData.put("roleSeq", roleSeq);
        }
        return mngUserService.updateUser(inData);
    }

    private void assertRejected(Map<String, Object> result) {
        assertEquals("RESULT_FAILURE", result.get("RESULT"));
        verify(sqlSession, never()).update(anyString(), any());
        verifyNoInteractions(authService, permissions);
    }

    @Test
    void 권한을_바꾸면_로그인을_해제하고_저장된_권한을_지운다() {
        assertEquals("RESULT_SUCCESS", update(2, 1).get("RESULT"));
        verify(authService).removeOtherLogins("tester", null);
        verify(permissions).deleteAllPermissions("tester");
    }

    @Test
    void 권한이_그대로거나_없으면_로그인을_유지한다() {
        assertEquals("RESULT_SUCCESS", update(1, 1).get("RESULT"));
        assertEquals("RESULT_SUCCESS", update(null, 1).get("RESULT"));
        verifyNoInteractions(authService, permissions);
    }

    @Test
    void 본인의_권한은_바꿀_수_없다() {
        assertRejected(update(2, 7));
    }

    @Test
    void 없는_권한은_지정할_수_없다() {
        assertRejected(update(9, 1));
    }

    @Test
    void 초기_비밀번호인_계정도_게스트로_지정할_수_있다() {
        when(user.getPwInitYn()).thenReturn("Y");
        assertEquals("RESULT_SUCCESS", update(2, 1).get("RESULT"));
        verify(sqlSession).update(contains("updateUser"), any());
    }

    @Test
    void 게스트도_비밀번호를_바꿀_수_있다() {
        BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
        String userPw = encoder.encode("a");
        when(user.getRoleSeq()).thenReturn(2);
        when(user.getUserPw()).thenReturn(userPw);
        UserService userService = new UserService(authService);
        ReflectionTestUtils.setField(userService, "sqlSession", sqlSession);
        ReflectionTestUtils.setField(userService, "tbUserRepository", users);
        ReflectionTestUtils.setField(userService, "passwordEncoder", encoder);

        Map<String, Object> result = userService.changePassword(
                new HashMap<>(Map.of("userId", "tester", "currentPassword", "a", "newPassword", "b")), null);

        assertEquals("RESULT_SUCCESS", result.get("RESULT"));
        verify(sqlSession).update(contains("changePassword"), any());
    }

    @Test
    void AI_사용여부가_Y가_아니면_상담하지_않는다() {
        when(user.getAiOpenYn()).thenReturn("N");
        com.openai.client.OpenAIClient client = mock(com.openai.client.OpenAIClient.class);
        OpenAIService openAIService = new OpenAIService(Optional.of(client), mock(QdrantService.class), "시험모델");
        ReflectionTestUtils.setField(openAIService, "sqlSession", sqlSession);
        ReflectionTestUtils.setField(openAIService, "tbUserRepository", users);

        String answer = openAIService.getAiAnswer(new HashMap<>(Map.of("loginUserSeq", 7, "question", "안녕"))).getAnswer();

        assertTrue(answer.contains("사용할 수 없는 계정"));
        verifyNoInteractions(client, sqlSession);
    }
}
