package com.artbid.member.service;

import com.artbid.member.domain.Member;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

class RandomNicknameGeneratorTest {

    @Test
    void 형용사_동물_숫자_4자리_형식이고_닉네임_최대_길이를_넘지_않는다() {
        RandomNicknameGenerator generator = new RandomNicknameGenerator();

        // 무작위라 여러 번 만들어 형식과 길이를 확인한다
        for (int i = 0; i < 1_000; i++) {
            String nickname = generator.generate();
            assertThat(nickname).matches("^\\D+\\d{4}$"); // 숫자 아닌 글자들 + 숫자 4자리로 끝남
            assertThat(nickname.length()).isLessThanOrEqualTo(Member.MAX_NICKNAME_LENGTH);
        }
    }

    @Test
    void 숫자가_작아도_앞을_0으로_채워_4자리로_만든다() {
        // 항상 0을 돌려주는 난수 생성기 → 첫 형용사, 첫 동물, 숫자 0
        Random alwaysZero = new Random() {
            @Override
            public int nextInt(int bound) {
                return 0;
            }
        };

        assertThat(new RandomNicknameGenerator(alwaysZero).generate()).isEqualTo("불타는너구리0000");
    }
}
