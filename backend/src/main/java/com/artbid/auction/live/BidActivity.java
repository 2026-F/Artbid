package com.artbid.auction.live;

import java.time.LocalDateTime;

/**
 * 입찰 현황 SSE 이벤트(bid-activity)의 내용. 라이브 화면의 "실시간 입찰 현황"에 한 줄씩 보여 준다.
 * 다른 시청자에게 그대로 보이므로 회원 ID와 실명은 넣지 않고 닉네임만 넣는다.
 *
 * @param type     BID: 이긴 입찰(현재가 갱신), CANCELED: 입찰 취소(현재가가 되돌아감)
 * @param price    입찰가. 취소면 취소된 입찰의 가격
 * @param nickname 입찰자 닉네임. 닉네임이 없는 회원이면 "익명 입찰자"
 * @param at       입찰(또는 취소) 시각
 */
public record BidActivity(Long auctionId, Type type, Long price, String nickname, LocalDateTime at) {

	public enum Type {
		BID, CANCELED
	}
}
