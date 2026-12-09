package com.artbid.member.service;

import com.artbid.member.auth.JwtTokenProvider;
import com.artbid.member.auth.SessionStore;
import com.artbid.member.domain.Member;
import com.artbid.member.repository.MemberRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceSignUpTest {

    @Mock
    private MemberRepository memberRepository;
    @Mock
    private JwtTokenProvider jwtTokenProvider;
    @Mock
    private SessionStore sessionStore;
    @Mock
    private RandomNicknameGenerator nicknameGenerator;

    @InjectMocks
    private AuthService authService;

    @BeforeEach
    void saveReturnsSameMember() {
        // DB 없이 저장한 회원을 그대로 돌려받아 닉네임을 확인한다
        when(memberRepository.save(any(Member.class))).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void 닉네임을_입력하면_앞뒤_공백을_지워_저장하고_랜덤_닉네임은_만들지_않는다() {
        Member member = authService.signUp("a@example.com", "password1", "김실명", "  그림좋아 ");

        assertThat(member.getNickname()).isEqualTo("그림좋아");
        verifyNoInteractions(nicknameGenerator);
    }

    @Test
    void 닉네임을_공백으로_비워_두면_랜덤_닉네임을_만든다() {
        when(nicknameGenerator.generate()).thenReturn("불타는너구리1234");

        Member member = authService.signUp("a@example.com", "password1", "김실명", "   ");

        assertThat(member.getNickname()).isEqualTo("불타는너구리1234");
    }

    @Test
    void 닉네임_없이_가입해도_랜덤_닉네임을_만든다() {
        // 닉네임 입력칸이 없는 지금 프론트에서 가입하는 경우
        when(nicknameGenerator.generate()).thenReturn("졸린수달0042");

        Member member = authService.signUp("a@example.com", "password1", "김실명", null);

        assertThat(member.getNickname()).isEqualTo("졸린수달0042");
    }
}
