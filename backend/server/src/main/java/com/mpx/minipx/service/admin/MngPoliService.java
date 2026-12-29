package com.mpx.minipx.service.admin;

import java.util.HashMap;
import java.util.Map;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.mpx.minipx.framework.util.Constant;

@Service
public class MngPoliService {
	
	protected static final Log log = LogFactory.getLog(MngPoliService.class);
	
    private static final String SIMILAR_CACHE_YN = "SIMILAR_CACHE_YN";   // 비슷한 상품 검색 캐시 사용 여부
	
    @Autowired
    private SqlSessionTemplate sqlSession;      

    /**
     * @메소드명: isSimilarCacheOn
     * @작성자: KimSangMin
     * @생성일: 2026. 12. 29.
     * @설명: 비슷한 상품 검색 캐시 사용 여부. 정책이 없거나 읽지 못하면 사용하는 것으로 본다
     */
    public boolean isSimilarCacheOn() {
        try {
            return !"N".equals(sqlSession.selectOne("com.mpx.minipx.mapper.MngPoliMapper.getPoliVal", SIMILAR_CACHE_YN));
        } catch (RuntimeException e) {
            log.warn("검색 캐시 정책을 읽지 못해 사용하는 것으로 처리합니다: " + e.getClass().getSimpleName());
            return true;
        }
    }
    
    /**
     * @메소드명: getSimilarCache
     * @작성자: KimSangMin
     * @생성일: 2026. 12. 29.
     * @설명: 비슷한 상품 검색 캐시 설정 조회
     */
    public Map<String, Object> getSimilarCache() {
        Map<String, Object> result = new HashMap<>();
        String useYn = sqlSession.selectOne("com.mpx.minipx.mapper.MngPoliMapper.getPoliVal", SIMILAR_CACHE_YN);
        if (useYn == null) {
            result.put(Constant.RESULT, Constant.RESULT_FAILURE);
            result.put(Constant.OUT_RESULT_MSG, "검색 캐시 정책이 등록되어 있지 않습니다.");
            return result;
        }
        result.put(Constant.OUT_DATA, Map.of("useYn", useYn));
        result.put(Constant.RESULT, Constant.RESULT_SUCCESS);
        return result;
    }
    
    /**
     * @메소드명: updateSimilarCache
     * @작성자: KimSangMin
     * @생성일: 2026. 12. 29.
     * @설명: 비슷한 상품 검색 캐시 켜기·끄기. 다음 검색부터 적용된다
     */
    public Map<String, Object> updateSimilarCache(Map<String, Object> inData) {
        Map<String, Object> result = new HashMap<>();
        Object useYn = inData.get("useYn");
        if (!"Y".equals(useYn) && !"N".equals(useYn)) {
            result.put(Constant.RESULT, Constant.RESULT_FAILURE);
            result.put(Constant.OUT_RESULT_MSG, "사용 여부는 Y 또는 N이어야 합니다.");
            return result;
        }
        
        Map<String, Object> param = new HashMap<>();
        param.put("poliNm", SIMILAR_CACHE_YN);
        param.put("poliVal", useYn);
        param.put("loginUserSeq", inData.get("loginUserSeq"));
        int affected = sqlSession.update("com.mpx.minipx.mapper.MngPoliMapper.updatePoliVal", param);
        if (affected == 0) {
            result.put(Constant.RESULT, Constant.RESULT_FAILURE);
            result.put(Constant.OUT_RESULT_MSG, "검색 캐시 정책이 등록되어 있지 않습니다.");
            return result;
        }
        result.put(Constant.OUT_DATA, Map.of("useYn", useYn));
        result.put(Constant.RESULT, Constant.RESULT_SUCCESS);
        return result;
    }
}
