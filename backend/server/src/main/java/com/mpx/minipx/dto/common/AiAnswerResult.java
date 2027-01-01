package com.mpx.minipx.dto.common;

//lombok 사용 예시
import lombok.Data;

@Data
public class AiAnswerResult {
	long sessionId;
	long turnId;
	int turnNo;
	String answer;
	String answerModel;		//답변한 곳(api:외부 API, mac:Mac mini)
	boolean modelSwitched;	//Mac mini가 답하지 못해 외부 API로 바꿨는지 여부
}

