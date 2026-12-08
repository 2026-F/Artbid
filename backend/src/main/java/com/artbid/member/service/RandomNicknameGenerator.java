package com.artbid.member.service;

import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.util.List;
import java.util.random.RandomGenerator;

/**
 * 회원가입 때 닉네임을 비워 두면 쓰는 랜덤 닉네임. 형식: 형용사 + 동물 + 숫자 4자리 (예: 불타는너구리1234)
 *
 * - 닉네임은 중복 검사를 하지 않는다(Member 주석 참고). 숫자 4자리를 붙여 같은 이름이 나올 확률만 낮춘다.
 * - 가장 긴 조합도 11자라 Member.MAX_NICKNAME_LENGTH(20자)를 넘지 않는다.
 *   단어를 추가할 때는 RandomNicknameGeneratorTest의 길이 검사가 지켜 준다.
 */
@Component
public class RandomNicknameGenerator {

    private static final List<String> ADJECTIVES = List.of(
            "불타는", "졸린", "용감한", "수줍은", "배고픈", "반짝이는", "느긋한", "신나는", "조용한", "엉뚱한");
    private static final List<String> ANIMALS = List.of(
            "너구리", "고양이", "판다", "수달", "다람쥐", "펭귄", "여우", "토끼", "부엉이", "고래");

    private final RandomGenerator random;

    // 스프링은 생성자가 여러 개이고 @Autowired가 없으면 인자 없는 생성자를 쓴다.
    // SecureRandom은 여러 요청이 동시에 써도 안전하다.
    public RandomNicknameGenerator() {
        this(new SecureRandom());
    }

    // 테스트에서 결과를 고정하려고 난수 생성기를 바꿔 끼우는 용도
    RandomNicknameGenerator(RandomGenerator random) {
        this.random = random;
    }

    public String generate() {
        String adjective = ADJECTIVES.get(random.nextInt(ADJECTIVES.size()));
        String animal = ANIMALS.get(random.nextInt(ANIMALS.size()));
        int number = random.nextInt(10_000); // 0 ~ 9999
        return adjective + animal + String.format("%04d", number); // 7 → "0007"처럼 항상 4자리
    }
}
