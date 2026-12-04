# 라이브 중복 생성 방지와 방송 중 뒤로 가기 확인

- 작성일: 2026-12-04
- 관련 이슈 / PR: 미생성. 백엔드와 프론트 `fix/live-show-duplicate` 브랜치
- 이전 기록: [2026-11-28-live-show-realtime.md](2026-11-28-live-show-realtime.md)

## 목적

뒤로 가기 후 다시 만드는 흐름에서 한 진행자의 라이브가 2개 생기는 문제를 막는다. 방송 중 진행자가 화면을 떠날 때 방송 종료를 먼저 확인받는다.

## 핵심 요청

> 버그 라이브 중복 생성
> 뒤로 가기, 재생성 흐름에서 라이브가 2개 만들어짐
> 진행자당 진행 중 라이브를 1개로 제한하고, 판매자 화면의 목록 조건 확인

> 진행자가 라이브중 뒤로가기를 누르면 사용자에게 방송이 종료된다는 알림을 띄우고, 사용자가 확인 하면 뒤로가기가 눌리는 기능도 추가해줘

요약: 알림 대상 '사용자'는 진행자를 뜻한다(후속 정정).

## 원인

| 위치 | 내용 |
| --- | --- |
| `LiveShowService.create`, `start` | 진행자의 다른 LIVE 라이브를 확인하지 않는다. 서로 다른 작품으로 만든 두 라이브를 모두 시작할 수 있다. |
| 프론트 `/live/new` | 만들기 성공 후 `router.push`로 진행자 화면에 간다. 뒤로 가면 만들기 폼이 다시 열린다. |
| 프론트 `/live/[id]/stream` | 뒤로 가기에 확인이 없다. 화면만 떠나고 서버 라이브는 LIVE로 남는다. 다시 만들어 시작하면 LIVE가 2개가 된다. |
| 프론트 `/live/new` 목록 조건 | 내 SCHEDULED, LIVE 라이브의 DONE 아닌 작품을 '다른 라이브에 편성됨'으로 막는다. 작품 중복은 막지만 방송 중 라이브 존재는 보지 않는다. |

로컬 DB에서 재현 데이터를 확인했다. 진행자 4의 라이브 1, 2(같은 제목)가 동시에 LIVE다.

## 선택과 이유

| 검토한 방법 | 선택 | 이유 |
| --- | --- | --- |
| `start`에서 진행자의 SCHEDULED, LIVE 라이브를 id 순으로 행 잠금 후 다른 LIVE 확인 | 채택 | `ddl-auto: update`라 부분 유일 인덱스를 둘 마이그레이션 도구가 없다. 기존 행 락 방식과 맞는다. |
| PostgreSQL 부분 유일 인덱스(`host_id where status='LIVE'`) | 제외 | 스키마 관리 도구가 없어 JPA 애노테이션만으로 만들 수 없다. |
| `create`에서도 방송 중이면 거절 | 채택 | 방송 중 뒤로 가서 다시 만드는 흐름을 서버에서도 막는다. 예정 라이브 여러 개 편성은 그대로 허용한다. |
| 뒤로 가기 확인: history 항목을 하나 더 쌓고 `popstate`에서 확인 창 | 채택 | Next 14.2 앱 라우터가 `pushState`를 패치해 내부 상태를 복사하므로 같은 주소 항목을 쌓아도 새로고침되지 않는다. |
| 새로고침, 탭 닫기 | `beforeunload` 기본 경고만 | 브라우저가 맞춤 문구와 종료 API 호출 완료를 보장하지 않는다. |

## 반영 내용

백엔드

- `LiveShowRepository.existsByHostIdAndStatus`, `findByHostIdAndStatusInForUpdate` 추가
- `LiveShowService.create`: 진행자에게 LIVE 라이브가 있으면 409
- `LiveShowService.start`: 스테이지 생성 전 LIVE 확인, 생성 후 트랜잭션에서 진행자 라이브를 잠그고 다시 확인. 실패하면 만든 스테이지를 지운다(기존 경로).
- `live_show`에 `(host_id, status)` 인덱스 추가

프론트

- `/live/new`: 만들기 후 `router.replace`. 방송 중 라이브가 있으면 폼 대신 안내와 '진행 중인 라이브로 가기'를 보여준다.
- `/live/[id]/stream`: 진행자이고 LIVE이면 브라우저/기기 뒤로 가기와 상단 뒤로 버튼에 확인 창. 확인하면 `endLiveShow` 후 이전 화면(상단 버튼은 `/live`)으로 간다. 종료 실패 시 화면에 남고 오류를 보여준다.

API 계약: 경로와 응답 형식은 그대로다. `POST /api/live-shows`, `POST /api/live-shows/{id}/start`가 방송 중 라이브가 있으면 409를 새로 돌려준다.

## 검증

| 확인 항목 | 방법 | 결과 |
| --- | --- | --- |
| 방송 중이면 편성 거절, 다른 진행자 방송은 무관 | `LiveShowServiceTest` 단위 테스트 | 통과 |
| 방송 중이면 시작 거절, 스테이지 미생성 | 단위 테스트 | 통과 |
| 스테이지 생성 중 다른 라이브가 먼저 LIVE가 되면 거절, 스테이지 삭제, 롤백 | 단위 테스트 | 통과 |
| 진행자 라이브 잠금 후 대상 라이브 확인 순서 | 단위 테스트 | 통과 |
| liveshow 전체 테스트 | `./gradlew test --tests 'com.artbid.liveshow.*'` | 통과 (LiveShowServiceTest 33건) |
| 백엔드 전체 빌드 | `./gradlew build` | 609건 중 38건 실패. PostgreSQL 연결 테스트(Docker 미실행)와 시간 의존 `PaymentTransactionServiceNotificationTest` 1건. 후자는 단독 재실행 3회 통과. liveshow 실패 없음 |
| 프론트 타입, 린트 | `npx tsc --noEmit`, `npx next lint --dir src/app/live` | 오류 없음(기존 `<img>` 경고만) |

### 2026-12-04 로컬 실제 API, 브라우저 확인

로컬 Compose PostgreSQL, Redis와 이 브랜치 백엔드(`bootRun`), 프론트(`npm run dev`)를 띄워 데스크톱 Chrome에서 확인했다. 시드 스크립트를 별도 기록 폴더로 복사해 테스트 계정(seller id 10)을 만들었다. 사용자의 `.local-dev/data.json`은 건드리지 않았다. LIVE 전환은 `dev:live:new`와 같이 로컬 DB 상태만 바꿨고 IVS는 부르지 않았다(백엔드 로그 `[IVS]` 0건).

| 확인 항목 | 방법 | 결과 |
| --- | --- | --- |
| 방송 중 편성 거절 | 같은 판매자로 `POST /api/live-shows` | 409 `LIVE_SHOW_CONFLICT` |
| 방송 중 다른 라이브 시작 거절 | 12 LIVE, 13 SCHEDULED에서 `POST /13/start` | 409, 13 SCHEDULED 유지, 스테이지 없음 |
| 비로그인 시작 | 토큰 없이 `POST /13/start` | 401 |
| 타인 시작, 종료 | 입찰자 토큰으로 `POST /13/start`, `/12/end` | 403 |
| 방송 중 만들기 화면 | `/live/new` | 폼 대신 안내와 '진행 중인 라이브로 가기' |
| 뒤로 가기 확인 창 | 진행자 화면에서 브라우저 뒤로 | 확인 창 표시, URL 유지 |
| 계속 방송 | 확인 창 취소 | 화면 유지, 라이브 LIVE, 가드 항목 다시 쌓임 |
| 종료하고 나가기 | 다시 뒤로 후 확인 | 라이브 ENDED, 이전 화면(`/live/new`)으로 이동, 폼 표시 |
| 만든 뒤 뒤로 가기 | 폼 제출 후 뒤로 | history 길이 그대로(replace), 폼이 아닌 이전 화면(`/mypage`)으로 이동 |
| 상단 뒤로 버튼 | 방송 중 상단 버튼 후 확인 | 라이브 ENDED, `/live`로 이동, 콘솔 오류 없음 |

미검증: 실제 PostgreSQL에서 두 요청을 동시에 보내는 잠금 경합, 휴대폰 실기기(Android 뒤로 버튼, iOS 스와이프), 실제 IVS 송출 중 종료.

뒤로 가기 단축키 추가 확인(같은 날)

| 확인 항목 | 방법 | 결과 |
| --- | --- | --- |
| Alt+← 단축키 | 확장 도구로 키 입력 | 페이지에 keydown(`ArrowLeft+alt`)은 왔지만 Chrome이 뒤로 가지 않았다. 디버거로 넣은 키는 브라우저 단축키로 처리되지 않아 도구로는 재현할 수 없다. |
| 조작 없이 연 진행자 화면에서 뒤로 | 새 탭에서 주소로 직접 열고 클릭 없이 뒤로 | 확인 창 없음, popstate 0회. `navigator.userActivation.hasBeenActive=false` |
| 같은 화면에서 한 번 클릭 후 뒤로 | 빈 영역 클릭 후 뒤로 | popstate 1회, 확인 창 표시 |
| 주소창 이동 | 방송 중 다른 URL로 이동 | beforeunload 경고로 막힘 |

판단: 단축키(Alt+←, Cmd+[, 마우스 뒤로 버튼)는 뒤로 버튼과 같은 history 뒤로 가기라 같은 경로를 탄다. 실제 키 입력은 미검증. Chrome은 사용자 조작 없이 `pushState`로 쌓인 항목을 뒤로 가기에서 건너뛴다(history manipulation intervention). 새로고침하거나 주소로 바로 열고 아무것도 누르지 않은 채 뒤로 가면 확인 창 없이 나가고 라이브는 LIVE로 남는다. beforeunload도 조작 이력이 없으면 경고를 띄우지 않는다. 브라우저 정책이라 코드로 우회하지 않았다. 송출하려면 '송출 다시 연결'을 눌러야 하므로 실제 송출 중에는 조작 이력이 있다.

남긴 로컬 데이터: 테스트 계정(member 9~12), 작품, 경매, 라이브 11, 12(ENDED), 13(SCHEDULED). 기록은 세션 scratchpad에 있어 `dev:cleanup` 대상이 아니다.

## 남은 작업

- PostgreSQL 통합 테스트로 같은 진행자 동시 시작 확인
- 휴대폰 실기기에서 확인 창 동작 확인
- 미커밋 시드 도구 `dev:live:loop`(feature/dev/live-show-seed)는 같은 판매자로 LIVE 라이브를 최대 3개 만든다. 이번 변경 후에는 두 번째 생성이 409가 된다. `ARTBID_LIVE_MAX` 기본값과 설명을 1개 기준으로 바꾸거나 판매자 계정을 나눠야 한다.
- 기존 로컬 데이터의 진행자 4 라이브 1, 2는 여전히 둘 다 LIVE다. 이번 변경은 기존 데이터를 고치지 않는다.
- 프론트 PR에서 이 기록 연결
