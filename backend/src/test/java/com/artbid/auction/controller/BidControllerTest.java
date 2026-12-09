package com.artbid.auction.controller;

import com.artbid.auction.service.BidRateLimiter;
import com.artbid.auction.service.BidService;
import com.artbid.common.exception.BidRateLimitExceededException;
import com.artbid.common.exception.BidTemporarilyUnavailableException;
import com.artbid.common.exception.GlobalExceptionHandler;
import com.artbid.common.exception.InvalidBidException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.springframework.http.converter.StringHttpMessageConverter;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import java.nio.charset.StandardCharsets;
import java.security.Principal;

/**
 * BidController 단위 테스트.
 * 실제 DB/Spring 컨텍스트 없이 MockMvc standalone 모드로 띄우고,
 * BidService는 Mockito로 대체한다. GlobalExceptionHandler·BidExceptionHandler를 controllerAdvice로
 * 등록해서 서비스가 던지는 예외와 요청 검증 실패가 실제로 어떤 HTTP 상태코드로 변환되는지까지 검증한다.
 *
 * 로그인한 회원 ID는 더 이상 요청 바디(bidderId)가 아니라 Principal에서 온다
 * (BidController의 memberId(Principal) 참고). 그래서 테스트에서도 요청 바디 대신
 * .principal(...)로 "로그인한 사람이 누구인지"를 지정한다.
 */
class BidControllerTest {

	@Mock
	private BidService bidService;

	@Mock
	private BidRateLimiter bidRateLimiter;

	private MockMvc mockMvc;
	private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

	// MockMvc 요청에 붙일 "로그인한 회원 ID = 10" 짜리 Principal. 실제로는 JwtAuthenticationFilter가 만들어준다.
	private static final Principal LOGGED_IN_AS_10 = () -> "10";

	@BeforeEach
	void setUp() {
		MockitoAnnotations.openMocks(this);
		BidController controller = new BidController(bidService, bidRateLimiter);
		mockMvc = MockMvcBuilders.standaloneSetup(controller)
				.setControllerAdvice(new GlobalExceptionHandler(), new BidExceptionHandler())
				.setMessageConverters(
						new StringHttpMessageConverter(StandardCharsets.UTF_8),
						new MappingJackson2HttpMessageConverter(objectMapper)
				)
				.build();
	}

	@Test
	void 입찰_제출_성공시_200과_갱신된_현재가를_반환한다() throws Exception {
		LocalDateTime endAt = LocalDateTime.now().plusMinutes(10);
		when(bidService.submitBid(anyLong(), eq(10L), anyLong()))
				.thenReturn(new BidService.BidResult(15_000L, endAt, false));

		String requestBody = objectMapper.writeValueAsString(new BidController.BidRequest(15_000L));

		mockMvc.perform(post("/api/auctions/{auctionId}/bids", 1L)
						.principal(LOGGED_IN_AS_10)
						.contentType(MediaType.APPLICATION_JSON)
						.content(requestBody))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.currentPrice").value(15_000))
				.andExpect(jsonPath("$.extended").value(false));
	}

	@Test
	void 로그인하지_않고_입찰하면_401을_반환한다() throws Exception {
		String requestBody = objectMapper.writeValueAsString(new BidController.BidRequest(15_000L));

		mockMvc.perform(post("/api/auctions/{auctionId}/bids", 1L)
						// principal을 일부러 안 넣음 -> 비로그인 상태
						.contentType(MediaType.APPLICATION_JSON)
						.content(requestBody))
				.andExpect(status().isUnauthorized());
	}

	@Test
	void 입찰가가_비어있으면_400을_반환한다() throws Exception {
		String requestBody = "{}"; // price 필드 자체가 없음

		mockMvc.perform(post("/api/auctions/{auctionId}/bids", 1L)
						.principal(LOGGED_IN_AS_10)
						.contentType(MediaType.APPLICATION_JSON)
						.content(requestBody))
				.andExpect(status().isBadRequest());
	}

	@Test
	void 입찰_제출시_서비스가_InvalidBidException을_던지면_409를_반환한다() throws Exception {
		when(bidService.submitBid(anyLong(), eq(10L), anyLong()))
				.thenThrow(new InvalidBidException("입찰가가 너무 낮습니다."));

		String requestBody = objectMapper.writeValueAsString(new BidController.BidRequest(1_000L));

		mockMvc.perform(post("/api/auctions/{auctionId}/bids", 1L)
						.principal(LOGGED_IN_AS_10)
						.contentType(MediaType.APPLICATION_JSON)
						.content(requestBody))
				.andExpect(status().isConflict())
				.andExpect(content().string("입찰가가 너무 낮습니다."));
	}

	@Test
	void 입찰_취소_성공시_200과_되돌아간_현재가를_반환한다() throws Exception {
		LocalDateTime endAt = LocalDateTime.now().plusMinutes(10);
		when(bidService.cancelBid(anyLong(), eq(10L)))
				.thenReturn(new BidService.BidResult(12_000L, endAt, false));

		mockMvc.perform(delete("/api/auctions/{auctionId}/bids", 1L)
						.principal(LOGGED_IN_AS_10))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.currentPrice").value(12_000));
	}

	@Test
	void 로그인하지_않고_입찰을_취소하면_401을_반환한다() throws Exception {
		mockMvc.perform(delete("/api/auctions/{auctionId}/bids", 1L))
				.andExpect(status().isUnauthorized());
	}

	@Test
	void 취소할_입찰이_없으면_404를_반환한다() throws Exception {
		when(bidService.cancelBid(anyLong(), eq(10L)))
				.thenThrow(new IllegalArgumentException("취소할 입찰이 없습니다."));

		mockMvc.perform(delete("/api/auctions/{auctionId}/bids", 1L)
						.principal(LOGGED_IN_AS_10))
				.andExpect(status().isNotFound())
				.andExpect(content().string("취소할 입찰이 없습니다."));
	}

	@Test
	void 이미_다른_입찰에_덮어써진_입찰을_취소하려하면_409를_반환한다() throws Exception {
		when(bidService.cancelBid(anyLong(), eq(10L)))
				.thenThrow(new InvalidBidException("이미 다른 입찰에 덮어써진 입찰은 취소할 수 없습니다."));

		mockMvc.perform(delete("/api/auctions/{auctionId}/bids", 1L)
						.principal(LOGGED_IN_AS_10))
				.andExpect(status().isConflict())
				.andExpect(content().string("이미 다른 입찰에 덮어써진 입찰은 취소할 수 없습니다."));
	}

	@Test
	void 락_획득에_실패하면_503을_반환한다() throws Exception {
		when(bidService.cancelBid(anyLong(), eq(10L)))
				.thenThrow(new BidTemporarilyUnavailableException());

		mockMvc.perform(delete("/api/auctions/{auctionId}/bids", 1L)
						.principal(LOGGED_IN_AS_10))
				.andExpect(status().isServiceUnavailable());
	}

	@Test
	void 입찰_내역_조회시_취소여부를_포함한_목록을_반환한다() throws Exception {
		LocalDateTime now = LocalDateTime.now();
		List<BidService.BidResponse> history = List.of(
				new BidService.BidResponse(2L, 10L, 15_000L, now, false, null, "그림좋아"),
				new BidService.BidResponse(1L, 20L, 12_000L, now.minusMinutes(1), true, now, "익명 입찰자")
		);
		when(bidService.getBids(anyLong())).thenReturn(history);

		mockMvc.perform(get("/api/auctions/{auctionId}/bids", 1L))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[0].bidId").value(2))
				.andExpect(jsonPath("$[0].canceled").value(false))
				.andExpect(jsonPath("$[1].bidId").value(1))
				.andExpect(jsonPath("$[1].canceled").value(true))
				// 입찰 현황 화면이 실명 대신 쓰는 닉네임
				.andExpect(jsonPath("$[0].nickname").value("그림좋아"))
				.andExpect(jsonPath("$[1].nickname").value("익명 입찰자"));
	}

	@Test
	void 내_입찰_조회에서_JPA_최대_조회_위치를_넘으면_400을_반환한다() throws Exception {
		int page = Integer.MAX_VALUE / 2 + 1;

		mockMvc.perform(get("/api/bids/me")
						.principal(LOGGED_IN_AS_10)
						.param("page", Integer.toString(page))
						.param("size", "2"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
		verifyNoInteractions(bidService);
	}

	@Test
	void 내_입찰_조회에서_JPA_최대_조회_위치까지는_빈_페이지와_전체_건수를_반환한다() throws Exception {
		int page = Integer.MAX_VALUE;
		when(bidService.getMyBids(10L, PageRequest.of(page, 1)))
				.thenReturn(new BidService.MyBidPage(List.of(), page, 1, 2, 2));

		mockMvc.perform(get("/api/bids/me")
						.principal(LOGGED_IN_AS_10)
						.param("page", Integer.toString(page))
						.param("size", "1"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.content").isEmpty())
				.andExpect(jsonPath("$.totalElements").value(2));
	}

	@Test
	void 입찰_횟수_제한을_넘으면_429와_Retry_After를_반환하고_입찰하지_않는다() throws Exception {
		doThrow(new BidRateLimitExceededException(Duration.ofMillis(1_200))).when(bidRateLimiter).check(10L);

		String requestBody = objectMapper.writeValueAsString(new BidController.BidRequest(15_000L));

		mockMvc.perform(post("/api/auctions/{auctionId}/bids", 1L)
						.principal(LOGGED_IN_AS_10)
						.contentType(MediaType.APPLICATION_JSON)
						.content(requestBody))
				.andExpect(status().isTooManyRequests())
				.andExpect(header().string("Retry-After", "2"))
				.andExpect(jsonPath("$.code").value("BID_RATE_LIMITED"));

		verifyNoInteractions(bidService);
	}

	@Test
	void 비로그인_입찰은_횟수_제한보다_먼저_401로_거절한다() throws Exception {
		String requestBody = objectMapper.writeValueAsString(new BidController.BidRequest(15_000L));

		mockMvc.perform(post("/api/auctions/{auctionId}/bids", 1L)
						.contentType(MediaType.APPLICATION_JSON)
						.content(requestBody))
				.andExpect(status().isUnauthorized());

		verifyNoInteractions(bidRateLimiter);
	}
}
