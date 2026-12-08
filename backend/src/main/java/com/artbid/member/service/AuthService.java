package com.artbid.member.service;

import com.artbid.member.auth.JwtTokenProvider;
import com.artbid.member.auth.SessionStore;
import com.artbid.member.domain.Member;
import com.artbid.member.domain.MemberRole;
import com.artbid.member.dto.LoginResponse;
import com.artbid.member.dto.MemberResponse;
import com.artbid.member.repository.MemberRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class AuthService {
    private final MemberRepository memberRepository;
    private final JwtTokenProvider jwtTokenProvider;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();
    private final SessionStore sessionStore;
    // 닉네임을 비워 두고 가입하면 랜덤 닉네임을 만든다
    private final RandomNicknameGenerator nicknameGenerator;

    @Transactional
    public Member signUp(String email, String password, String name, String nickname) {
        if (memberRepository.existsByEmail(email)) {
            throw new IllegalArgumentException("이미 가입된 이메일입니다: " + email);
        }
        Member member = Member.signUp(email, passwordEncoder.encode(password), name, MemberRole.BIDDER);
        // 닉네임은 채팅과 입찰 현황에서 실명 대신 보인다.
        // 비워 두면 랜덤으로 만들어, 가입 직후부터 따로 설정하지 않아도 채팅할 수 있게 한다.
        // updateNickname이 앞뒤 공백을 지워서 저장한다.
        boolean hasNickname = nickname != null && !nickname.isBlank();
        member.updateNickname(hasNickname ? nickname : nicknameGenerator.generate());
        return memberRepository.save(member);
    }

    @Transactional
    public LoginResponse login(String email, String password){
        Member member = memberRepository.findByEmail(email)
                .orElseThrow(() -> new IllegalArgumentException("이메일 또는 비밀번호가 올바르지 않습니다. "));

        if (!passwordEncoder.matches(password, member.getPassword())) {
            throw new IllegalArgumentException("이메일 또는 비밀번호가 올바르지 않습니다.");
        }

        // 비밀번호 확인 뒤에 새 세션을 만든다. 틀린 비밀번호로 남의 세션을 끊을 수 없게 하기 위해서다.
        String sessionId = sessionStore.startNewSession(member.getId());
        return new LoginResponse(
                jwtTokenProvider.generateToken(member.getId(), member.getRole(), sessionId), member.getId());
    }
}
