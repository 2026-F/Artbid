package com.artbid.liveshow.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 시작과 종료 처리 중 삭제하지 못한 IVS 스테이지를 주기적으로 정리한다.
 * 스케줄링은 DisconnectedStreamSweeper의 @EnableScheduling으로 켜져 있다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class LiveShowStageSweeper {

	private final LiveShowService liveShowService;

	@Scheduled(fixedDelayString = "${app.live-show.stage-sweep-interval-ms:300000}",
			initialDelayString = "${app.live-show.stage-sweep-interval-ms:300000}")
	public void sweep() {
		int cleaned = liveShowService.cleanUpEndedStages() + liveShowService.cleanUpOrphanedStages();
		if (cleaned > 0) {
			log.info("[LiveShow] 남은 IVS 스테이지 {}개 정리", cleaned);
		}
	}
}
