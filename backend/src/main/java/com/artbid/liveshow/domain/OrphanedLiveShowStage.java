package com.artbid.liveshow.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;

/** 시작 실패로 방송에 연결되지 않은 IVS 스테이지의 삭제 요청. */
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "orphaned_live_show_stage",
		indexes = @Index(name = "idx_orphaned_show_stage_retry", columnList = "next_attempt_at"))
public class OrphanedLiveShowStage {

	@Id
	private String stageArn;

	private Instant nextAttemptAt;
}
