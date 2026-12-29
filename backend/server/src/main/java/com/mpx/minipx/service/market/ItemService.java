package com.mpx.minipx.service.market;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import java.nio.file.Path;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;

import com.mpx.minipx.controller.common.BaseController;
import com.mpx.minipx.dto.market.ItemImage;
import com.mpx.minipx.framework.util.Constant;
import com.mpx.minipx.framework.util.FileUtil;
import com.mpx.minipx.repository.SimilarSearchCacheRepository;
import com.mpx.minipx.service.admin.MngPoliService;
import com.mpx.minipx.service.common.QdrantService;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class ItemService {
	
	protected static final Log log = LogFactory.getLog(BaseController.class);
//	protected static final Logger logger = LogManager.getLogger(ControllerAdvice.class);
	
    @Autowired
    private SqlSessionTemplate sqlSession;      
	
    @Value("${jwt.secret}")
    private String jwtSecret;  // JWT 비밀 키 (application.properties에서 가져오기)    
    
    @Value("${item.image-path}")
    private String imageBasePath;    

    private final QdrantService qdrantService;
    private final SimilarSearchCacheRepository similarSearchCache;
    private final MngPoliService mngPoliService;

    @Value("${item.similar.min-score:0.55}")
    private double similarMinScore;     // 비슷한 상품으로 보여줄 최소 유사도

    @Value("${item.similar.score-gap:0.08}")
    private double similarScoreGap;     // 1등 유사도와의 최대 차이(1등보다 이만큼 이상 낮으면 제외)

    @Value("${item.similar.limit:10}")
    private int similarLimit;           // 비슷한 상품 최대 개수

    private static final int SIMILAR_SEARCH_TOP_K = 30;   // Qdrant에서 가져올 후보 수
    private static final int SIMILAR_CACHE_MAX_LENGTH = 50;   // 이보다 긴 검색어는 다시 쓰일 일이 적어 저장하지 않는다

    /**
     * @메소드명: getItemList
     * @작성자: KimSangMin
     * @생성일: 2025. 7. 17.
     * @설명: 상품 목록 조회
     */
    public Map<String, Object> getItemList(Map<String, Object> inData) {
    	Map<String, Object> result = new HashMap<String, Object>(); 
    	List<Map<String, Object>> list = sqlSession.selectList("com.mpx.minipx.mapper.ItemMapper.getItemList", inData);
    	result.put(Constant.OUT_DATA, list);
    	result.put(Constant.RESULT, Constant.RESULT_SUCCESS);
    	return result;
    }
    
    /**
     * @메소드명: getSimilarItemList
     * @작성자: KimSangMin
     * @생성일: 2026. 12. 19.
     * @설명: 검색어와 비슷한 상품 목록 조회
     *        - 상품명 검색(LIKE)에 이미 나오는 상품은 제외한다.
     *        - 1등 유사도에 가깝고 최소 유사도 이상인 상품만 돌려준다.
     *        - 임베딩·Qdrant 오류가 나도 상품 목록 검색은 계속 쓸 수 있도록 빈 목록으로 성공 처리한다.
     */
    public Map<String, Object> getSimilarItemList(Map<String, Object> inData) {
        qdrantService.requireEmbeddingAllowed();
    	Map<String, Object> result = new HashMap<String, Object>();
    	result.put(Constant.RESULT, Constant.RESULT_SUCCESS);
    	result.put(Constant.OUT_DATA, List.of());

    	String itemNm = inData.get("itemNm") == null ? "" : String.valueOf(inData.get("itemNm")).trim();
    	if (itemNm.isEmpty()) {
    		return result;
    	}

    	try {
    		List<Map<String, Object>> hits = findSimilarHits(itemNm);
    		if (hits.isEmpty()) {
    			return result;
    		}

    		// 결과는 유사도 높은 순으로 온다. 1등 점수를 기준으로 범위를 정한다.
    		double topScore = toDouble(hits.get(0).get("score"));
    		double cutScore = Math.max(similarMinScore, topScore - similarScoreGap);

    		List<Long> itemSeqList = new ArrayList<>();
    		for (Map<String, Object> hit : hits) {
    			if (toDouble(hit.get("score")) < cutScore) break;
    			itemSeqList.add(Long.valueOf(String.valueOf(hit.get("id"))));
    		}
    		if (itemSeqList.isEmpty()) {
    			return result;
    		}

    		Map<String, Object> param = new HashMap<>(inData);
    		param.put("itemNm", itemNm);
    		param.put("itemSeqList", itemSeqList);
    		List<Map<String, Object>> list = sqlSession.selectList("com.mpx.minipx.mapper.ItemMapper.getSimilarItemList", param);
    		if (list.size() > similarLimit) {
    			list = list.subList(0, similarLimit);
    		}
    		result.put(Constant.OUT_DATA, list);
    	} catch (Exception e) {
    		log.warn("비슷한 상품 조회 실패(상품명 검색 결과만 표시): " + e.getMessage());
    	}
    	return result;
    }

    /**
     * @메소드명: findSimilarHits
     * @작성자: KimSangMin
     * @생성일: 2026. 12. 29.
     * @설명: 검색어와 비슷한 상품의 일련번호와 유사도 조회
     *        - 저장된 검색 결과 → 저장된 검색어 벡터 → 새로 계산 순서로 찾는다.
     *        - 관리자홈에서 캐시를 끄면 항상 새로 계산한다.
     *        - 가격, 품절여부 등은 바뀔 수 있어 저장하지 않고 항상 DB에서 읽는다.
     */
    private List<Map<String, Object>> findSimilarHits(String itemNm) {
    	String searchText = qdrantService.buildItemSearchText(itemNm);
    	if (itemNm.length() > SIMILAR_CACHE_MAX_LENGTH || !mngPoliService.isSimilarCacheOn()) {
    		return qdrantService.searchItems(qdrantService.embedQuery(searchText), SIMILAR_SEARCH_TOP_K, null);
    	}

    	String queryKey = qdrantService.getQueryKey(searchText);
    	// 검색하는 동안 상품이 바뀌면 옛 버전으로 저장되도록 버전을 먼저 읽는다
    	String version = similarSearchCache.getVersion();
    	List<Map<String, Object>> hits = similarSearchCache.getHits(version, queryKey);
    	if (hits != null) {
    		return hits;
    	}

    	float[] vector = similarSearchCache.getVector(queryKey);
    	if (vector == null) {
    		vector = qdrantService.embedQuery(searchText);
    		similarSearchCache.saveVector(queryKey, vector);
    	}
    	hits = qdrantService.searchItems(vector, SIMILAR_SEARCH_TOP_K, null);
    	similarSearchCache.saveHits(version, queryKey, hits);
    	return hits;
    }

    /**
     * @메소드명: toDouble
     * @작성자: KimSangMin
     * @생성일: 2026. 12. 19.
     * @설명: 숫자 값을 double로 변환(없으면 0)
     */
    private double toDouble(Object value) {
    	return (value instanceof Number) ? ((Number) value).doubleValue() : 0.0;
    }

    /**
     * @메소드명: getItemImage
     * @작성자: KimSangMin
     * @생성일: 2025. 12. 6.
     * @설명: 상품 이미지 조회
     */
    public ItemImage getItemImage(String img) throws Exception {
    	//String imageName = sqlSession.selectOne("com.mpx.minipx.mapper.ItemMapper.getItemImage", itemSeq);

        if (img == null || img.isBlank()) {
            throw new IllegalStateException("이미지 경로 없음");
        }
        
        Path filePath = FileUtil.resolveInside(imageBasePath, img);

        Resource resource = new UrlResource(filePath.toUri());
        if (!resource.isReadable()) {
            throw new IllegalStateException("이미지 파일 읽기 불가: " + filePath);
        }

        MediaType mediaType = MediaTypeFactory.getMediaType(resource)
                .orElse(MediaType.APPLICATION_OCTET_STREAM);

        return new ItemImage(resource, mediaType, filePath.getFileName().toString());
    }    
}
