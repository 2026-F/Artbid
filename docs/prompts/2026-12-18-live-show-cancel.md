# 시작 전 라이브 취소

- 작성일: 2026-12-18
- 관련 이슈 / PR: [#193](https://github.com/2026-F/Artbid/issues/193). 백엔드 `fix/193-cancel-scheduled-live-show` 브랜치. PR 미생성
- 이전 기록: [2026-12-04-live-show-duplicate.md](2026-12-04-live-show-duplicate.md)

## 목적

SCHEDULED 라이브를 진행자가 시작 전에 취소하고, 편성한 경매를 새 라이브에 다시 넣을 수 있게 한다. 기존 `/end`는 LIVE만 받아 SCHEDULED에서 409가 되고, 편성 행(`live_show_lot`)이 남아 같은 경매를 다시 편성할 수 없었다.

## 핵심 요청

> 시작 전 라이브를 취소할 수 없는 문제가 있는데 확인해줘

요약: 이슈의 완료 기준 중 서버 범위(취소 API, 권한과 상태 확인, 편성 해제, 동시 요청과 재시도 일관성, 목록과 상세 상태)를 구현한다. 진행자 화면의 취소 버튼과 시청자 안내는 프론트 저장소 작업이다.

## 선택과 이유


| 검토한 방법                                          | 선택         | 이유                                                                                                                                                     |
| ----------------------------------------------- | ---------- | ------------------------------------------------------------------------------------------------------------------------------------------------------ |
| `LiveShowStatus`에 `CANCELED` 추가                 | 제외 (AI 결정) | 로컬 DB에서 `live_show_status_check` CHECK 제약(SCHEDULED, LIVE, ENDED)을 확인했다. `ddl-auto: update`는 이 제약을 바꾸지 않아 기존 DB에 새 값을 저장할 수 없다. 정산 배치, 경매 재개 기록과 같은 이유 |
| `ENDED` + nullable `canceledAt` 컬럼              | 채택 (AI 결정) | 컬럼 추가는 `ddl-auto: update`로 반영된다. 기존 클라이언트는 ENDED로 처리하고, 새 화면은 `canceledAt`으로 취소를 구분한다. `endedAt`도 같은 시각으로 채운다                                          |
| 별도 `POST /{id}/cancel`                          | 채택 (AI 결정) | `/end`에 SCHEDULED를 허용하면 진행 중 종료와 시작 전 취소가 섞인다. LIVE 취소 요청은 409로 `/end` 사용을 안내한다                                                                        |
| 이미 취소한 라이브 재요청을 200으로 같은 결과 반환                  | 채택 (AI 결정) | 이슈의 재시도 일관성 기준. 정상 종료한 라이브는 409                                                                                                                        |
| 취소한 라이브를 목록(`GET /api/live-shows?status=`)에서 제외 | 채택 (AI 결정) | 방송한 적이 없어 ENDED 목록에 빈 라이브로 남는다. 상세 링크(`GET /{id}`)는 계속 조회된다. 프론트 담당 확인 필요                                                                              |
| 취소 시각을 마이크로초로 자름                                | 채택 (AI 결정) | 로컬 API 확인에서 첫 응답(나노초)과 재시도 응답(DB 저장값)의 `canceledAt`이 달랐다                                                                                               |


## 반영 내용

- `LiveShow.canceledAt`, `cancel()`, `isCanceled()`. SCHEDULED가 아니면 409
- `LiveShowService.cancel`: 라이브 행 잠금 후 진행자 확인, 편성 행 전부 삭제, show-state 이벤트 발행. IVS와 경매 상태는 건드리지 않는다. 열린 작품이 있으면(LIVE에서만 생겨 정상 흐름에는 없음) 예외로 롤백한다
- 시작과 취소 경합: 둘 다 같은 라이브 행을 잠근다. 취소가 먼저 커밋되면 `start`의 잠금 후 재확인에서 409가 되고 기존 경로로 만든 스테이지를 지운다
- `start`: 취소한 라이브는 "취소한 라이브는 시작할 수 없습니다." 409
- `LiveShowRepository.findByStatusAndCanceledAtIsNullOrderByIdDesc`를 목록에 사용. 진행자 연결 확인은 기존 조회 유지

API 계약 (프론트 영향)


| 항목                                 | 변경                                                                        |
| ---------------------------------- | ------------------------------------------------------------------------- |
| `POST /api/live-shows/{id}/cancel` | 신규. 200 `DetailResponse`. 비로그인 401, 진행자 아님 403, 없음 404, 방송 중 또는 정상 종료 409 |
| `DetailResponse.canceledAt`        | 신규 필드. 취소한 라이브만 값이 있다                                                     |
| SSE `show-state`의 `canceled`       | 신규 boolean. 취소 시 `status: ENDED`, `canceled: true`로 한 번 보낸다               |
| 목록                                 | 취소한 라이브 제외                                                                |


## 검증


| 확인 항목                            | 방법                                                                           | 결과                                         |
| -------------------------------- | ---------------------------------------------------------------------------- | ------------------------------------------ |
| 취소, 권한, 상태 충돌, 재시도, 시작 경합, 목록 조회 | `LiveShowServiceTest` 8건 추가, 모의 저장소                                          | 통과                                         |
| 엔드포인트 401, 403, 409, 응답 형식       | `LiveShowControllerTest` 2건 추가                                               | 통과                                         |
| liveshow 전체                      | `./gradlew test --tests 'com.artbid.liveshow.*'` (Compose PostgreSQL, Redis) | 74건 통과                                     |
| 백엔드 전체 빌드                        | `./gradlew build` (truncation 수정 전)                                          | 665건 통과, 10건 건너뜀                           |
| 스키마                              | 로컬 DB `\d live_show`                                                         | `canceled_at` 추가 확인. status CHECK 제약 존재 확인 |
| 로컬 실제 API                        | `bootRun` + 시드 계정으로 HTTP 호출                                                  | 아래 표                                       |



| 시나리오                | 결과                                                   |
| ------------------- | ---------------------------------------------------- |
| 취소 전 같은 경매로 새 라이브   | 409                                                  |
| 비로그인 취소, 입찰자 취소     | 401, 403                                             |
| 진행자 취소              | 200, ENDED, `canceledAt` 있음, `startedAt` null, 작품 0개 |
| 취소 재요청, 상세 재조회      | 200, 같은 `canceledAt`                                 |
| SCHEDULED, ENDED 목록 | 취소한 라이브 없음                                           |
| 취소한 라이브 시작, 토큰, 채팅  | 409                                                  |
| 취소 후 같은 경매로 새 라이브   | 201                                                  |
| 없는 라이브 취소           | 404                                                  |


미검증: 실제 PostgreSQL에서 시작과 취소의 동시 HTTP 요청(단위 테스트로 잠금 후 재확인 경로만 확인), 실제 IVS, 프론트 화면.

## 남은 작업

- 프론트: 진행자 화면 SCHEDULED에서 '라이브 취소' 확인 후 `POST /cancel`. 상세와 SSE에서 `canceledAt`, `canceled`로 취소 안내 표시. 진행 중 라이브는 기존 종료 흐름([frontend #120](https://github.com/2026-F/frontend/issues/120))
- `scripts/dev-data.mjs seed`가 `GET /api/members/{id}` 401로 중단된다. #188(회원 상세 보호) 이후로 보인다. 이번 검증에서는 해당 확인만 임시로 건너뛴 사본으로 실행하고 원본은 되돌렸다. 별도 이슈 필요
- 로컬 DB에 취소한 테스트 라이브 4건이 남았다(`dev:cleanup` 대상 아님)