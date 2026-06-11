# 06. 테스트 & 품질 자동화

## 테스트 전략

| 종류 | 대상 | 도구 | 범위 |
|---|---|---|---|
| 단위 테스트 | Service 비즈니스 로직 | JUnit 5 + Mockito | 분기/예외가 있는 로직 위주 |
| 통합 테스트 | API 엔드포인트 | `@SpringBootTest` + Testcontainers + MockMvc | **엔드포인트별 핵심 시나리오만** |

글로벌 규칙 적용:

- E2E(통합) 테스트는 의미 있는 단위로만 — 엔드포인트당 성공 1 + 대표 실패 1~2개면 충분. 모든 검증 어노테이션 조합을 테스트하는 식의 과도한 케이스 금지.
- getter/setter, 단순 위임 메서드는 테스트하지 않는다.

## Testcontainers — 진짜 PostgreSQL로 테스트

H2로 테스트하면 PostgreSQL 전용 기능/동작 차이 때문에 통과해도 의미가 약하다. Docker만 있으면 실제 PostgreSQL로 테스트한다.

```kotlin
// 기술별 -test 스타터(webmvc-test, data-jpa-test 등)는 Initializr가 이미 생성 — 01-project-setup.md 참고
// Cycle 4에서 추가하는 것은 Testcontainers 3종:
testImplementation("org.springframework.boot:spring-boot-testcontainers")
testImplementation("org.testcontainers:junit-jupiter")
testImplementation("org.testcontainers:postgresql")
```

> Boot 4 주의: `spring-boot-starter-test` 하나로 끝나던 Boot 3과 달리, 기술별 `-test` 스타터가 슬라이스 테스트(@WebMvcTest, @DataJpaTest)와 MockMvc 자동설정을 제공한다. starter-test 자체는 각 `-test` 스타터에 전이 포함된다.

### 공통 베이스 클래스 + @ServiceConnection

`@ServiceConnection`이 datasource 설정(url/username/password)을 컨테이너에서 자동으로 가져온다. 수동 `@DynamicPropertySource`가 필요 없다.

```java
@SpringBootTest
@AutoConfigureMockMvc
public abstract class IntegrationTestSupport {

    @ServiceConnection
    static final PostgreSQLContainer<?> postgres =
            new PostgreSQLContainer<>("postgres:17-alpine");

    static {
        postgres.start();   // 모든 테스트 클래스가 컨테이너 하나를 공유
    }
}
```

```java
class PostApiTest extends IntegrationTestSupport {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;

    @Test
    void createPost_returns_created_post() throws Exception {
        var request = new CreatePostRequest("title", "content");

        mockMvc.perform(post("/api/posts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.title").value("title"));
    }

    @Test
    void createPost_with_blank_title_returns_400() throws Exception {
        var request = new CreatePostRequest("", "content");

        mockMvc.perform(post("/api/posts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_INPUT"));
    }
}
```

- 테스트 간 데이터 격리: 테스트 클래스/메서드에 `@Transactional`을 붙이면 자동 롤백. 단, 트랜잭션 경계 자체를 검증하는 테스트는 수동 정리.
- Flyway 마이그레이션도 테스트 컨테이너에 그대로 적용되므로 스키마 검증을 겸한다.

### Security가 켜진 뒤의 테스트 (Cycle 5 이후)

```java
// 단위/슬라이스 테스트: 가짜 인증 주입
@Test
@WithMockUser(roles = "USER")
void protected_api_with_user() { ... }

// 통합 테스트: 실제 로그인 → 토큰 사용이 가장 현실적
String token = obtainToken("user@test.com", "password");
mockMvc.perform(get("/api/me").header("Authorization", "Bearer " + token))
        .andExpect(status().isOk());
```

## 테스트 문서 — docs/{feature}-test.md

기능 구현 시 테스트 내역을 정리한다 (글로벌 규칙). 템플릿:

```markdown
# Post 기능 테스트

## 테스트 현황

| 파일 | 테스트 수 | 결과 |
|---|---|---|
| PostServiceTest.java | 4 | ✅ 통과 |
| PostApiTest.java | 5 | ✅ 통과 |

## 테스트 케이스

### PostServiceTest
- 게시글 생성 시 저장된 Entity를 반환한다
- 존재하지 않는 ID 조회 시 POST_NOT_FOUND 예외가 발생한다
- ...

### PostApiTest
- POST /api/posts — 생성 성공 시 공통 응답 형식으로 반환한다
- POST /api/posts — title 공백 시 400 + INVALID_INPUT
- ...

## 커버리지 범위
- 검증 완료: CRUD 핵심 경로, 검증 실패, 404
- 미포함: 동시성, 페이지네이션 경계값 (필요 시 추가)
```

## 동시성 테스트 — Node.js와 다른 지점

Node.js는 싱글 스레드 이벤트 루프라 `await` 경계에서만 인터리빙되지만, Spring은 요청마다 스레드가 붙어 **모든 지점에서 진짜 병렬**이다. 그 차이에서 오는 버그는 부하 테스트로 우연히 발견하는 게 아니라, **동시성 테스트로 의도적으로 재현해서** 잡는다.

### 잡아야 할 버그 유형

| 유형 | 예시 | 검증 불변식 |
|---|---|---|
| 싱글톤 빈의 가변 상태 | `@Service` 인스턴스 필드 카운터/캐시 Map | N회 호출 후 값 == N |
| check-then-act | 중복 검사 후 insert (가입, 닉네임) | 동시 N회 시도 → 성공 정확히 1회 |
| lost update | 재고/포인트 차감, 조회수 증가 | 차감 N회 → 최종값 == 초기값 - N |
| 스레드 불안전 클래스 공유 | `SimpleDateFormat`, `HashMap` 필드 공유 | 동시 호출 시 예외/오염 없음 |
| ThreadLocal 누수 | MDC/SecurityContext 미정리 → 스레드 풀 재사용 시 다른 요청에 샘 | 요청 후 컨텍스트 비어 있음 |

> `@Transactional`은 락이 아니다. 트랜잭션 격리는 상호 배제를 보장하지 않으므로, 트랜잭션 안에서도 lost update는 발생한다.

### 테스트 패턴 — ExecutorService + CountDownLatch

```java
class StockConcurrencyTest extends IntegrationTestSupport {

    @Autowired StockService stockService;
    @Autowired StockRepository stockRepository;

    @Test
    void concurrent_decrease_keeps_consistency() throws InterruptedException {
        Stock stock = stockRepository.save(Stock.create(100L));
        int threadCount = 100;
        ExecutorService executor = Executors.newFixedThreadPool(32);
        CountDownLatch latch = new CountDownLatch(threadCount);

        for (int i = 0; i < threadCount; i++) {
            executor.submit(() -> {
                try {
                    stockService.decrease(stock.getId(), 1L);
                } catch (Exception e) {
                    // expected for optimistic lock conflicts — count if needed
                } finally {
                    latch.countDown();
                }
            });
        }
        latch.await();
        executor.shutdown();

        Stock result = stockRepository.findById(stock.getId()).orElseThrow();
        assertThat(result.getQuantity()).isZero();   // lost update가 있으면 0보다 큼

        stockRepository.deleteAll();   // manual cleanup — see below
    }
}
```

주의사항:

- **테스트 메서드에 `@Transactional`을 붙이지 않는다.** 각 워커 스레드는 자기 트랜잭션으로 돌아야 하고, 데이터가 커밋되어 있어야 서로 볼 수 있다. 롤백 격리가 안 되므로 데이터는 수동 정리한다.
- 실제 PostgreSQL(Testcontainers)에서 돌려야 의미 있다. 락 동작이 DB마다 다르다.
- 검증은 개별 호출 결과가 아니라 **최종 불변식**으로 한다.

### 해결 전략 — 그 자체가 성능 실험 소재

버그를 재현하는 테스트를 먼저 만들고(실패 확인), 전략을 하나씩 적용해 테스트를 통과시키면서 처리량을 비교한다 (로드맵 실험 10번).

| 전략 | 방법 | 특징 |
|---|---|---|
| 원자적 UPDATE | `update stock set qty = qty - 1 where id = ? and qty >= 1` | 가장 단순·빠름. 적용 가능하면 1순위 |
| unique constraint | check-then-act를 DB 제약으로 방어 | 중복 생성류의 정답. 예외를 잡아 공통 에러로 변환 |
| 비관적 락 | `@Lock(PESSIMISTIC_WRITE)` (SELECT FOR UPDATE) | 충돌 잦을 때. 대기 비용 발생 |
| 낙관적 락 | `@Version` + 충돌 시 재시도 | 충돌 드물 때. 재시도 로직 필요 |
| `synchronized` | JVM 레벨 락 | **단일 인스턴스에서만 유효** — 스케일아웃하면 무용. 비교용으로만 |

### 부하 테스트의 역할

부하 테스트(hey/k6, [05-observability.md](05-observability.md))는 동시성 **정합성** 검증 도구가 아니라:

- 성능 측정 (p50/p95/p99)
- 시스템 수준 문제 노출 — 커넥션 풀 고갈, 데드락, 타임아웃, ThreadLocal 누수 같은 "부하 걸려야 보이는" 증상

두 가지는 보완 관계다. 정합성은 동시성 테스트로 결정적으로 잡고, 부하 테스트는 측정과 시스템 거동 관찰에 쓴다.

## Spotless — 포매터

```kotlin
plugins {
    id("com.diffplug.spotless") version "8.6.0"
}

spotless {
    java {
        palantirJavaFormat()        // 4-space indent, Java 친화적
        removeUnusedImports()
        formatAnnotations()
    }
    kotlinGradle {
        ktlint()                    // build.gradle.kts 포맷
    }
}
```

```bash
./gradlew spotlessApply    # 포맷 적용
./gradlew spotlessCheck    # 검사만 (CI에서 사용)
```

- 커밋 전 `spotlessApply` 습관화. CI의 `check` 태스크에 `spotlessCheck`가 자동 포함된다.

## GitHub Actions CI

`.github/workflows/ci.yml`:

```yaml
name: CI

on:
  pull_request:
  push:
    branches: [main]

jobs:
  build:
    runs-on: ubuntu-latest    # Docker 내장 — Testcontainers 그대로 동작
    steps:
      - uses: actions/checkout@v4

      - uses: actions/setup-java@v4
        with:
          distribution: temurin
          java-version: '25'

      - uses: gradle/actions/setup-gradle@v4   # Gradle 캐시 자동 관리

      - name: Build and test
        run: ./gradlew build    # compile + spotlessCheck + test
```

- `ubuntu-latest` 러너에는 Docker가 있어 Testcontainers 통합 테스트가 추가 설정 없이 돈다.
- 빌드 실패 원인을 빨리 찾도록 `build` 하나로 묶는다. 느려지면 test 분리/병렬화는 그때 한다.

## 품질 체크리스트 (사이클 종료 시)

- [ ] `./gradlew build` 통과 (포맷 + 테스트 포함)
- [ ] 새 API에 통합 테스트(성공 1 + 대표 실패 1) 존재
- [ ] `docs/{feature}-test.md` 갱신
- [ ] 의미 있는 단위로 커밋 분리 (`feat:`, `test:`, `docs:` — 한국어 설명)
