"""'비슷한 상품' 검색 부하 측정.

환경 변수
  LOADTEST_TOKEN : 시험용 백엔드의 accessToken
  LOADTEST_MODE  : repeat(정해진 검색어 30개를 반복) 또는 unique(매번 처음 나오는 검색어)
"""
import itertools
import os
import random
import uuid

from locust import FastHttpUser, constant, task

WORDS = """라면 과자 초콜릿 커피 생수 콜라 우유 빵 사탕 젤리 치약 칫솔 비누 샴푸 로션
양말 속옷 수건 휴지 세제 참치 햄 김 견과류 주스 이온음료 아이스크림 면도기 선크림 건전지""".split()
UNIQUE = os.environ.get("LOADTEST_MODE") == "unique"
RUN_ID = uuid.uuid4().hex[:8]
sequence = itertools.count()
picker = random.Random(20261229)


class SearchUser(FastHttpUser):
    wait_time = constant(0.5)

    @task
    def similar(self):
        word = f"{RUN_ID} {next(sequence)}" if UNIQUE else picker.choice(WORDS)
        with self.client.post(
            "/api/item/getSimilarItemList",
            json={"itemNm": word, "itemTypeCode": "", "itemDtlTypeCode": "", "itemSortCode": "01"},
            headers={
                "Cookie": "accessToken=" + os.environ["LOADTEST_TOKEN"],
                "X-Forwarded-For": "loadtest",  # 요청 로그(tb_log_req)에서 측정 요청을 구분하는 표식
            },
            name="비슷한 상품",
            catch_response=True,
        ) as response:
            # 서버는 임베딩이 실패해도 빈 목록으로 성공 처리하므로 빈 목록도 오류로 센다
            if response.status_code != 200 or not response.json().get("OUT_DATA"):
                response.failure(f"HTTP {response.status_code} 또는 빈 목록")
