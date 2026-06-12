# global/config — 설정 클래스 모음

## JpaConfig.java

```java
@Configuration          // ①
@EnableJpaAuditing      // ②
public class JpaConfig {
}
```

| | 어노테이션 | 하는 일 | NestJS 비유 |
|---|---|---|---|
| ① | `@Configuration` | "이 클래스는 설정 담당 빈이다" — 컴포넌트 스캔이 주워가는 건 `@Service`와 같지만, 의미상 '기능 스위치/빈 정의를 모아두는 곳' | `@Module()` 데코레이터의 설정 부분 |
| ② | `@EnableJpaAuditing` | JPA Auditing 기능의 **전원 스위치** — 이게 있어야 `@CreatedDate`/`@LastModifiedDate`([global/common](../common/README.md))가 동작 | `TypeOrmModule.forRoot({...})`에 옵션 켜는 것 |

몸통이 비어 있는 이유: 지금은 "Auditing 켜기" 스위치 역할만 하기 때문. 클래스 자체가 어노테이션을 붙일 자리로 존재한다.

### `@Enable~` 패턴

Spring에는 이런 전원 스위치 어노테이션이 일가족으로 있다. 기능이 의존성에 들어 있어도 스위치를 켜야 동작하는 것들:

| 스위치 | 켜는 기능 | 등장 시점 |
|---|---|---|
| `@EnableJpaAuditing` | created_at/updated_at 자동 기록 | 지금 |
| `@EnableScheduling` | `@Scheduled` 크론 잡 | 스케줄러 쓸 때 |
| `@EnableAsync` | `@Async` 비동기 메서드 | 도메인 이벤트 실험 (로드맵 11) |
| `@EnableWebSecurity` | Security 필터 체인 | Cycle 5 |
| `@EnableCaching` | `@Cacheable` 캐시 | 캐시 실험 (로드맵 5) |

NestJS로 치면 `ScheduleModule.forRoot()`, `CacheModule.register()`처럼 모듈을 imports에 넣어야 기능이 켜지는 것과 같은 개념이다.

### 왜 메인 클래스에 안 붙이고 별도 클래스를 만드나

`@EnableJpaAuditing`을 `PlaygroundApplication`에 붙여도 동작한다. 분리하는 이유는 테스트 때문 — `@WebMvcTest` 같은 슬라이스 테스트는 메인 클래스의 설정을 끌고 오는데, 거기에 JPA 스위치가 붙어 있으면 "JPA 없는 웹 슬라이스 테스트"가 JPA를 요구하며 깨진다. 설정을 주제별 클래스로 나누면 필요한 것만 골라 로드할 수 있다.

> 앞으로 이 폴더에 추가될 것: `SecurityConfig`(Cycle 5), `SwaggerConfig`(Cycle 3) 등.
