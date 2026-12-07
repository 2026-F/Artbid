package com.artbid.liveshow.service;

import com.artbid.infra.streaming.IvsStageClient;
import com.artbid.liveshow.domain.LiveShow;
import com.artbid.liveshow.domain.LiveShowStatus;
import com.artbid.liveshow.repository.LiveShowRepository;
import com.artbid.liveshow.repository.OrphanedLiveShowStageRepository;
import com.artbid.member.auth.JwtTokenProvider;
import com.artbid.member.domain.Member;
import com.artbid.member.domain.MemberRole;
import com.artbid.member.repository.MemberRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

@SpringBootTest(properties = "app.live-show.stage-sweep-interval-ms=3600000")
@AutoConfigureMockMvc
class LiveShowStartPostgresTest {

	@Autowired private MockMvc mvc;
	@Autowired private LiveShowRepository shows;
	@Autowired private OrphanedLiveShowStageRepository orphanedStages;
	@Autowired private LiveShowService liveShowService;
	@Autowired private MemberRepository members;
	@Autowired private JwtTokenProvider tokens;
	@MockBean private IvsStageClient ivs;

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void 동시_시작은_한_건만_성공하고_패한_스테이지는_정리한다(boolean failFirstDelete) throws Exception {
		Long hostId = members.save(Member.signUp(UUID.randomUUID() + "@example.test",
				"test-password-hash", "동시 방송 테스트 회원", MemberRole.CONSIGNOR)).getId();
		LocalDateTime now = LocalDateTime.now();
		Long firstId = shows.save(LiveShow.create(hostId, "첫 방송", null, now, now)).getId();
		Long secondId = shows.save(LiveShow.create(hostId, "두 번째 방송", null, now, now)).getId();
		String token = "Bearer " + tokens.generateToken(hostId, MemberRole.CONSIGNOR);
		CyclicBarrier beforeDatabaseLock = new CyclicBarrier(2);
		when(ivs.createShowStage(anyLong())).thenAnswer(call -> {
			beforeDatabaseLock.await(10, TimeUnit.SECONDS);
			return arn(call.getArgument(0));
		});
		if (failFirstDelete) {
			AtomicBoolean firstDelete = new AtomicBoolean(true);
			doAnswer(call -> {
				if (firstDelete.getAndSet(false)) {
					throw new IllegalStateException("IVS delete unavailable");
				}
				return null;
			}).when(ivs).deleteStageIfExists(anyString());
		}

		try {
			List<Integer> statuses;
			try (var executor = Executors.newFixedThreadPool(2)) {
				var first = executor.submit(() -> start(firstId, token));
				var second = executor.submit(() -> start(secondId, token));
				MvcResult firstResult = first.get(20, TimeUnit.SECONDS);
				MvcResult secondResult = second.get(20, TimeUnit.SECONDS);
				statuses = List.of(firstResult.getResponse().getStatus(), secondResult.getResponse().getStatus());
				MvcResult rejected = statuses.getFirst() == 409 ? firstResult : secondResult;
				assertThat(rejected.getResponse().getContentAsString()).contains("LIVE_SHOW_CONFLICT");
			}
			assertThat(statuses).containsExactlyInAnyOrder(200, 409);

			Long winnerId = statuses.getFirst() == 200 ? firstId : secondId;
			Long loserId = statuses.getFirst() == 200 ? secondId : firstId;
			LiveShow winner = shows.findById(winnerId).orElseThrow();
			LiveShow loser = shows.findById(loserId).orElseThrow();
			assertThat(winner.getStatus()).isEqualTo(LiveShowStatus.LIVE);
			assertThat(winner.getStageArn()).isEqualTo(arn(winnerId));
			assertThat(loser.getStatus()).isEqualTo(LiveShowStatus.SCHEDULED);
			assertThat(loser.getStageArn()).isNull();
			verify(ivs).createShowStage(firstId);
			verify(ivs).createShowStage(secondId);
			verify(ivs).deleteStageIfExists(arn(loserId));

			if (failFirstDelete) {
				assertThat(orphanedStages.existsById(arn(loserId))).isTrue();
				// 재등록하더라도 같은 스테이지는 한 번만 대기열에 남는다.
				orphanedStages.enqueue(arn(loserId), Instant.now());
				assertThat(liveShowService.cleanUpOrphanedStages()).isEqualTo(1);
				verify(ivs, times(2)).deleteStageIfExists(arn(loserId));
			}
			assertThat(orphanedStages.existsById(arn(loserId))).isFalse();
			verify(ivs, never()).deleteStageIfExists(arn(winnerId));
		} finally {
			orphanedStages.deleteAllById(List.of(arn(firstId), arn(secondId)));
			shows.deleteAllById(List.of(firstId, secondId));
			members.deleteById(hostId);
		}
	}

	@Test
	void 정리_재시도에_실패해도_다른_스테이지를_계속_처리한다() {
		String failing = "arn:test:failing:" + UUID.randomUUID();
		String available = "arn:test:available:" + UUID.randomUUID();
		Instant now = Instant.now();
		orphanedStages.enqueue(failing, now.minusSeconds(1));
		orphanedStages.enqueue(available, now);
		doThrow(new IllegalStateException("IVS delete unavailable")).when(ivs).deleteStageIfExists(failing);

		try {
			assertThat(liveShowService.cleanUpOrphanedStages()).isEqualTo(1);
			assertThat(orphanedStages.findById(failing).orElseThrow().getNextAttemptAt()).isAfter(now);
			assertThat(orphanedStages.existsById(available)).isFalse();
			assertThat(liveShowService.cleanUpOrphanedStages()).isZero();
			verify(ivs).deleteStageIfExists(failing);
			verify(ivs).deleteStageIfExists(available);
		} finally {
			orphanedStages.deleteAllById(List.of(failing, available));
		}
	}

	private MvcResult start(Long showId, String token) throws Exception {
		return mvc.perform(post("/api/live-shows/{id}/start", showId).header("Authorization", token)).andReturn();
	}

	private static String arn(Long showId) {
		return "arn:test:live-show:" + showId;
	}
}
