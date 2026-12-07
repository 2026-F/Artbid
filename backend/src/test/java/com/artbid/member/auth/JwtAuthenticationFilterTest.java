package com.artbid.member.auth;

import com.artbid.member.domain.MemberRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import jakarta.servlet.http.HttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class JwtAuthenticationFilterTest {

    private final JwtTokenProvider provider = mock(JwtTokenProvider.class);
    // 기존 테스트는 세션 확인을 통과시킨다. mock의 기본값(false)이면 모든 요청이 401이 되므로 true로 둔다.
    private final SessionStore sessionStore = mock(SessionStore.class);
    private final JwtAuthenticationFilter filter = new JwtAuthenticationFilter(provider, sessionStore);

    @BeforeEach
    void allowSessionsByDefault() {
        when(sessionStore.isCurrent(anyLong(), any())).thenReturn(true);
    }

    @Test
    void 유효한_토큰이면_요청당_한_번만_해석해서_회원ID와_역할을_넘긴다() throws Exception {
        when(provider.parse("good-token")).thenReturn(new JwtTokenProvider.TokenClaims(7L, MemberRole.ADMIN));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer good-token");
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, new MockHttpServletResponse(), chain);

        HttpServletRequest passed = (HttpServletRequest) chain.getRequest();
        assertThat(passed.getUserPrincipal().getName()).isEqualTo("7");
        assertThat(passed.getAttribute(JwtAuthenticationFilter.ROLE_ATTRIBUTE)).isEqualTo(MemberRole.ADMIN);
        // 서명 검증은 요청 하나에 한 번만 (예전에는 parseMemberId, parseRole로 두 번 했다)
        verify(provider, times(1)).parse("good-token");
        verify(provider, never()).parseMemberId(anyString());
        verify(provider, never()).parseRole(anyString());
    }

    @Test
    void 역할이_없는_토큰이면_회원ID만_넘기고_역할_속성은_넣지_않는다() throws Exception {
        when(provider.parse("legacy-token")).thenReturn(new JwtTokenProvider.TokenClaims(5L, null));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer legacy-token");
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, new MockHttpServletResponse(), chain);

        HttpServletRequest passed = (HttpServletRequest) chain.getRequest();
        assertThat(passed.getUserPrincipal().getName()).isEqualTo("5");
        assertThat(passed.getAttribute(JwtAuthenticationFilter.ROLE_ATTRIBUTE)).isNull();
    }

    @Test
    void 유효하지_않은_토큰이면_로그인하지_않은_요청으로_그대로_넘긴다() throws Exception {
        when(provider.parse("bad-token")).thenReturn(null);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer bad-token");
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, new MockHttpServletResponse(), chain);

        assertThat(chain.getRequest()).isSameAs(request);
        assertThat(((HttpServletRequest) chain.getRequest()).getUserPrincipal()).isNull();
    }

    @Test
    void Authorization_헤더가_없으면_토큰을_해석하지_않는다() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, new MockHttpServletResponse(), chain);

        assertThat(chain.getRequest()).isSameAs(request);
        verify(provider, never()).parse(anyString());
    }

    @Test
    void 다른_기기에서_새로_로그인해_세션이_바뀌었으면_401_SESSION_REPLACED로_막는다() throws Exception {
        when(provider.parse("old-token")).thenReturn(new JwtTokenProvider.TokenClaims(7L, MemberRole.BIDDER, "old-sid"));
        when(sessionStore.isCurrent(7L, "old-sid")).thenReturn(false);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer old-token");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        // 컨트롤러까지 가지 않고 필터에서 바로 끝난다
        assertThat(chain.getRequest()).isNull();
        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentAsString()).contains("SESSION_REPLACED");
    }

    @Test
    void 현재_세션이면_세션ID를_요청_속성으로_넘긴다() throws Exception {
        when(provider.parse("good-token")).thenReturn(new JwtTokenProvider.TokenClaims(7L, MemberRole.BIDDER, "sid-1"));
        when(sessionStore.isCurrent(7L, "sid-1")).thenReturn(true);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer good-token");
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, new MockHttpServletResponse(), chain);

        HttpServletRequest passed = (HttpServletRequest) chain.getRequest();
        assertThat(passed.getUserPrincipal().getName()).isEqualTo("7");
        assertThat(passed.getAttribute(JwtAuthenticationFilter.SESSION_ATTRIBUTE)).isEqualTo("sid-1");
    }

    @Test
    void 세션이_바뀐_토큰이_붙어_있어도_로그인_요청은_막지_않는다() throws Exception {
        // 프론트는 저장된 토큰을 모든 요청에 붙인다. 다른 기기 로그인으로 세션이 바뀐 기기가 다시 로그인하는 상황
        when(provider.parse("old-token")).thenReturn(new JwtTokenProvider.TokenClaims(7L, MemberRole.BIDDER, "old-sid"));
        when(sessionStore.isCurrent(7L, "old-sid")).thenReturn(false);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/auth/login");
        request.addHeader("Authorization", "Bearer old-token");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        // 401로 끝나지 않고 컨트롤러(로그인)까지 넘어간다
        assertThat(chain.getRequest()).isNotNull();
        assertThat(response.getStatus()).isEqualTo(200);
        verify(sessionStore, never()).isCurrent(anyLong(), any());
    }

    @Test
    void 세션이_바뀐_토큰으로_인증_API가_아닌_요청을_보내면_여전히_401이다() throws Exception {
        // 인증 API만 예외다. 같은 옛 토큰으로 입찰 같은 일반 API를 부르면 막힌다.
        when(provider.parse("old-token")).thenReturn(new JwtTokenProvider.TokenClaims(7L, MemberRole.BIDDER, "old-sid"));
        when(sessionStore.isCurrent(7L, "old-sid")).thenReturn(false);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/auctions/1/bids");
        request.addHeader("Authorization", "Bearer old-token");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(chain.getRequest()).isNull();
        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentAsString()).contains("SESSION_REPLACED");
    }
}
