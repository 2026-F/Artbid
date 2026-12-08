package com.artbid.member.dto;

import com.artbid.member.domain.Member;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record SignUpRequest(
        @Email @NotBlank String email,
        @NotBlank @Size(min = 8, max = 64) String password,
        @NotBlank String name,
        // 채팅·입찰 현황에서 실명 대신 보이는 이름. 선택 값이라 비워 두면 서버가 랜덤으로 만든다.
        // 길이 제한은 DB 컬럼(Member.MAX_NICKNAME_LENGTH = 20자)과 같다.
        @Size(max = Member.MAX_NICKNAME_LENGTH) String nickname) {
}
