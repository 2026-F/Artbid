package com.artbid.liveshow.repository;

import com.artbid.liveshow.domain.OrphanedLiveShowStage;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

public interface OrphanedLiveShowStageRepository extends JpaRepository<OrphanedLiveShowStage, String> {

	List<OrphanedLiveShowStage> findTop50ByNextAttemptAtLessThanEqualOrderByNextAttemptAtAsc(Instant now);

	@Modifying
	@Transactional(propagation = Propagation.REQUIRES_NEW)
	@Query(value = """
			insert into orphaned_live_show_stage (stage_arn, next_attempt_at)
			values (:stageArn, :now) on conflict (stage_arn) do nothing
			""", nativeQuery = true)
	void enqueue(@Param("stageArn") String stageArn, @Param("now") Instant now);

	@Modifying
	@Transactional
	@Query("delete from OrphanedLiveShowStage s where s.stageArn = :stageArn")
	int discard(@Param("stageArn") String stageArn);

	@Modifying
	@Transactional
	@Query("""
			update OrphanedLiveShowStage s set s.nextAttemptAt = :next
			where s.stageArn = :stageArn and s.nextAttemptAt <= :now
			""")
	void defer(@Param("stageArn") String stageArn, @Param("now") Instant now, @Param("next") Instant next);
}
