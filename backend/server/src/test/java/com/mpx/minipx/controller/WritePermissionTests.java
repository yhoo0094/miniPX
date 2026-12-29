package com.mpx.minipx.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Base64;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.mpx.minipx.controller.common.CommonController;
import com.mpx.minipx.controller.info.ManualController;
import com.mpx.minipx.controller.market.ItemDetailController;
import com.mpx.minipx.entity.TbUser;
import com.mpx.minipx.framework.util.JwtUtil;
import com.mpx.minipx.repository.RedisPermissionRepository;
import com.mpx.minipx.service.common.CommonService;
import com.mpx.minipx.service.info.ManualService;
import com.mpx.minipx.service.market.ItemDescriptionService;
import com.mpx.minipx.service.market.ItemDetailService;

import jakarta.servlet.http.Cookie;

// 수정 권한(2 이상)이 없으면 저장 API가 서비스까지 가지 않는지 확인한다. DB와 Redis 없이 실행한다.
class WritePermissionTests {

    private static final String SECRET = Base64.getEncoder().encodeToString(new byte[64]);

    private final ItemDetailService itemDetailService = mock(ItemDetailService.class);
    private final ManualService manualService = mock(ManualService.class);
    private final CommonService commonService = mock(CommonService.class);
    private final RedisPermissionRepository permissions = mock(RedisPermissionRepository.class);
    private MockMvc mvc;

    @BeforeEach
    void setUp() throws Exception {
        when(permissions.hasWritePermission(any(), any())).thenCallRealMethod();
        when(permissions.getPermission(any(), any())).thenReturn(Optional.empty());
        when(permissions.getPermission(Mockito.eq("reader"), any())).thenReturn(Optional.of(1));
        when(permissions.getPermission("admin", "/market/itemDetail")).thenReturn(Optional.of(99));
        when(permissions.getPermission("admin", "/info/mngManual")).thenReturn(Optional.of(99));

        Map<String, Object> success = Map.of("RESULT", "RESULT_SUCCESS");
        when(itemDetailService.upsertItem(any(), any())).thenReturn(success);
        when(manualService.upsertManual(any())).thenReturn(success);
        when(commonService.quillUploadImage(any())).thenReturn("/img");

        ItemDetailController item = new ItemDetailController(itemDetailService, mock(ItemDescriptionService.class), permissions);
        ManualController manual = new ManualController();
        ReflectionTestUtils.setField(manual, "manualService", manualService);
        ReflectionTestUtils.setField(manual, "redisPermissionRepository", permissions);
        CommonController common = new CommonController(commonService, permissions);
        for (Object controller : new Object[] { item, manual, common }) {
            ReflectionTestUtils.setField(controller, "jwtSecret", SECRET);
        }
        mvc = MockMvcBuilders.standaloneSetup(item, manual, common).build();
    }

    private MockHttpServletRequestBuilder[] requests() {
        return new MockHttpServletRequestBuilder[] {
                multipart("/api/itemDetail/upsertItem").param("itemNm", "시험"),
                post("/api/manual/upsertManual").contentType(MediaType.APPLICATION_JSON).content("{}"),
                multipart("/api/common/quillUploadImage").file(new MockMultipartFile("file", "a.png", "image/png", new byte[] { 1 })) };
    }

    private Cookie login(String userId) {
        TbUser user = mock(TbUser.class);
        when(user.getUserId()).thenReturn(userId);
        when(user.getUserSeq()).thenReturn(1L);
        return new Cookie("accessToken", JwtUtil.generateToken(user, SECRET, 60_000));
    }

    @Test
    void 수정_권한이_없으면_저장하지_않는다() throws Exception {
        for (String userId : new String[] { "reader", "unknown" }) {
            for (MockHttpServletRequestBuilder request : requests()) {
                mvc.perform(request.cookie(login(userId)))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.RESULT").value("RESULT_FAILURE"));
            }
        }
        verify(itemDetailService, never()).upsertItem(any(), any());
        verify(manualService, never()).upsertManual(any());
        verify(commonService, never()).quillUploadImage(any());
    }

    @Test
    void 수정_권한이_있으면_저장한다() throws Exception {
        for (MockHttpServletRequestBuilder request : requests()) {
            mvc.perform(request.cookie(login("admin")))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.RESULT").value("RESULT_SUCCESS"));
        }
    }
}
