package com.artbid.member.controller;

import com.artbid.member.auth.SessionStore;
import com.artbid.member.service.AuthService;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuthControllerValidationTest {

    private final AuthService authService = mock(AuthService.class);
    // MemberExceptionHandler가 AuthController에도 적용되는지 확인한다
    private final MockMvc mvc = MockMvcBuilders
            .standaloneSetup(new AuthController(authService, mock(SessionStore.class)))
            .setControllerAdvice(new MemberExceptionHandler())
            .build();

    @Test
    void 회원가입_닉네임이_20자를_넘으면_500이_아니라_400_VALIDATION_ERROR로_응답한다() throws Exception {
        String body = """
                {"email":"a@example.com","password":"password1","name":"kim","nickname":"%s"}
                """.formatted("a".repeat(21));

        mvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        // 검사에서 걸렸으니 가입 로직까지 가지 않는다
        verifyNoInteractions(authService);
    }
}
