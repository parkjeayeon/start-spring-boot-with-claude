# Spring Boot 플레이그라운드 — 로드맵

## 프로젝트 목적

간단한 로직(미니 게시판 수준) 위에서 **한 사이클씩 기능/인프라를 추가하며 성능을 측정하고 개선하는 실험용 프로젝트**.
비즈니스 로직의 복잡도는 최소로 유지하고, Spring Boot 생태계의 구성 요소와 성능 튜닝 기법을 하나씩 얹어가며 학습한다.

핵심 원칙:

- **한 사이클에 하나만 추가한다.** 변화의 효과를 측정하려면 변인이 하나여야 한다.
- **추가 전/후를 측정한다.** 측정 없는 개선은 하지 않는다. (측정 방법: [05-observability.md](05-observability.md))
- **로직은 단순하게.** 도메인은 게시판(Post) 수준에서 멈춘다. 복잡도는 인프라/성능 실험에만 쓴다.

## 기술 스택

| 구분 | 선택 | 버전 (2026-06 기준) |
|---|---|---|
| 언어 | Java | 25 (LTS, 로컬 설치 확인됨) |
| 프레임워크 | Spring Boot | 4.1.x (4.1.0 — 2026-06-10 릴리스) |
| 빌드 | Gradle Wrapper (Kotlin DSL) | 9.x (wrapper로 관리, 별도 설치 불필요) |
| DB | PostgreSQL | 17 (Docker) |
| ORM | Spring Data JPA (Hibernate) | Boot BOM 관리 |
| 마이그레이션 | Flyway | Boot BOM 관리 |
| API 문서 | springdoc-openapi | 3.0.x (Boot 4 대응) |
| 인증 | Spring Security 7 + JJWT | JJWT 0.13.0 |
| DTO 매핑 | MapStruct | 1.6.3 |
| 테스트 | JUnit 5 + Testcontainers | Boot BOM 관리 |
| 포매터 | Spotless | 8.6.0 |
| CI | GitHub Actions | — |

> 버전 주의: 지금은 Boot 3 → 4 전환기다. 블로그/스택오버플로 예시 대부분이 Boot 3 기준이므로,
> springdoc은 반드시 **3.x**(2.x는 Boot 3용), Security 설정은 **람다 DSL**(7.x에서 `and()` 제거됨) 기준 자료를 참고할 것.
> 또한 Boot 4는 자동설정이 기술별 모듈로 쪼개져서 **스타터 구성이 Boot 3과 다르다** — Flyway는 `spring-boot-starter-flyway` 필수(flyway-core만으로 동작 안 함), 테스트는 기술별 `-test` 스타터(webmvc-test, data-jpa-test 등). 상세는 docs/01, 03, 06 참고.
> 도구 요구사항: IntelliJ는 **2025.2 이상**이어야 Java 25/Gradle 9를 인식한다 (구버전이면 "최대 Gradle JVM 23" 오류로 sync 실패).

## 문서 인덱스

| 문서 | 내용 |
|---|---|
| [01-project-setup.md](01-project-setup.md) | 프로젝트 생성, Gradle 설정, 환경별 프로필, Docker Compose/Dockerfile |
| [02-conventions.md](02-conventions.md) | 패키지 구조, 레이어 책임, 공통 응답/예외, Validation, 페이지네이션, MapStruct |
| [03-data.md](03-data.md) | JPA/PostgreSQL 설정, Entity 규칙, Flyway 워크플로 |
| [04-security.md](04-security.md) | Spring Security + JWT 구조 |
| [05-observability.md](05-observability.md) | Logging, Actuator, Swagger, 성능 측정 방법 |
| [06-testing-quality.md](06-testing-quality.md) | 테스트 전략, Testcontainers, Spotless, GitHub Actions CI |

## 사이클 로드맵

각 사이클은 "목표 → 작업 → 완료 기준(체크포인트)"으로 구성된다. 순서는 권장이며, 한 사이클이 끝날 때마다 커밋을 의미 있는 단위로 나눠서 남긴다.

### Cycle 0 — 최소 골격 ✅ (2026-06-12 완료)

- **목표**: 실행되는 빈 서버. 이후 모든 실험의 베이스라인.
- **작업**: Initializr로 프로젝트 생성(Web MVC, JPA, PostgreSQL, Lombok), 환경별 프로필 구성, Docker Compose로 PostgreSQL 기동, 헬스 확인용 엔드포인트 1개.
- **체크포인트**: `./gradlew bootRun` 으로 서버가 뜨고 DB 연결이 성공한다.
- **참고**: [01-project-setup.md](01-project-setup.md)

### Cycle 1 — 도메인 + Flyway ✅ (2026-06-12 완료)

- **목표**: 게시판(Post) CRUD와 스키마 버전 관리.
- **작업**: Flyway 도입(`V1__create_post.sql`), Post Entity/Repository/Service/Controller, `ddl-auto: validate` 적용.
- **체크포인트**: 마이그레이션이 자동 적용되고 CRUD API가 동작한다.
- **참고**: [03-data.md](03-data.md), [02-conventions.md](02-conventions.md) · 학습 노트: [notes/cycle-01-domain-flyway.md](notes/cycle-01-domain-flyway.md)

**진행 순서** (스키마 먼저, 엔티티는 거기에 맞추고, 안쪽 레이어에서 바깥으로):

| 순서 | 작업 | 위치 |
|---|---|---|
| 1 | `V1__create_post.sql` 작성 ([03-data.md](03-data.md)에 SQL 전문 있음) | `src/main/resources/db/migration/` |
| 2 | 기동 → Flyway 적용 확인 (`flyway_schema_history` 테이블 생김) | — |
| 3 | `BaseTimeEntity` + `JpaConfig`(@EnableJpaAuditing) | `global/common/`, `global/config/` |
| 4 | `Post` 엔티티 (정적 팩토리, Setter 금지 — [03-data.md](03-data.md) 예시) → 기동해서 validate 통과 확인 | `domain/post/entity/` |
| 5 | `PostRepository` | `domain/post/` |
| 6 | DTO(record) + `PostMapper`(MapStruct) — 의존성은 build.gradle.kts에 추가됨 | `domain/post/dto/`, Mapper는 `domain/post/` |
| 7 | `PostService` (@Transactional) | `domain/post/` |
| 8 | `PostController` | `domain/post/` |
| 9 | curl로 CRUD 수동 확인 | — |

진행 상황: **1~9 전체 완료** (2026-06-12). curl 검증 결과 — CREATE 201 / GET 200 / UPDATE 200(dirty checking + updated_at 갱신 확인) / LIST 200(id desc 정렬) / DELETE 204 / 삭제 후 조회 500(Cycle 1 예상 동작, Cycle 2에서 404로) / 빈 title 400.

> 공통 응답(ApiResponse)/예외 처리/페이지네이션은 Cycle 2 범위 — 지금은 DTO를 그대로 반환한다.

### Cycle 2 — 공통 응답/예외/Validation/페이지네이션

- **목표**: API 형식의 일관성 확보. 이후 추가되는 모든 API가 이 틀을 따른다.
- **작업**: `ApiResponse<T>`, `ErrorCode` + `GlobalExceptionHandler`, Bean Validation, `PageResponse<T>` 기반 목록 API.
- **체크포인트**: 성공/실패/검증오류 응답이 모두 동일한 형식이고, 목록 API가 페이지네이션된다.
- **참고**: [02-conventions.md](02-conventions.md)

### Cycle 3 — Swagger (springdoc)

- **목표**: API 문서 자동화.
- **작업**: springdoc 3.x 도입, 기본 정보 설정, local/dev에서만 노출.
- **체크포인트**: `/swagger-ui.html` 에서 전체 API를 확인하고 호출할 수 있다.
- **참고**: [05-observability.md](05-observability.md)

### Cycle 4 — 테스트 환경

- **목표**: 이후 사이클의 안전망. 성능 개선이 동작을 깨지 않음을 보장.
- **작업**: Testcontainers(PostgreSQL) 통합 테스트, 서비스 단위 테스트, 테스트 문서(`docs/post-test.md`) 작성. **동시성 테스트 패턴**(ExecutorService + CountDownLatch) 도입 — Node.js와 달리 멀티스레드에서 터지는 버그(싱글톤 상태, check-then-act, lost update)를 결정적으로 재현하는 틀을 갖춘다.
- **체크포인트**: `./gradlew test` 가 Docker만 있으면 어디서든 통과한다.
- **참고**: [06-testing-quality.md](06-testing-quality.md)

### Cycle 5 — Security + JWT

- **목표**: 인증/인가 골격.
- **작업**: User 도메인(가입/로그인), JWT 발급/검증 필터, 엔드포인트 권한 규칙, 인증 실패도 공통 에러 형식으로 응답.
- **체크포인트**: 토큰 없이 보호된 API 호출 시 401(공통 형식), 토큰으로 호출 시 성공.
- **참고**: [04-security.md](04-security.md)

### Cycle 6 — Logging + Actuator

- **목표**: 관측 기반 마련. **이후 성능 실험의 측정 도구가 된다.**
- **작업**: logback 프로필별 설정, MDC traceId, 요청 로깅, Actuator(health/metrics) 노출, http.server.requests 퍼센타일 설정.
- **체크포인트**: 모든 요청 로그에 traceId가 붙고, `/actuator/metrics` 에서 응답시간 분포를 볼 수 있다.
- **참고**: [05-observability.md](05-observability.md)

### Cycle 7 — 품질 자동화 (Spotless + CI)

- **목표**: 포맷/빌드/테스트 자동화.
- **작업**: Spotless 설정, GitHub Actions에서 빌드+테스트, 배포용 Dockerfile 작성.
- **체크포인트**: PR마다 CI가 돌고, `docker build` 로 실행 가능한 이미지가 나온다.
- **참고**: [06-testing-quality.md](06-testing-quality.md), [01-project-setup.md](01-project-setup.md)

### Cycle 8+ — 성능 실험 사이클 (본 게임)

여기서부터는 "측정 → 가설 → 변경 → 재측정 → 기록"을 반복한다. 실험 기록 방법은 [05-observability.md](05-observability.md)의 실험 노트 템플릿을 따른다.

실험 아이디어 (난이도 순):

1. **N+1 문제 재현과 해결** — 연관관계 추가(Post ↔ Comment) 후 fetch join / `@EntityGraph` / batch size 비교
2. **인덱스 유무 비교** — 검색 API에 인덱스 추가 전/후 `EXPLAIN ANALYZE` 와 응답시간 비교
3. **커넥션 풀 튜닝** — HikariCP pool size를 바꿔가며 부하 테스트 (CPU 코어 수와의 관계 관찰)
4. **가상 스레드 (Java 25)** — `spring.threads.virtual.enabled=true` 전/후 동시 요청 처리량 비교. 블로킹 I/O가 있어야 차이가 보이므로 **RestClient**(Boot 4 표준 블로킹 HTTP 클라이언트, webflux 불필요)로 지연 있는 외부 API 호출을 만들어 실험
5. **캐시 도입** — `@Cacheable`(로컬 **Caffeine**) → Redis 순서로 도입하며 hit ratio와 응답시간 비교. 의존성: `spring-boot-starter-cache` + `com.github.ben-manes.caffeine:caffeine`(BOM 관리), Redis 단계에서 `spring-boot-starter-data-redis` + compose에 redis 서비스 추가. 핵심 관찰: 로컬 vs 분산의 트레이드오프(속도 ↔ 서버 간 공유/무효화)
6. **대량 insert 최적화** — JPA `saveAll` vs JDBC batch vs `SEQUENCE` 전략 전환 비교
7. **DTO 프로젝션** — Entity 전체 조회 vs 인터페이스/record 프로젝션 조회 비교. 동적 쿼리가 필요해지면 **QueryDSL OpenFeign 포크**(`io.github.openfeign.querydsl` — 원본 `com.querydsl` 5.0.0은 2021년 이후 중단, Java 25/Boot 4는 포크 필요) 도입 검토
8. **응답 압축/직렬화** — gzip 압축, Jackson 설정 튜닝
9. **읽기 전용 트랜잭션** — `@Transactional(readOnly = true)` 효과 측정
10. **동시성 버그 재현과 락 전략 비교** — 재고 차감으로 lost update를 동시성 테스트로 재현한 뒤, 원자적 UPDATE / 비관적 락 / 낙관적 락 / synchronized를 차례로 적용해 정합성과 처리량을 비교 ([06-testing-quality.md](06-testing-quality.md)의 동시성 테스트 섹션 참고). 구현은 **전략 패턴**(`StockDecreaseStrategy` 인터페이스 + `Map<String, Strategy>` 주입)으로 교체 가능하게 — 패턴 학습 겸용
11. **도메인 이벤트 분리 (옵저버 패턴)** — `ApplicationEventPublisher` + `@TransactionalEventListener`로 부수 작업(알림 등)을 분리. `@Async` 조합 시 커밋 전/후 실행 시점, 비동기 리스너의 예외 전파, 트랜잭션 경계 문제를 관찰 — 멀티스레드 + 트랜잭션 학습 소재. 참고: Boot 4.1부터 `@Async` 스레드로 **컨텍스트 자동 전파**가 지원되므로, MDC traceId가 비동기 리스너에서 유지되는지 전/후 비교도 관찰 포인트
12. **리프레시 토큰 rotation 레이스** — refresh token rotation 도입 후, 같은 토큰으로 N개 스레드가 동시 갱신을 요청하는 동시성 테스트로 재사용 감지가 정상 세션을 날리는 문제를 재현하고 완화책(선제 갱신, 유예 기간) 비교 ([04-security.md](04-security.md) 연계)
    - **전략 패턴 적용**: 락 구현체들을 `StockDecreaseStrategy` 인터페이스로 추상화하고 `Map<String, Strategy>` 주입으로 갈아끼우며 실험 — 패턴 학습과 성능 비교를 겸한다
    - **프록시 함정 체험**: 같은 클래스 안에서 `this.method()` 호출 시 `@Transactional`이 무시되는 self-invocation 문제를 직접 재현해볼 것 (Spring AOP = 프록시 패턴)
11. **도메인 이벤트 (옵저버 패턴)** — "가입 시 환영 알림" 같은 부수 작업을 `ApplicationEventPublisher` + `@TransactionalEventListener`로 분리. `@Async` 조합 시 커밋 경계와 리스너 실행 시점, 비동기 리스너의 예외 전파를 관찰 — 멀티스레드 + 트랜잭션 경계 학습 소재

## 진행 규칙

- 사이클을 마치면 이 문서의 해당 사이클에 완료 표시(✅)와 날짜를 남긴다.
- 사이클을 진행하며 배운 것은 `docs/notes/cycle-{번호}-{주제}.md` 에 학습 노트로 정리한다. **옵시디언 형식**: YAML frontmatter(title/date/cycle/tags) + 콜아웃(`> [!warning]` 등) + 문서 간 위키링크(`[[00-roadmap]]`).
- 성능 실험 결과는 `docs/perf/` 아래에 실험별 파일로 기록한다.
- 기능 구현 시 테스트 문서는 글로벌 규칙대로 `docs/{feature}-test.md` 에 정리한다.
