package com.artbid.member.controller;

import com.artbid.member.auth.JwtAuthenticationFilter;
import com.artbid.member.auth.SessionStore;
import com.artbid.member.domain.Member;
import com.artbid.member.dto.LoginRequest;
import com.artbid.member.dto.LoginResponse;
import com.artbid.member.dto.MemberResponse;
import com.artbid.member.dto.SignUpRequest;
import com.artbid.member.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final SessionStore sessionStore;


    @PostMapping("/login")
    public LoginResponse login(@Valid @RequestBody LoginRequest request){
        return authService.login(request.email(), request.password());
    }

    @PostMapping("/signup")
    public ResponseEntity<MemberResponse> signUp(@Valid @RequestBody SignUpRequest request){
        Member member = authService.signUp(request.email(), request.password(), request.name(), request.nickname());
        return ResponseEntity.status(HttpStatus.CREATED).body(MemberResponse.from(member));
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(Principal principal, HttpServletRequest request) {
        // 로그인 상태로 부른 경우에만 세션을 정리한다. 비로그인 로그아웃은 그냥 204 (지금과 같은 동작).
        if (principal != null) {
            Object sessionId = request.getAttribute(JwtAuthenticationFilter.SESSION_ATTRIBUTE);
            sessionStore.endSession(Long.parseLong(principal.getName()),
                    sessionId instanceof String s ? s : null);
        }
        return ResponseEntity.noContent().build();
    }


}
