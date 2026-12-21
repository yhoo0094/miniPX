package com.mpx.minipx.framework.security;

import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.springframework.web.filter.OncePerRequestFilter;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mpx.minipx.framework.util.Constant;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

// 시험 환경에서만 등록한다. 신규 경로는 서비스와 저장소의 부작용을 확인한 뒤 허용한다.
final class TestReadOnlyFilter extends OncePerRequestFilter {

    private static final Set<String> POST_READS = Set.of(
            "/api/auth/check",
            "/api/user/getLoginInfo",
            "/api/common/getCodeList",
            "/api/item/getItemList",
            "/api/itemDetail/getItemDetail",
            "/api/itemNew/getNewOrder",
            "/api/manual/getManualList",
            "/api/manual/getManual",
            "/api/basket/getBasketList",
            "/api/order/getOrderList",
            "/api/mngOrder/getOrderList",
            "/api/mngUser/getMngUserList",
            "/api/aiLog/getAiSessionList",
            "/api/aiLog/getAiSessionDetail",
            "/api/loginLog/getLoginLogList",
            "/api/reqLog/getReqLogList");

    private static final Set<String> IMAGE_READS = Set.of(
            "/api/item/getItemImage", "/api/itemNew/getItemNewImage");
    private static final Pattern QUILL_IMAGE =
            Pattern.compile("/api/common/getQuillImage/[A-Za-z0-9_-]+(?:\\.[A-Za-z0-9_-]+)*");

    private final ObjectMapper objectMapper;

    TestReadOnlyFilter(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain chain) throws ServletException, IOException {
        String uri = request.getRequestURI();
        String context = request.getContextPath();
        String path = uri.startsWith(context) ? uri.substring(context.length()) : "";
        String contentType = request.getContentType();
        // 조회 경로에서도 멀티파트 해석으로 임시 파일이 생성되지 않도록 한다.
        boolean multipart = contentType != null && contentType.stripLeading()
                .regionMatches(true, 0, "multipart/", 0, "multipart/".length());
        boolean read = switch (request.getMethod()) {
            case "POST" -> POST_READS.contains(path);
            case "GET", "HEAD" -> IMAGE_READS.contains(path) || QUILL_IMAGE.matcher(path).matches();
            default -> false;
        };
        if (read && !multipart) {
            chain.doFilter(request, response);
            return;
        }

        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        response.setContentType("application/json");
        response.setCharacterEncoding("UTF-8");
        objectMapper.writeValue(response.getOutputStream(), Map.of(
                Constant.RESULT, Constant.RESULT_FAILURE,
                Constant.OUT_RESULT_MSG, "시험 환경에서는 확인된 조회 기능만 사용할 수 있습니다."));
    }
}
