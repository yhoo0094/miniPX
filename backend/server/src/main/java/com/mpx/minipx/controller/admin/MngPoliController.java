package com.mpx.minipx.controller.admin;

import java.util.HashMap;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.mpx.minipx.framework.util.Constant;
import com.mpx.minipx.framework.util.JwtUtil;
import com.mpx.minipx.service.admin.MngPoliService;

import io.jsonwebtoken.Claims;
import jakarta.servlet.http.HttpServletRequest;

@RestController
@RequestMapping("/api/mngPoli")
public class MngPoliController {
	
    @Value("${jwt.secret}")
    private String jwtSecret;  // JWT 비밀 키 (application.properties에서 가져오기)	

    private final MngPoliService mngPoliService;

    public MngPoliController(MngPoliService mngPoliService) {
        this.mngPoliService = mngPoliService;
    }

    /**
     * @메소드명: getSimilarCache
     * @작성자: KimSangMin
     * @생성일: 2026. 12. 29.
     * @설명: 비슷한 상품 검색 캐시 설정 조회
     */
    @PostMapping("/getSimilarCache")
    public ResponseEntity<?> getSimilarCache(HttpServletRequest request) throws Exception {
		// 사용자 정보 추출
		String accessToken = JwtUtil.extractTokenFromCookies(request, "accessToken");
		Claims claims;
		try {
			claims = JwtUtil.validateToken(accessToken, jwtSecret);
		} catch (Exception e) {
			return ResponseEntity.status(401).body("Invalid token");
		}
		
		//관리자 권한 검증
		if (!Integer.valueOf(3).equals(claims.get("roleSeq", Integer.class))) {
			Map<String, Object> result = new HashMap<>();
			result.put(Constant.RESULT, Constant.RESULT_FAILURE);
			result.put(Constant.OUT_RESULT_MSG, "적합한 권한이 아닙니다.");
			return ResponseEntity.ok(result);
		}
		
		return ResponseEntity.ok(mngPoliService.getSimilarCache());
    }

    /**
     * @메소드명: updateSimilarCache
     * @작성자: KimSangMin
     * @생성일: 2026. 12. 29.
     * @설명: 비슷한 상품 검색 캐시 켜기·끄기
     */
    @PostMapping("/updateSimilarCache")
    public ResponseEntity<?> updateSimilarCache(@RequestBody Map<String, Object> inData, HttpServletRequest request) throws Exception {
		// 사용자 정보 추출
		String accessToken = JwtUtil.extractTokenFromCookies(request, "accessToken");
		Claims claims;
		try {
			claims = JwtUtil.validateToken(accessToken, jwtSecret);
		} catch (Exception e) {
			return ResponseEntity.status(401).body("Invalid token");
		}
		
		//관리자 권한 검증
		if (!Integer.valueOf(3).equals(claims.get("roleSeq", Integer.class))) {
			Map<String, Object> result = new HashMap<>();
			result.put(Constant.RESULT, Constant.RESULT_FAILURE);
			result.put(Constant.OUT_RESULT_MSG, "적합한 권한이 아닙니다.");
			return ResponseEntity.ok(result);
		}
		
		inData.put("loginUserSeq", claims.get("userSeq"));
		return ResponseEntity.ok(mngPoliService.updateSimilarCache(inData));
    }
}
