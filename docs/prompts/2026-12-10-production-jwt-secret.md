# 운영 JWT 서명 키 필수화

- 작성일: 2026-12-10
- 관련 이슈: [#172](https://github.com/2026-F/Artbid/issues/172)

## 목적

운영 백엔드가 전용 JWT 서명 키 없이 기동할 수 있는 설정을 수정한다.

## 핵심 요청

- #172의 이슈 요약. 운영 배포에 전용 `JWT_SECRET`을 설정하도록 하고 애플리케이션이 시작할 때 키를 검증한다.
- 현재 운영 EC2에 전용 키가 주입되는지 확인이 필요하다.

## 선택과 이유

| 검토한 방법 | 선택 | 이유 |
| --- | --- | --- |
| 운영 Compose 설정과 애플리케이션 시작 시 검증 | 채택 | 배포 명령에서 누락·빈 값을 확인하고, Spring `prod` 프로필에서 개발용 기본값이나 길이가 부족한 키로 기동하는 것도 방지한다. |
| 공통 설정의 기본값을 제거 | 제외 | 로컬 실행과 테스트에도 별도 키 설정이 필요해진다. 운영 요구사항은 `prod` 프로필에 적용한다. |

## 반영 내용

- [운영 Compose 설정](../../docker-compose.prod.yml)이 `prod` 프로필을 활성화하고, `JWT_SECRET`이 누락되거나 비어 있으면 실패한다. [EC2 배포 워크플로](../../.github/workflows/cd.yml)의 이미지 가져오기와 기동 단계에서 이 설정을 사용한다.
- [JWT 서명 키 초기화](../../backend/src/main/java/com/artbid/member/auth/JwtTokenProvider.java)에서 운영 키를 직접 읽고 공백과 개발용 기본값을 거부한다. 기존 JJWT 키 길이 검증도 적용된다.

## 검증

| 확인 항목 | 방법 | 결과 |
| --- | --- | --- |
| 운영 Compose 키 주입 | 키 없음, 빈 값, 테스트 키를 각각 입력하여 Compose 설정 검사 | 없음·빈 값에서 실패. 테스트 키가 있을 때 동일한 값과 `prod` 프로필을 백엔드에 전달함 |
| 로컬 Compose 설정 | 운영 오버레이를 사용하지 않은 기본 Compose 설정 검사 | 키 없이 개발용 설정으로 해석됨 |
| Spring 시작 및 JWT 회귀 | Java 21 컨테이너에서 `JwtProductionConfigurationTest`, `JwtTokenProviderTest`, `JwtAuthenticationFilterTest`, `PaymentControllerTest` 실행 | 통과. 운영에서 누락·빈 값·개발용 키·길이 미달 키를 거부하며, 유효한 운영 키로 발급한 토큰의 서명이 검증됨 |

## 남은 작업

- 운영 배포 전에 EC2의 `~/Artbid/.env` 또는 배포 셸에 전용 `JWT_SECRET`이 설정돼 있는지 값을 노출하지 않고 확인한다.
- 이미 전용 키를 사용한다면 기존 값을 유지한다. 키를 교체하면 기존 JWT가 무효화되어 재로그인이 필요하다.
- 운영 EC2 접속과 배포 검증은 이 작업에서 수행하지 않았다.
