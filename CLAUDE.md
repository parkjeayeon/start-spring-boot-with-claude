# Spring Boot Playground

간단한 게시판 로직 위에서 **한 사이클씩 인프라/기능을 추가하며 성능을 측정·개선하는 실험용 프로젝트**.
로직 복잡도는 최소로 유지하고, 변경은 사이클 단위(변인 1개)로 진행한다.

## 기술 스택

Java 25 · Spring Boot 4.1.x · Gradle Wrapper(Kotlin DSL) · PostgreSQL 17(Docker) · JPA + Flyway · springdoc 3.0.x · Spring Security 7 + JJWT 0.13.0 · MapStruct 1.6.3 · Testcontainers · Spotless 8.6.0

> Boot 3 → 4 전환기 주의: springdoc은 3.x(2.x는 Boot 3용), Security는 람다 DSL만 지원, 웹 스타터는 `spring-boot-starter-webmvc`.

## 문서 (작업 전 해당 문서 확인)

| 문서 | 내용 |
|---|---|
| [docs/00-roadmap.md](docs/00-roadmap.md) | 사이클 로드맵, 성능 실험 아이디어, 진행 규칙 |
| [docs/01-project-setup.md](docs/01-project-setup.md) | 프로젝트 생성, Gradle, 프로필, Docker |
| [docs/02-conventions.md](docs/02-conventions.md) | 패키지 구조, 공통 응답/예외, 페이지네이션 |
| [docs/03-data.md](docs/03-data.md) | JPA 설정, Entity 규칙, Flyway |
| [docs/04-security.md](docs/04-security.md) | Security + JWT |
| [docs/05-observability.md](docs/05-observability.md) | Logging, Actuator, Swagger, 성능 측정 |
| [docs/06-testing-quality.md](docs/06-testing-quality.md) | 테스트, Spotless, CI |
| `docs/notes/` | 사이클별 학습 노트 (옵시디언 형식) |
| `docs/perf/` | 성능 실험 기록 (실험 시작 후 생성) |
| `playground/src/.../README.md` | 코드 폴더별 어노테이션·플로우 해설 (NestJS/Python 대응 포함) — 새 폴더 추가 시 같이 작성 |

## 핵심 컨벤션 요약

- **패키지**: 도메인 기반 (`domain/post/`, `global/`) — 레이어 최상위 분리 금지
- **레이어**: Controller(DTO만, @Valid) → Service(@Transactional, 비즈니스 로직) → Repository
- **응답**: 모든 API는 `ApiResponse<T>` envelope, 예외는 `ErrorCode` + `BusinessException` + `GlobalExceptionHandler`
- **목록 API**: 반드시 `Pageable` + `PageResponse<T>` (Page 직접 노출 금지)
- **DTO**: record 사용 (Lombok 금지), 요청/응답 분리. Entity → DTO는 MapStruct
- **Lombok**: 기계적 보일러플레이트만 — `@Getter`/`@NoArgsConstructor`(Entity), `@RequiredArgsConstructor`(DI), `@Slf4j`. **`@Data`/`@Setter`/`@ToString`/`@Builder` 금지** — 기준은 docs/02 참고
- **Entity**: Setter 금지, `@NoArgsConstructor(PROTECTED)`, 연관관계는 전부 LAZY
- **스키마**: Flyway만으로 변경 (`V{n}__{snake_case}.sql`), `ddl-auto: validate` 고정, 적용된 마이그레이션 수정 금지
- **테스트**: 통합 테스트는 Testcontainers(PostgreSQL), 엔드포인트별 핵심 시나리오만. 기능 구현 시 `docs/{feature}-test.md` 작성
- **동시성**: 공유 상태를 다루는 로직(차감, 중복 검사 등)은 동시성 테스트(ExecutorService + CountDownLatch, `@Transactional` 금지) 필수 — docs/06 참고
- **성능 실험**: 측정(전) → 변경 → 측정(후) → `docs/perf/{번호}-{주제}.md` 기록. 워밍업 후 p50/p95/p99 기준

## 자주 쓰는 명령

```bash
./gradlew bootRun            # local 프로필로 실행 (Docker Compose DB 자동 기동)
./gradlew build              # 빌드 + 포맷 검사 + 테스트
./gradlew spotlessApply      # 포맷 적용
docker compose down -v       # 로컬 DB 초기화
```
