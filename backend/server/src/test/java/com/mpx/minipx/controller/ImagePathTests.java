package com.mpx.minipx.controller;

import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.mpx.minipx.controller.common.CommonController;
import com.mpx.minipx.controller.market.ItemController;
import com.mpx.minipx.controller.market.ItemNewController;
import com.mpx.minipx.repository.RedisPermissionRepository;
import com.mpx.minipx.service.common.CommonService;
import com.mpx.minipx.service.market.ItemNewService;
import com.mpx.minipx.service.market.ItemService;

// 이미지 조회 API가 이미지 폴더 밖의 파일을 돌려주지 않는지 확인한다. DB 없이 실행한다.
class ImagePathTests {

    private static final String[] QUERY_URLS = { "/api/item/getItemImage", "/api/itemNew/getItemNewImage" };

    @TempDir
    Path root;
    private MockMvc mvc;

    @BeforeEach
    void setUp() throws Exception {
        Path images = Files.createDirectories(root.resolve("img"));
        Files.createDirectories(images.resolve("sub"));
        Files.createDirectories(root.resolve("img-other"));
        Files.writeString(images.resolve("ok.png"), "IMAGE");
        Files.writeString(root.resolve("secret.txt"), "SECRET");
        Files.writeString(root.resolve("img-other/secret.txt"), "SECRET");
        String basePath = images + java.io.File.separator;

        // 파일 경로만 다루므로 나머지 의존성 없이 실제 메소드를 실행한다
        ItemService itemService = mock(ItemService.class, CALLS_REAL_METHODS);
        ItemNewService itemNewService = mock(ItemNewService.class, CALLS_REAL_METHODS);
        ReflectionTestUtils.setField(itemService, "imageBasePath", basePath);
        ReflectionTestUtils.setField(itemNewService, "imageBasePath", basePath);

        ItemController item = new ItemController(itemService);
        ItemNewController itemNew = new ItemNewController(itemNewService);
        CommonController common = new CommonController(mock(CommonService.class), mock(RedisPermissionRepository.class));
        ReflectionTestUtils.setField(common, "quillImagePath", basePath);
        mvc = MockMvcBuilders.standaloneSetup(item, itemNew, common).build();
    }

    @Test
    void 폴더_안의_이미지는_돌려준다() throws Exception {
        for (String url : QUERY_URLS) {
            mvc.perform(get(url).param("img", "ok.png")).andExpect(status().isOk()).andExpect(content().string("IMAGE"));
        }
        mvc.perform(get("/api/common/getQuillImage/{name}", "ok.png"))
                .andExpect(status().isOk()).andExpect(content().string("IMAGE"));
    }

    @Test
    void 폴더_밖의_파일과_폴더는_돌려주지_않는다() throws Exception {
        String[] names = { "../secret.txt", "sub/../../secret.txt", "../img-other/secret.txt",
                root.resolve("secret.txt").toString(), "sub", ".", "..", "없는파일.png", "a\0.png" };
        for (String url : QUERY_URLS) {
            for (String name : names) {
                mvc.perform(get(url).param("img", name)).andExpect(status().isNoContent()).andExpect(content().string(""));
            }
        }
        mvc.perform(get("/api/common/getQuillImage/{name}", "..")).andExpect(status().isNoContent()).andExpect(content().string(""));
    }
}
