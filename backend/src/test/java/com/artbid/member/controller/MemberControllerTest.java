package com.artbid.member.controller;

import com.artbid.member.auth.JwtAuthenticationFilter;
import com.artbid.member.auth.JwtTokenProvider;
import com.artbid.member.auth.SessionStore;
import com.artbid.member.domain.Member;
import com.artbid.member.domain.MemberRole;
import com.artbid.member.repository.MemberRepository;
import com.artbid.member.service.MemberService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.Optional;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class MemberControllerTest {

    private static final long MEMBER_ID = 7L;
    private static final String MEMBER_PATH = "/api/members/{id}";

    private final MemberRepository members = mock(MemberRepository.class);
    private final JwtTokenProvider tokens = new JwtTokenProvider("member-controller-test-signing-key", 60_000);
    private final MockMvc mvc = MockMvcBuilders
            .standaloneSetup(new MemberController(new MemberService(members)))
            .addFilters(new JwtAuthenticationFilter(tokens, new SessionStore(null, false, 60_000)))
            .setControllerAdvice(new MemberExceptionHandler())
            .build();

    @Test
    void unauthenticatedRequestCannotReadMemberDetails() throws Exception {
        mvc.perform(get(MEMBER_PATH, MEMBER_ID))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("MEMBER_AUTH_REQUIRED"));

        verifyNoInteractions(members);
    }

    @Test
    void anotherMemberCannotReadDetailsEvenAsAdmin() throws Exception {
        String token = tokens.generateToken(8L, MemberRole.ADMIN);

        mvc.perform(get(MEMBER_PATH, MEMBER_ID).header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("MEMBER_ACCESS_DENIED"));

        verifyNoInteractions(members);
    }

    @Test
    void ownerCanReadDetailsIncludingChatNickname() throws Exception {
        Member member = Member.signUp("member@example.com", "test-password-hash", "회원 이름", MemberRole.BIDDER);
        member.updateNickname("채팅 닉네임");
        ReflectionTestUtils.setField(member, "id", MEMBER_ID);
        when(members.findById(MEMBER_ID)).thenReturn(Optional.of(member));
        String token = tokens.generateToken(MEMBER_ID, MemberRole.BIDDER);

        mvc.perform(get(MEMBER_PATH, MEMBER_ID).header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(MEMBER_ID))
                .andExpect(jsonPath("$.email").value("member@example.com"))
                .andExpect(jsonPath("$.name").value("회원 이름"))
                .andExpect(jsonPath("$.nickname").value("채팅 닉네임"))
                .andExpect(jsonPath("$.role").value("BIDDER"));
    }
}
