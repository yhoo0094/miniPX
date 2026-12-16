package com.mpx.minipx.repository;

import com.mpx.minipx.entity.TbToken;

import java.time.LocalDateTime;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TbTokenRepository extends JpaRepository<TbToken, String> {
	void deleteByUserId(String userId);
	void deleteByUserIdAndTokenIdNot(String userId, String tokenId);
	void deleteByTokenIdAndUserId(String tokenId, String userId);
	void deleteByUserIdAndExpiryDttiBefore(String userId, LocalDateTime now);

	// 로그인 유지 기간 연장 (로그아웃으로 지워진 행이 되살아나지 않도록 UPDATE로 처리)
	@Modifying
	@Query("UPDATE TbToken t SET t.expiryDtti = :expiry, t.lstUpdDtti = :now WHERE t.tokenId = :tokenId AND t.userId = :userId")
	int extendExpiry(@Param("tokenId") String tokenId, @Param("userId") String userId, @Param("expiry") LocalDateTime expiry, @Param("now") LocalDateTime now);
}
