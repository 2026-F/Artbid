package com.artbid.auction.controller;

import com.artbid.auction.service.BidRateLimiter;
import com.artbid.auction.service.BidService;
import com.artbid.common.exception.BidAuthRequiredException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.List;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class BidController {

	private final BidService bidService;
	private final BidRateLimiter bidRateLimiter;

	@PostMapping("/auctions/{auctionId}/bids")
	public BidService.BidResult submitBid(@PathVariable Long auctionId, @Valid @RequestBody BidRequest request,
			Principal principal) {
		Long memberId = memberId(principal);
		bidRateLimiter.check(memberId); // 회원별 입찰 횟수 제한. 넘으면 429
		return bidService.submitBid(auctionId, memberId, request.price());
	}

	@DeleteMapping("/auctions/{auctionId}/bids")
	public BidService.BidResult cancelBid(@PathVariable Long auctionId, Principal principal) {
		Long memberId = memberId(principal);
		bidRateLimiter.check(memberId);
		return bidService.cancelBid(auctionId, memberId);
	}

	@GetMapping("/auctions/{auctionId}/bids")
	public List<BidService.BidResponse> getBids(@PathVariable Long auctionId){
		return bidService.getBids(auctionId);
	}

	@GetMapping("/bids/me")
	public ResponseEntity<BidService.MyBidPage> getMyBids(@RequestParam(defaultValue = "0") int page,
			@RequestParam(defaultValue = "20") int size, Principal principal) {
		Long memberId = memberId(principal);
		PageRequest pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100));
		if (pageable.getOffset() > Integer.MAX_VALUE) {
			throw new MyBidPageOffsetExceededException();
		}
		return ResponseEntity.ok().cacheControl(CacheControl.noStore())
				.body(bidService.getMyBids(memberId, pageable));
	}

	static final class MyBidPageOffsetExceededException extends RuntimeException {
	}

	// Authentication 연동 계약: Principal.name에는 검증된 Member ID를 사용한다 (PaymentController·StreamingController와 같은 방식).
	// 이전에는 요청 바디의 bidderId를 그대로 믿었는데, 그러면 로그인한 사람과 상관없이 바디에 적은 아무 회원 ID로
	// 입찰/취소가 가능해지는 문제가 있었다. 그래서 반드시 검증된 토큰에서만 회원 ID를 가져오도록 고쳤다.
	private Long memberId(Principal principal) {
		if (principal != null) {
			try {
				long id = Long.parseLong(principal.getName());
				if (id > 0) return id;
			} catch (NumberFormatException ignored) {
				// 아래에서 인증 필요 예외로 처리
			}
		}
		throw new BidAuthRequiredException();
	}

	public record BidRequest(@NotNull Long price) {
	}
}
