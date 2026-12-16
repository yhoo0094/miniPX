package com.mpx.minipx.controller.common;

import com.mpx.minipx.entity.TbUser;
import com.mpx.minipx.framework.util.Constant;
import com.mpx.minipx.framework.util.JwtUtil;
import com.mpx.minipx.repository.RedisPermissionRepository;
import com.mpx.minipx.repository.TbUserRepository;
import com.mpx.minipx.service.common.AuthService;

import io.jsonwebtoken.Claims;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RequiredArgsConstructor
@RestController
@RequestMapping("/api/auth")
public class AuthController {
	
	@Autowired
	private AuthService authService;	
	
    @Autowired
    private TbUserRepository tbUserRepository;	
    
    @Autowired
    private RedisPermissionRepository redisPermissionRepository;      

    @Value("${jwt.secret}")
    private String jwtSecret;

    /**
     * @메소드명: checkAuth
     * @작성자: KimSangMin
     * @생성일: 2025. 7. 14.
     * @설명: 페이지 이동에 대한 권한 체크
     */
    @PostMapping("/check")
    public Map<String, Object> checkAuth(@RequestBody Map<String, Object> inData, HttpServletRequest request, HttpServletResponse response) {
    	Map<String, Object> result = new HashMap<>();

    		String token = JwtUtil.extractTokenFromCookies(request, "accessToken");    	
    	
		// 쿠키에 token이 없을 때
		if (token == null) {
			result.put("authenticated", false);
			return result;
		}

		// 토큰 유효성 체크
		Claims claims = JwtUtil.validateToken(token, jwtSecret);
		if (claims == null) {
			result.put("authenticated", false);
			return result;
		}

		// 권한 체크
		String path = (String) inData.get("path");
		if ("/main".equals(path)) { // main 접속은 권한 체크 X
			result.put("authGrade", 1);
		} else {
			String userId = claims.getSubject();
			Optional<Integer> authGrade = redisPermissionRepository.getPermission(userId, path);
			if (!authGrade.isPresent()) { // 해당 경로에 대한 권한 정보가 없음
				result.put("authenticated", false);
				return result;
			} else {
				result.put("authGrade", authGrade.get());
			}
		}

		result.put("authenticated", true);
		return result;
	}
    
    /**
     * @메소드명: reissue
     * @작성자: KimSangMin
     * @생성일: 2025. 7. 2.
     * @설명: 토큰 재발급
     */
    @PostMapping("/reissue")
    public ResponseEntity<?> reissue(@RequestBody Map<String, Object> inData, @CookieValue(value = "refreshToken", required = false) String refreshToken, HttpServletResponse response) {
    	Map<String, Object> result = new HashMap<>();
    	
        if (refreshToken == null) {
            return ResponseEntity.status(401).body("Refresh token not found");
        }   	
        
        Claims claims;
        try {
            claims = JwtUtil.validateToken(refreshToken, jwtSecret);
        } catch (Exception e) {
            return ResponseEntity.status(401).body("Invalid refresh token");
        }        
        String userId = claims.getSubject();
        String tokenId = claims.get("tokenId", String.class);

        // 삭제되었거나 사용 중지된 계정은 재발급하지 않는다
        TbUser user = tbUserRepository.findByUserId(userId); 
        if (user == null || "N".equals(user.getUseYn())) {
            return ResponseEntity.status(401).body("Unavailable user");
        }

        // 로그아웃되지 않은 기기인지 확인하고 유지 기간 연장
        // (여러 탭이 동시에 재발급해도 실패하지 않도록 토큰 문자열은 비교하지 않는다)
        if (tokenId == null || !authService.extendRefreshToken(tokenId, userId, Constant.REFRESH_TOKEN_VALIDITY)) {
            return ResponseEntity.status(401).body("Refresh token not found");
        }

        // accessToken, refreshToken 재발급
        String newAccessToken = JwtUtil.generateToken(user, jwtSecret, Constant.ACCESS_TOKEN_VALIDITY);
        String newRefreshToken = JwtUtil.generateRefreshToken(user, jwtSecret, tokenId);
        response.addCookie(JwtUtil.createTokenCookie("accessToken", newAccessToken));
        response.addCookie(JwtUtil.createTokenCookie("refreshToken", newRefreshToken));
        
        return ResponseEntity.ok(result);
    }
    
}

	