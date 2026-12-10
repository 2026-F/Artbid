# PostgreSQL·Redis 호스트 포트 제한

- 작성일: 2026-12-10
- 관련 이슈: [#173](https://github.com/2026-F/Artbid/issues/173), [#174](https://github.com/2026-F/Artbid/issues/174)
- 기준 브랜치: `develop` (`a9e4230`)

## 목적

PostgreSQL과 Redis의 호스트 포트 게시 범위를 IPv4 루프백으로 제한하고, 호스트에서 실행하는 로컬 백엔드와 Compose 내부 백엔드의 접속 경로를 유지한다.

## 핵심 요청

- 이슈 요약
  - #173은 배포용 Compose에서 PostgreSQL 포트가 모든 호스트 인터페이스에 게시되는 설정을 제한한다.
  - #174는 인증 없이 동작하는 Redis의 포트가 모든 호스트 인터페이스에 게시되는 설정을 제한한다.
  - 두 변경을 함께 적용하고, 운영 EC2에서 실제 게시 주소와 백엔드 연결을 확인할 수 있도록 검증 항목을 기록한다.

## 선택과 이유

| 검토한 방법 | 선택 | 이유 |
| --- | --- | --- |
| 두 호스트 포트를 `127.0.0.1`에 게시 | 채택 | 호스트에서 쓰는 개발용 연결과 Compose 서비스명 연결을 유지하면서 바인딩 범위를 줄인다. Redis에 적용했던 [PR #169](https://github.com/2026-F/Artbid/pull/169)의 방식도 참고했다. |
| 호스트 포트 게시 제거 | 제외 | Compose 외부에서 실행하는 로컬 백엔드는 호스트의 PostgreSQL·Redis 포트를 사용한다. |

## 반영 내용

- [`docker-compose.yml`](../../docker-compose.yml)에서 PostgreSQL은 `127.0.0.1:5432:5432`, Redis는 `127.0.0.1:6379:6379`로 게시한다.
- 백엔드는 Compose 네트워크의 `postgres:5432`와 `redis`로 연결한다.

## 검증

| 확인 항목 | 방법 | 결과 |
| --- | --- | --- |
| Compose 문법 | `docker compose --env-file /dev/null config -q` | 통과 |
| 실제 적용될 설정 차이 | 변경 전후 `docker compose config --format json` 출력 비교 | 두 포트의 `host_ip`만 `127.0.0.1`로 변경됨을 확인 |
| 로컬 컨테이너 동작 | 격리 Compose 프로젝트에서 두 서비스를 기동하고 `docker compose port`, 호스트 TCP 연결, 서비스명 접속을 확인 | 루프백 바인딩과 두 연결 경로를 확인. 로컬 `6379`가 사용 중이어서 실행 검증에는 임시 호스트 포트를 사용함 |

## 남은 작업

- 운영 배포 후 `docker compose port postgres 5432`와 `docker compose port redis 6379`로 게시 주소를 확인하고 백엔드의 두 서비스 연결을 점검한다. 이번 작업에서는 운영 EC2 접근과 배포를 수행하지 않았다.
