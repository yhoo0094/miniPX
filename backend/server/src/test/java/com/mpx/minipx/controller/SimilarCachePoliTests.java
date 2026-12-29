package com.mpx.minipx.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Base64;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.mpx.minipx.controller.admin.MngPoliController;
import com.mpx.minipx.entity.TbUser;
import com.mpx.minipx.framework.util.JwtUtil;
import com.mpx.minipx.service.admin.MngPoliService;

import jakarta.servlet.http.Cookie;

// 관리자만 검색 캐시를 켜고 끌 수 있는지 확인한다. DB 없이 실행한다.
class SimilarCachePoliTests {

    private static final String SECRET = Base64.getEncoder().encodeToString(new byte[64]);

    private final SqlSessionTemplate sqlSession = mock(SqlSessionTemplate.class);
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        MngPoliService service = new MngPoliService();
        ReflectionTestUtils.setField(service, "sqlSession", sqlSession);
        MngPoliController controller = new MngPoliController(service);
        ReflectionTestUtils.setField(controller, "jwtSecret", SECRET);
        mvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    private ResultActions call(String api, int roleSeq, String body) throws Exception {
        TbUser user = mock(TbUser.class);
        when(user.getUserId()).thenReturn("tester");
        when(user.getUserSeq()).thenReturn(7L);
        when(user.getRoleSeq()).thenReturn(roleSeq);
        return mvc.perform(post("/api/mngPoli/" + api).contentType(MediaType.APPLICATION_JSON).content(body)
                .cookie(new Cookie("accessToken", JwtUtil.generateToken(user, SECRET, 60_000)))).andExpect(status().isOk());
    }

    @Test
    void 관리자가_아니면_조회하거나_바꿀_수_없다() throws Exception {
        for (int roleSeq : new int[] { 1, 2 }) {
            call("getSimilarCache", roleSeq, "{}").andExpect(jsonPath("$.RESULT").value("RESULT_FAILURE"));
            call("updateSimilarCache", roleSeq, "{\"useYn\":\"N\"}").andExpect(jsonPath("$.RESULT").value("RESULT_FAILURE"));
        }
        verifyNoInteractions(sqlSession);
    }

    @Test
    @SuppressWarnings("unchecked")
    void 관리자가_바꾸면_누가_바꿨는지_남긴다() throws Exception {
        when(sqlSession.update(contains("updatePoliVal"), any())).thenReturn(1);
        call("updateSimilarCache", 3, "{\"useYn\":\"N\",\"loginUserSeq\":99}")
                .andExpect(jsonPath("$.RESULT").value("RESULT_SUCCESS")).andExpect(jsonPath("$.OUT_DATA.useYn").value("N"));

        ArgumentCaptor<Object> param = ArgumentCaptor.forClass(Object.class);
        verify(sqlSession).update(contains("updatePoliVal"), param.capture());
        assertEquals(Map.of("poliNm", "SIMILAR_CACHE_YN", "poliVal", "N", "loginUserSeq", 7), (Map<String, Object>) param.getValue());
    }

    @Test
    void 잘못된_값이나_없는_정책은_실패로_알린다() throws Exception {
        call("updateSimilarCache", 3, "{\"useYn\":\"X\"}").andExpect(jsonPath("$.RESULT").value("RESULT_FAILURE"));
        verifyNoInteractions(sqlSession);
        call("updateSimilarCache", 3, "{\"useYn\":\"Y\"}").andExpect(jsonPath("$.RESULT").value("RESULT_FAILURE"));
        call("getSimilarCache", 3, "{}").andExpect(jsonPath("$.RESULT").value("RESULT_FAILURE"));
    }
}
