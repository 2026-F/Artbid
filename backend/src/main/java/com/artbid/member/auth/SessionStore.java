package com.artbid.member.auth;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

/**
 * 회원당 로그인 세션을 하나만 유지한다. (중복 로그인 차단)
 *
 * - 로그인할 때마다 새 세션 ID를 만들어 Redis에 덮어쓴다. 이전 기기의 토큰은 세션 ID가 달라져 거절된다.
 *   "나중 로그인 우선"이다. 반대로 하면 기기를 잃어버렸을 때 다시 로그인할 수 없다.
 * - Redis 장애 시에는 통과시킨다(fail-open). 중복 로그인 차단은 부가 기능이라 이것 때문에 서비스 전체가 멈추면 안 된다.
 * - app.auth.single-session.enabled=false면 확인하지 않는다. 계정을 여러 가상 사용자가 공유하는 부하 테스트용이다.
 */
@Slf4j
@Component
public class SessionStore {

    private static final String KEY_PREFIX = "auth:session:";

    /** 내 세션일 때만 지운다. 다른 기기의 새 로그인을 로그아웃이 지우면 안 되기 때문이다. */
    private static final DefaultRedisScript<Long> DELETE_IF_MATCH = new DefaultRedisScript<>(
            "if redis.call('GET', KEYS[1]) == ARGV[1] then return redis.call('DEL', KEYS[1]) else return 0 end",
            Long.class);

    private final StringRedisTemplate redisTemplate;
    private final boolean enabled;
    private final Duration ttl;

    public SessionStore(StringRedisTemplate redisTemplate,
                        @Value("${app.auth.single-session.enabled:true}") boolean enabled,
                        @Value("${app.jwt.validity-ms:3600000}") long validityMs) {
        this.redisTemplate = redisTemplate;
        this.enabled = enabled;
        this.ttl = Duration.ofMillis(validityMs); // 토큰이 만료되면 세션 기록도 필요 없다
    }

    /** 새 세션을 만들고 이전 세션을 덮어쓴다. 만든 세션 ID를 JWT에 넣는다. */
    public String startNewSession(Long memberId) {
        String sessionId = UUID.randomUUID().toString();
        if (!enabled) {
            return sessionId;
        }
        try {
            redisTemplate.opsForValue().set(KEY_PREFIX + memberId, sessionId, ttl);
        } catch (DataAccessException e) {
            // 저장에 실패해도 로그인은 시킨다. 이 경우 isCurrent()에서 Redis 값이 없으면 통과시킨다.
            log.error("[인증] 세션 저장 실패, 중복 로그인 차단 없이 진행: memberId={}", memberId, e);
        }
        return sessionId;
    }

    /**
     * 이 토큰의 세션이 지금 유효한 세션인지 확인한다.
     * - Redis에 값이 없으면 통과 (기능 도입 전 발급된 토큰, 저장 실패, 키 만료 등)
     * - 토큰에 세션 ID가 없으면 통과 (기능 도입 전 발급된 토큰. 만료되면 자연히 사라진다)
     * - Redis 장애면 통과
     */
    public boolean isCurrent(Long memberId, String sessionId) {
        if (!enabled || sessionId == null) {
            return true;
        }
        try {
            String current = redisTemplate.opsForValue().get(KEY_PREFIX + memberId);
            return current == null || current.equals(sessionId);
        } catch (DataAccessException e) {
            log.error("[인증] 세션 확인 실패, 통과시킴: memberId={}", memberId, e);
            return true;
        }
    }

    /** 로그아웃: 지금 세션이 내 세션일 때만 지운다. */
    public void endSession(Long memberId, String sessionId) {
        if (!enabled || sessionId == null) {
            return;
        }
        try {
            redisTemplate.execute(DELETE_IF_MATCH, List.of(KEY_PREFIX + memberId), sessionId);
        } catch (DataAccessException e) {
            log.error("[인증] 세션 삭제 실패: memberId={}", memberId, e);
        }
    }
}