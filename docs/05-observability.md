# 05. 관측성 — Logging, Actuator, Swagger, 성능 측정

이 문서의 도구들이 **성능 실험 사이클의 측정 장비**다. Cycle 6에서 세팅하고, Cycle 8+의 모든 실험은 여기서 정의한 방법으로 측정/기록한다.

## Logging

### 로그 레벨 운용

| 레벨 | 용도 |
|---|---|
| `error` | 즉시 확인이 필요한 실패 (5xx, 외부 연동 실패) |
| `warn` | 동작은 하지만 비정상 신호 (재시도, 폴백, 느린 쿼리) |
| `info` | 비즈니스 이벤트 (가입, 로그인, 주요 상태 변경) |
| `debug` | 개발용 상세 (SQL, 파라미터) — local/dev에서만 |

프로필별 설정은 yml로 충분하다:

```yaml
# application-local.yml
logging:
  level:
    org.hibernate.SQL: debug                # 실행 SQL
    org.hibernate.orm.jdbc.bind: trace      # 바인딩 파라미터

# application-prod.yml
logging:
  level:
    root: info
```

### MDC traceId — 요청 추적

요청마다 ID를 발급해 모든 로그 라인에 붙인다. 동시 요청이 섞여도 한 요청의 로그를 추적할 수 있다.

```java
@Component
public class TraceIdFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        MDC.put("traceId", UUID.randomUUID().toString().substring(0, 8));
        try {
            filterChain.doFilter(request, response);
        } finally {
            MDC.clear();
        }
    }
}
```

```yaml
# application.yml — 로그 패턴에 traceId 포함
logging:
  pattern:
    console: "%d{HH:mm:ss.SSS} [%thread] [%X{traceId:-}] %-5level %logger{36} - %msg%n"
```

### 요청/응답 로깅

요청 단위 요약 로그(method, uri, status, 소요시간)는 위 필터를 확장해 직접 남기는 것이 가장 단순하다:

```java
long start = System.currentTimeMillis();
try {
    filterChain.doFilter(request, response);
} finally {
    long elapsed = System.currentTimeMillis() - start;
    log.info("{} {} -> {} ({}ms)", request.getMethod(), request.getRequestURI(),
            response.getStatus(), elapsed);
    MDC.clear();
}
```

> 운영에서 JSON 구조화 로깅이 필요해지면 Boot 내장 `logging.structured.format.console=ecs` (Boot 3.4+) 를 켜면 된다. 장난감 프로젝트 단계에서는 불필요.

## Actuator

```kotlin
implementation("org.springframework.boot:spring-boot-starter-actuator")
```

```yaml
# application.yml
management:
  endpoints:
    web:
      exposure:
        include: health, info, metrics
  endpoint:
    health:
      show-details: when-authorized

# 응답시간 퍼센타일 — 성능 실험의 핵심 지표
  metrics:
    distribution:
      percentiles-histogram:
        http.server.requests: true
```

- 노출 엔드포인트는 **명시적 화이트리스트**로만. `include: "*"` 금지 (env, heapdump 등 민감 정보).
- `/actuator/health`는 permitAll, 나머지는 인증 필요 ([04-security.md](04-security.md) 참고).

### 메트릭 보는 법

```bash
# HTTP 응답시간 분포 (count, max, percentile)
curl -s localhost:8080/actuator/metrics/http.server.requests?tag=uri:/api/posts | jq

# 커넥션 풀 상태 (튜닝 실험 시 핵심)
curl -s localhost:8080/actuator/metrics/hikaricp.connections.active | jq
curl -s localhost:8080/actuator/metrics/hikaricp.connections.pending | jq

# JVM
curl -s localhost:8080/actuator/metrics/jvm.memory.used | jq
```

> 실험이 본격화되면 `micrometer-registry-prometheus` + Grafana로 시계열을 쌓는 단계로 확장할 수 있다. 초기에는 curl + 부하 도구 리포트로 충분.

## Swagger (springdoc-openapi)

```kotlin
implementation("org.springdoc:springdoc-openapi-starter-webmvc-ui:3.0.3")
```

> **버전 주의**: Boot 4에는 springdoc **3.x**. 검색하면 나오는 2.8.x는 Boot 3용이다.

```java
@Configuration
public class SwaggerConfig {

    @Bean
    public OpenAPI openAPI() {
        String jwt = "bearerAuth";
        return new OpenAPI()
                .info(new Info().title("Playground API").version("v1"))
                .addSecurityItem(new SecurityRequirement().addList(jwt))
                .components(new Components().addSecuritySchemes(jwt,
                        new SecurityScheme()
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("JWT")));
    }
}
```

```yaml
# application-prod.yml — 운영에서는 비활성화
springdoc:
  api-docs:
    enabled: false
  swagger-ui:
    enabled: false
```

- 접속: `http://localhost:8080/swagger-ui.html`
- SecurityScheme 설정으로 Swagger UI의 Authorize 버튼에 JWT를 넣어 보호된 API를 바로 테스트할 수 있다.
- DTO가 record + Bean Validation이면 스키마 대부분이 자동 생성된다. `@Operation(summary = "...")` 정도만 Controller에 추가.

## 성능 측정 방법

### SQL 측정 — p6spy

`org.hibernate.SQL: debug`는 파라미터가 따로 찍히고 실행 시간이 없다. p6spy는 **실제 바인딩된 SQL + 실행 시간**을 한 줄로 보여줘 쿼리 단위 측정에 적합하다.

```kotlin
// local/dev 전용 — 운영에는 절대 포함하지 않는다 (프록시 오버헤드)
developmentOnly("com.github.gavlyukovskiy:p6spy-spring-boot-starter:<version>")
```

> **버전 주의**: 1.9.0은 Boot 3용. 도입 시점에 Boot 4 호환 버전을 확인할 것.
> 호환 버전이 없으면 대안: Hibernate 내장 슬로우 쿼리 로그
> `spring.jpa.properties.hibernate.session.events.log.LOG_QUERIES_SLOWER_THAN_MS: 100`

datasource를 프록시로 감싸는 방식이라 의존성만 넣으면 동작한다. 실험 노트에 쿼리 실행 시간을 기록할 때 이 출력을 사용한다.

### 부하 도구

가볍게는 [hey](https://github.com/rakyll/hey), 시나리오가 필요하면 [k6](https://k6.io).

```bash
brew install hey k6

# hey — 단일 엔드포인트 빠른 측정 (동시 50, 총 10000 요청)
hey -n 10000 -c 50 http://localhost:8080/api/posts

# k6 — 시나리오 기반
k6 run script.js
```

```javascript
// script.js — k6 최소 예시
import http from 'k6/http';

export const options = {
  vus: 50,           // virtual users
  duration: '30s',
};

export default function () {
  http.get('http://localhost:8080/api/posts?page=0&size=20');
}
```

### 측정 규칙

1. **워밍업 후 측정한다.** JIT 컴파일 때문에 첫 1~2회 결과는 버린다.
2. **같은 조건으로 전/후를 잰다.** 데이터 양, 동시성, 머신 상태를 고정.
3. **평균이 아니라 p50/p95/p99를 본다.** hey와 k6 모두 분포를 출력한다.
4. DB 쿼리 비교는 `EXPLAIN ANALYZE`를 함께 기록한다.

```sql
explain analyze select * from post where title like '%keyword%';
```

### 실험 노트 — docs/perf/

실험마다 `docs/perf/{번호}-{주제}.md` 로 기록한다.

```markdown
# perf-01: 검색 API 인덱스 추가

## 가설
title 검색에 인덱스가 없어 풀스캔 — 인덱스 추가 시 p95 50% 개선 예상

## 환경
- 데이터: post 100만 건 (시드 스크립트: V900__seed.sql)
- 부하: hey -n 10000 -c 50
- 측정일: 2026-06-15

## 결과
| 지표 | before | after |
|---|---|---|
| p50 | 120ms | 8ms |
| p95 | 450ms | 21ms |
| p99 | 800ms | 35ms |

EXPLAIN: Seq Scan (cost=...) → Index Scan (cost=...)

## 결론
- ...
- 부작용/트레이드오프: 쓰기 시 인덱스 유지 비용, ...
```
