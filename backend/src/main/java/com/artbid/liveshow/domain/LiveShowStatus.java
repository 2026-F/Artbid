package com.artbid.liveshow.domain;

/** 라이브 편성 상태. 끝난(ENDED) 라이브는 다시 시작하지 않는다. 시작 전에 취소한 라이브도 ENDED이고 canceledAt으로 구분한다. */
public enum LiveShowStatus {
	SCHEDULED, LIVE, ENDED
}
