package com.mpx.minipx.service.common;

import java.time.LocalDateTime;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mpx.minipx.controller.common.BaseController;
import com.mpx.minipx.entity.TbToken;
import com.mpx.minipx.repository.TbTokenRepository;

import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
@Service
public class AuthService {
	
	protected static final Log log = LogFactory.getLog(BaseController.class);
//	protected static final Logger logger = LogManager.getLogger(ControllerAdvice.class);	
	
	private final TbTokenRepository tbTokenRepository;
	
    /**
     * @메소드명: saveRefreshToken
     * @작성자: KimSangMin
     * @생성일: 2026. 12. 16.
     * @설명: 로그인한 기기 정보 저장
     */
    @Transactional
    public void saveRefreshToken(String tokenId, String userId, Long userSeq, long validityInMillis, String deviceInfo) {
        LocalDateTime now = LocalDateTime.now();

        // 기간이 지난 이전 로그인 정리
        tbTokenRepository.deleteByUserIdAndExpiryDttiBefore(userId, now);

        TbToken token = TbToken.builder()
                .tokenId(tokenId)
                .userId(userId)
                .createDtti(now)
                .expiryDtti(now.plusSeconds(validityInMillis / 1000)) // 밀리초 → 초
                .deviceInfo(deviceInfo)
                .fstRegSeq(userSeq)
                .fstRegDtti(now)
                .lstUpdSeq(userSeq)
                .lstUpdDtti(now)
                .build();

        tbTokenRepository.save(token);
    } 

    /**
     * @메소드명: removeOtherLogins
     * @작성자: KimSangMin
     * @생성일: 2026. 12. 16.
     * @설명: 사용자의 다른 기기 로그인 정보 제거. keepTokenId가 null이면 모든 기기를 제거한다
     */
    @Transactional
    public void removeOtherLogins(String userId, String keepTokenId) {
        if (keepTokenId == null) {
            tbTokenRepository.deleteByUserId(userId);
        } else {
            tbTokenRepository.deleteByUserIdAndTokenIdNot(userId, keepTokenId);
        }
    }

    /**
     * @메소드명: extendRefreshToken
     * @작성자: KimSangMin
     * @생성일: 2026. 12. 16.
     * @설명: 로그인 유지 기간 연장. 로그아웃된 기기면 false를 반환한다
     */
    @Transactional
    public boolean extendRefreshToken(String tokenId, String userId, long validityInMillis) {
        LocalDateTime now = LocalDateTime.now();
        return tbTokenRepository.extendExpiry(tokenId, userId, now.plusSeconds(validityInMillis / 1000), now) > 0;
    }
    
}
