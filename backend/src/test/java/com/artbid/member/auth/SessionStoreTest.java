package com.artbid.member.auth;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 중복 로그인 차단(SessionStore) 규칙.
 * - 나중 로그인 우선: 새 로그인이 세션을 덮어쓰면 이전 세션은 현재 세션이 아니다.
 * - 세션 기록이 없거나, 토큰에 세션 ID가 없거나, Redis가 장애면 통과(fail-open)한다.
 * - 설정을 끄면 Redis를 전혀 쓰지 않는다.
 */
class SessionStoreTest {

    private static final long VALIDITY_MS = 3_600_000;

    private StringRedisTemplate redisTemplate;
    @SuppressWarnings("unchecked")
    private final ValueOperations<String, String> values = mock(ValueOperations.class);
    private SessionStore store;

    @BeforeEach
    void setup() {
        redisTemplate = mock(StringRedisTemplate.class);
        when(redisTemplate.opsForValue()).thenReturn(values);
        store = new SessionStore(redisTemplate, true, VALIDITY_MS);
    }

    @Test
    void 로그인하면_새_세션ID를_토큰_유효시간만큼_저장한다() {
        String sessionId = store.startNewSession(7L);

        assertThat(sessionId).isNotBlank();
        verify(values).set("auth:session:7", sessionId, Duration.ofMillis(VALIDITY_MS));
    }

    @Test
    void 저장된_세션과_같으면_현재_세션이다() {
        when(values.get("auth:session:7")).thenReturn("sid-new");

        assertThat(store.isCurrent(7L, "sid-new")).isTrue();
    }

    @Test
    void 다른_기기에서_새로_로그인해_세션이_바뀌면_이전_세션은_거절된다() {
        when(values.get("auth:session:7")).thenReturn("sid-new");

        assertThat(store.isCurrent(7L, "sid-old")).isFalse();
    }

    @Test
    void 세션_기록이_없거나_토큰에_세션ID가_없으면_통과한다() {
        when(values.get("auth:session:7")).thenReturn(null);

        assertThat(store.isCurrent(7L, "sid-any")).isTrue(); // 키 만료, 저장 실패 등
        assertThat(store.isCurrent(7L, null)).isTrue();      // 기능 도입 전에 발급된 토큰
    }

    @Test
    void Redis_장애면_로그인과_확인_모두_통과시킨다() {
        when(values.get(anyString())).thenThrow(new RedisConnectionFailureException("down"));
        org.mockito.Mockito.doThrow(new RedisConnectionFailureException("down"))
                .when(values).set(anyString(), anyString(), any(Duration.class));

        assertThat(store.startNewSession(7L)).isNotBlank();
        assertThat(store.isCurrent(7L, "sid-any")).isTrue();
    }

    @Test
    void 로그아웃은_내_세션일_때만_지우는_스크립트로_처리한다() {
        store.endSession(7L, "sid-mine");

        verify(redisTemplate).execute(any(RedisScript.class), eq(List.of("auth:session:7")), eq("sid-mine"));
    }

    @Test
    void 설정을_끄면_Redis를_쓰지_않고_항상_통과한다() {
        StringRedisTemplate unused = mock(StringRedisTemplate.class);
        SessionStore disabled = new SessionStore(unused, false, VALIDITY_MS);

        assertThat(disabled.startNewSession(7L)).isNotBlank();
        assertThat(disabled.isCurrent(7L, "sid-any")).isTrue();
        disabled.endSession(7L, "sid-any");

        verifyNoInteractions(unused);
    }
}
