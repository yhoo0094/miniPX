package com.mpx.minipx.service.admin;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

import com.mpx.minipx.controller.common.BaseController;
import com.mpx.minipx.entity.TbUser;
import com.mpx.minipx.framework.util.Constant;
import com.mpx.minipx.repository.RedisPermissionRepository;
import com.mpx.minipx.repository.TbUserRepository;
import com.mpx.minipx.service.common.AuthService;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class MngUserService {
	
	protected static final Log log = LogFactory.getLog(BaseController.class);
	
    @Autowired
    private SqlSessionTemplate sqlSession;      
    
    @Autowired
    private BCryptPasswordEncoder passwordEncoder;      
    
    @Autowired
    private TbUserRepository tbUserRepository;
    
    @Autowired
    private AuthService authService;
    
    @Autowired
    private RedisPermissionRepository redisPermissionRepository;
    
    @Value("${app.reset-password}")
    private String resetPassword;  // 초기화 비밀번호      

    /**
     * @메소드명: getMngUserList
     * @작성자: KimSangMin
     * @생성일: 2025. 12. 26.
     * @설명: 사용자 목록 조회
     */
    public Map<String, Object> getMngUserList(Map<String, Object> inData) {
    	Map<String, Object> result = new HashMap<String, Object>(); 
    	List<Map<String, Object>> list = sqlSession.selectList("com.mpx.minipx.mapper.MngUserMapper.getMngUserList", inData);
    	result.put(Constant.OUT_DATA, list);
    	result.put(Constant.RESULT, Constant.RESULT_SUCCESS);
    	return result;
    }
    
    /**
     * @메소드명: getRoleList
     * @작성자: KimSangMin
     * @생성일: 2026. 12. 29.
     * @설명: 권한그룹 목록 조회
     */
    public Map<String, Object> getRoleList() {
    	Map<String, Object> result = new HashMap<String, Object>(); 
    	List<Map<String, Object>> list = sqlSession.selectList("com.mpx.minipx.mapper.MngUserMapper.getRoleList");
    	result.put(Constant.OUT_DATA, list);
    	result.put(Constant.RESULT, Constant.RESULT_SUCCESS);
    	return result;
    }
    
    /**
     * @메소드명: insertUser
     * @작성자: KimSangMin
     * @생성일: 2025. 12. 26.
     * @설명: 사용자 생성
     */    
    public Map<String, Object> insertUser(Map<String, Object> inData) {
        Map<String, Object> result = new HashMap<>();
        
        //기본 비밀번호 인코딩
        String userPw = passwordEncoder.encode(resetPassword);
        inData.put("userPw", userPw);
        int affected = sqlSession.insert("com.mpx.minipx.mapper.MngUserMapper.insertUser", inData);
		
        result.put(Constant.OUT_DATA, affected);
        result.put(Constant.RESULT, Constant.RESULT_SUCCESS);
        return result;
    }      
    
    /**
     * @메소드명: updateUser
     * @작성자: KimSangMin
     * @생성일: 2025. 12. 26.
     * @설명: 사용자 수정
     */    
    @Transactional
    public Map<String, Object> updateUser(Map<String, Object> inData) {
        Map<String, Object> result = new HashMap<>();

        //중복 아이디 숫자 검증
        Map<String, Object> map = sqlSession.selectOne("com.mpx.minipx.mapper.MngUserMapper.countUserId", inData);
        Number cntNum = (Number) map.get("cnt");
        int cnt = (cntNum == null) ? 0 : cntNum.intValue();

        if (cnt > 0) {
            result.put(Constant.RESULT, Constant.RESULT_FAILURE);
            result.put(Constant.OUT_RESULT_MSG, "중복된 아이디가 존재합니다.");
            return result;
        }
        
        TbUser before = tbUserRepository.findByUserSeq(((Number) inData.get("userSeq")).longValue());
        
        // 권한은 값이 넘어왔을 때만 바꾼다
        Object roleSeq = inData.get("roleSeq");
        boolean roleChanged = roleSeq != null && !String.valueOf(roleSeq).equals(String.valueOf(before.getRoleSeq()));
        String roleError = roleChanged ? checkRoleChange(before, String.valueOf(roleSeq), inData.get("loginUserSeq")) : null;
        if (roleError != null) {
            result.put(Constant.RESULT, Constant.RESULT_FAILURE);
            result.put(Constant.OUT_RESULT_MSG, roleError);
            return result;
        }
        
        int affected = sqlSession.update("com.mpx.minipx.mapper.MngUserMapper.updateUser", inData);
        
        // 사용 중지하거나 아이디 또는 권한을 바꾸면 기존 로그인을 모두 해제하고 저장된 메뉴 권한을 지운다
        if (affected > 0 && ("N".equals(inData.get("useYn")) || !before.getUserId().equals(inData.get("userId")) || roleChanged)) {
            authService.removeOtherLogins(before.getUserId(), null);
            redisPermissionRepository.deleteAllPermissions(before.getUserId());
        }
		
        result.put(Constant.OUT_DATA, affected);
        result.put(Constant.RESULT, Constant.RESULT_SUCCESS);
        return result;
    }       
    
    /**
     * @메소드명: checkRoleChange
     * @작성자: KimSangMin
     * @생성일: 2026. 12. 29.
     * @설명: 권한을 바꿀 수 있는지 확인. 바꿀 수 없으면 안내 문구를, 바꿀 수 있으면 null을 반환한다
     */
    private String checkRoleChange(TbUser before, String roleSeq, Object loginUserSeq) {
        // 관리자가 실수로 자신의 권한을 없애면 되돌릴 수 없다
        if (String.valueOf(before.getUserSeq()).equals(String.valueOf(loginUserSeq))) {
            return "본인의 권한은 변경할 수 없습니다.";
        }
        List<Map<String, Object>> roleList = sqlSession.selectList("com.mpx.minipx.mapper.MngUserMapper.getRoleList");
        if (roleList.stream().noneMatch(role -> roleSeq.equals(String.valueOf(role.get("codeDetail"))))) {
            return "존재하지 않는 권한입니다.";
        }
        // 게스트는 비밀번호를 바꿀 수 없으므로 초기 비밀번호인 채로 공개되지 않게 막는다
        if (String.valueOf(Constant.ROLE_GUEST).equals(roleSeq) && !"N".equals(before.getPwInitYn())) {
            return "초기 비밀번호를 사용 중인 계정입니다. 해당 계정으로 로그인해 비밀번호를 변경한 뒤 게스트로 지정해주세요.";
        }
        return null;
    }
}
