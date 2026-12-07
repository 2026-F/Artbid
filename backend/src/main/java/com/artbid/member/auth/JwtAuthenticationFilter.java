package com.artbid.member.auth;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.security.Principal;


// 헤더가 유효하면 회원 ID를 반환하도록 감싸줌
@Component
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final String HEADER = "Authorization";
    private static final String PREFIX = "Bearer ";

    // 토큰에서 뽑아낸 역할(MemberRole)을 request attribute로 꽂아둘 때 쓰는 키.
    // Principal.getName()은 계속 memberId만 반환해야 하는 기존 컨벤션(Payment/Streaming 컨트롤러 주석 참고)을
    // 깨지 않으려고, role은 별도 attribute로 넘긴다.
    public static final String ROLE_ATTRIBUTE = "memberRole";
    // 토큰의 세션 ID를 request attribute로 넘길 때 쓰는 키. 로그아웃에서 "내 세션일 때만" 지울 때 쓴다.
    public static final String SESSION_ATTRIBUTE = "sessionId";

    private final JwtTokenProvider jwtTokenProvider;
    private final SessionStore sessionStore;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String header = request.getHeader(HEADER);

        if (header != null && header.startsWith(PREFIX)) {
            String token = header.substring(PREFIX.length());
            // 요청당 한 번만 서명을 검증하고, 회원 ID와 역할을 같이 꺼낸다.
            // (예전에는 parseMemberId와 parseRole을 따로 불러서 검증을 두 번 했다)
            JwtTokenProvider.TokenClaims claims = jwtTokenProvider.parse(token);
            if (claims != null) {
                // 다른 기기에서 새로 로그인해 이 토큰의 세션이 끝났으면 바로 401.
                // 그냥 비로그인으로 넘기면 프론트가 "토큰 만료"와 "다른 기기 로그인"을 구분할 수 없다.
                // 단, 로그인·회원가입·로그아웃(/api/auth/**)은 확인하지 않는다.
                // 프론트는 저장된 토큰을 모든 요청에 붙이므로, 확인하면 옛 토큰을 가진 기기가 다시 로그인할 수 없다.
                // 로그아웃은 SessionStore.endSession이 "내 세션일 때만" 지우므로 옛 토큰으로 불러도 새 로그인을 지우지 않는다.
                if (!isAuthEndpoint(request) && !sessionStore.isCurrent(claims.memberId(), claims.sessionId())) {
                    writeSessionReplaced(response);
                    return;
                }
                if (claims.role() != null) {
                    request.setAttribute(ROLE_ATTRIBUTE, claims.role());
                }
                if (claims.sessionId() != null) {
                    request.setAttribute(SESSION_ATTRIBUTE, claims.sessionId());
                }
                filterChain.doFilter(new PrincipalRequestWrapper(request, claims.memberId()), response);
                return;
            }
        }
        filterChain.doFilter(request, response);
    }

    // 프론트가 code로 구분해서 "다른 기기에서 로그인되어 로그아웃됐어요"를 보여 주고 토큰을 지운다.
    private static void writeSessionReplaced(HttpServletResponse response) throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write(
                "{\"code\":\"SESSION_REPLACED\",\"message\":\"다른 기기에서 로그인되어 로그아웃됐어요. 다시 로그인해 주세요.\"}");
    }

    // 로그인·회원가입·로그아웃 요청인지. 이 요청들은 세션이 바뀐 옛 토큰이 붙어 와도 막지 않는다.
    private static boolean isAuthEndpoint(HttpServletRequest request) {
        return request.getRequestURI().startsWith("/api/auth/");
    }


    private static class PrincipalRequestWrapper extends HttpServletRequestWrapper {
        private final Principal principal;

        PrincipalRequestWrapper(HttpServletRequest request, Long memberId) {
            super(request);
            this.principal = () -> String.valueOf(memberId);
        }

        @Override
        public Principal getUserPrincipal() {
            return principal;
        }
    }
}