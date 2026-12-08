package com.artbid.auction.live;

import java.time.LocalDateTime;

/**
 * 입찰 현황 SSE 이벤트(bid-activity)의 내용. 라이브 화면의 "실시간 입찰 현황"에 한 줄씩 보여 준다.
 * 다른 시청자에게 그대로 보이므로 회원 ID와 실명은 넣지 않고 닉네임만 넣는다.
 *
 * @param bidId    입찰 ID. 입찰 내역 조회(GET /api/auctions/{id}/bids)의 bidId와 같은 값이다.
 *                 화면이 SSE 연결 직후 내역을 조회하는 사이에 입찰이 들어오면 같은 입찰이 양쪽에 올 수 있어서,
 *                 이 값으로 중복을 걸러 낸다. 취소(CANCELED)면 취소된 입찰의 ID라 내역의 어느 줄인지 알 수 있다.
 *                 닉네임은 중복될 수 있고 취소 후 같은 가격으로 다시 입찰할 수도 있어서 닉네임+가격은 키로 쓸 수 없다.
 * @param type     BID: 이긴 입찰(현재가 갱신), CANCELED: 입찰 취소(현재가가 되돌아감)
 * @param price    입찰가. 취소면 취소된 입찰의 가격
 * @param nickname 입찰자 닉네임. 닉네임이 없는 회원이면 "익명 입찰자"
 * @param at       입찰(또는 취소) 시각
 * @param version  커밋 순서를 나타내는 번호. 같은 경매 안에서 나중에 커밋된 입찰·취소일수록 크다.
 *                 SSE는 커밋 순서대로 도착한다는 보장이 없다(예: 같은 입찰의 CANCELED가 BID보다 먼저 도착).
 *                 화면은 bidId별로 가장 큰 version의 이벤트만 반영하면 도착 순서와 상관없이 같은 결과가 된다.
 *                 같은 입찰은 BID → CANCELED 순서로만 바뀌므로, CANCELED는 그 입찰의 마지막 상태다.
 */
public record BidActivity(Long bidId, Long auctionId, Type type, Long price, String nickname, LocalDateTime at, long version) {

	public enum Type {
		BID, CANCELED
	}
}
