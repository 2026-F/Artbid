package com.artbid.auction.controller;

import com.artbid.auction.domain.Bid;
import com.artbid.auction.repository.BidRepository;
import com.artbid.member.auth.JwtTokenProvider;
import com.artbid.member.domain.MemberRole;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class MyBidPostgresTest {

	private static final String PATH = "/api/bids/me";
	private static final long MEMBER = 73101L;
	private static final long OTHER_MEMBER = 73102L;

	@Autowired
	private MockMvc mvc;
	@Autowired
	private BidRepository bids;
	@Autowired
	private JwtTokenProvider tokens;

	@Test
	void groupsByAuctionBeforePagingAndIncludesCanceledLatestBid() throws Exception {
		LocalDateTime time = LocalDateTime.of(2026, 1, 1, 12, 0);
		bids.save(new Bid(100L, MEMBER, 1000L, time.minusMinutes(1)));
		Bid canceled = new Bid(100L, MEMBER, 2000L, time);
		canceled.cancel(time.plusMinutes(1));
		bids.save(canceled);
		bids.save(new Bid(200L, MEMBER, 3000L, time));
		bids.save(new Bid(100L, OTHER_MEMBER, 4000L, time.plusMinutes(2)));

		mvc.perform(get(PATH).param("size", "1").header("Authorization", bearer(MEMBER)))
				.andExpect(status().isOk())
				.andExpect(header().string("Cache-Control", "no-store"))
				.andExpect(jsonPath("$.totalElements").value(2))
				.andExpect(jsonPath("$.totalPages").value(2))
				.andExpect(jsonPath("$.content[0].auctionId").value(200));

		mvc.perform(get(PATH).param("page", "1").param("size", "1").header("Authorization", bearer(MEMBER)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.content[0].auctionId").value(100))
				.andExpect(jsonPath("$.content[0].price").value(2000))
				.andExpect(jsonPath("$.content[0].canceled").value(true))
				.andExpect(jsonPath("$.content[0].bidderId").doesNotExist());

		mvc.perform(get(PATH).header("Authorization", bearer(OTHER_MEMBER)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].price").value(4000));

		mvc.perform(get(PATH).param("page", "2").param("size", "1").header("Authorization", bearer(MEMBER)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.content").isEmpty())
				.andExpect(jsonPath("$.totalElements").value(2));
	}

	@Test
	void distinguishesAnEmptyHistoryFromAnUnauthenticatedRequest() throws Exception {
		mvc.perform(get(PATH).header("Authorization", bearer(MEMBER)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.content").isEmpty())
				.andExpect(jsonPath("$.totalElements").value(0));

		mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
		mvc.perform(get(PATH).header("Authorization", "Bearer invalid")).andExpect(status().isUnauthorized());
	}

	private String bearer(long memberId) {
		return "Bearer " + tokens.generateToken(memberId, MemberRole.BIDDER);
	}
}
