package com.artbid.liveshow.service;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

@Slf4j
@Component
@RequiredArgsConstructor
class LiveShowPresenceMonitor {

	private final LiveShowService liveShowService;

	// IVS 응답을 기다리는 동안 경매 마감 등 공용 스케줄러의 작업을 막지 않는다.
	private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(
			Thread.ofPlatform().name("live-show-presence").daemon().factory());

	@Value("${app.live-show.presence-enabled:true}")
	private boolean enabled;

	@Value("${app.live-show.presence-interval-ms:15000}")
	private long intervalMs;

	@Value("${app.live-show.reconnect-grace-ms:120000}")
	private long graceMs;

	@PostConstruct
	void start() {
		if (enabled) {
			Duration reconnectGrace = Duration.ofMillis(graceMs);
			// 조회 지연은 허용하되, 세 주기 넘게 관측이 비면 재연결 유예를 새로 계산한다.
			Duration maxObservationGap = Duration.ofMillis(intervalMs).multipliedBy(3);
			worker.scheduleWithFixedDelay(() -> check(reconnectGrace, maxObservationGap),
					intervalMs, intervalMs, TimeUnit.MILLISECONDS);
		}
	}

	private void check(Duration reconnectGrace, Duration maxObservationGap) {
		try {
			liveShowService.checkPublisherPresence(reconnectGrace, maxObservationGap);
		} catch (RuntimeException e) {
			log.warn("[LiveShow] 진행자 연결 확인 작업 실패", e);
		}
	}

	@PreDestroy
	void stop() {
		worker.shutdownNow();
	}
}
