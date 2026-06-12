# 01. 프로젝트 세팅

## 사전 준비

| 항목 | 확인 방법 | 비고 |
|---|---|---|
| Java 25 | `java -version` | 로컬에 OpenJDK 25 설치 확인됨 (`/usr/bin/java`) |
| Docker | `docker info` | PostgreSQL 컨테이너 실행용 |
| Gradle | 설치 불필요 | Initializr가 생성하는 **Gradle Wrapper**(`./gradlew`) 사용. Java 25에서 데몬 실행은 **Gradle 9.1+** 필요 (wrapper 9.5.x면 OK) |
| IntelliJ IDEA | **2025.2 이상** | 구버전(예: 2024.3)은 Java 25/Gradle 9를 몰라 "호환되는 최대 Gradle JVM 버전은 23" 오류로 sync 실패 — 프로젝트가 아니라 IDE 문제 |

## 프로젝트 생성 (Spring Initializr)

[start.spring.io](https://start.spring.io) 에서 생성한다.

| 설정 | 값 |
|---|---|
| Project | Gradle - Kotlin |
| Language | Java |
| Spring Boot | 4.1.x (최신 안정 — 4.1.0, 2026-06-10 릴리스) |
| Group | `com.example` (원하는 도메인으로) |
| Artifact | `playground` |
| Packaging | Jar |
| Java | 25 |

**Cycle 0에서 선택할 Dependencies** (나머지는 사이클 진행하며 수동 추가):

- Spring Web MVC
- Spring Data JPA
- PostgreSQL Driver
- Validation
- Lombok
- Docker Compose Support
- Flyway Migration (Cycle 1에서 써도 미리 받아두면 편함)

CLI로 생성하려면:

```bash
curl https://start.spring.io/starter.tgz \
  -d type=gradle-project-kotlin \
  -d language=java \
  -d javaVersion=25 \
  -d groupId=com.example \
  -d artifactId=playground \
  -d name=playground \
  -d dependencies=web,data-jpa,postgresql,validation,lombok,docker-compose,flyway \
  | tar -xzf - -C .
```

> dependency ID가 버전에 따라 다를 수 있다. 정확한 ID 목록은 `curl https://start.spring.io/metadata/client | jq` 로 확인.

## build.gradle.kts (최종 형태 예시)

사이클을 다 돌고 났을 때의 모습. **처음부터 다 넣지 말고 사이클마다 추가**한다.

```kotlin
plugins {
    java
    id("org.springframework.boot") version "4.1.0"
    id("io.spring.dependency-management") version "1.1.7"
    id("com.diffplug.spotless") version "8.6.0"          // Cycle 7
}

group = "com.example"
version = "0.0.1-SNAPSHOT"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

repositories {
    mavenCentral()
}

dependencies {
    // Cycle 0 — core
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    runtimeOnly("org.postgresql:postgresql")
    developmentOnly("org.springframework.boot:spring-boot-docker-compose")

    // Lombok
    compileOnly("org.projectlombok:lombok")
    annotationProcessor("org.projectlombok:lombok")

    // Cycle 1 — Flyway
    // Boot 4 모듈화: 자동설정이 spring-boot-flyway 모듈로 분리됨 — flyway-core만 넣으면 동작 안 함, 스타터 필수
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    implementation("org.flywaydb:flyway-database-postgresql")   // DB별 모듈은 여전히 별도
    testImplementation("org.springframework.boot:spring-boot-starter-flyway-test")

    // Cycle 1 — MapStruct
    implementation("org.mapstruct:mapstruct:1.6.3")
    annotationProcessor("org.mapstruct:mapstruct-processor:1.6.3")
    // Lombok과 함께 쓸 때 필수: Lombok이 먼저 처리되도록 바인딩
    annotationProcessor("org.projectlombok:lombok-mapstruct-binding:0.2.0")

    // Cycle 3 — Swagger
    implementation("org.springdoc:springdoc-openapi-starter-webmvc-ui:3.0.3")

    // Cycle 5 — Security + JWT
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("io.jsonwebtoken:jjwt-api:0.13.0")
    runtimeOnly("io.jsonwebtoken:jjwt-impl:0.13.0")
    runtimeOnly("io.jsonwebtoken:jjwt-jackson:0.13.0")

    // Cycle 6 — Actuator
    implementation("org.springframework.boot:spring-boot-starter-actuator")

    // Test — Boot 4는 기술별 -test 스타터로 모듈화 (Initializr가 생성).
    // 각 스타터가 starter-test(JUnit/AssertJ/Mockito)를 전이 포함하므로 starter-test 별도 추가 불필요
    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")      // MockMvc, @WebMvcTest
    testImplementation("org.springframework.boot:spring-boot-starter-data-jpa-test")    // @DataJpaTest
    testImplementation("org.springframework.boot:spring-boot-starter-validation-test")
    testCompileOnly("org.projectlombok:lombok")
    testAnnotationProcessor("org.projectlombok:lombok")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")

    // Cycle 4 — Testcontainers (수동 추가)
    testImplementation("org.springframework.boot:spring-boot-testcontainers")
    testImplementation("org.testcontainers:junit-jupiter")
    testImplementation("org.testcontainers:postgresql")
    testImplementation("org.springframework.security:spring-security-test")  // Cycle 5 이후
}

tasks.withType<Test> {
    useJUnitPlatform()
}

// Cycle 7 — Spotless (설정 상세는 06-testing-quality.md)
spotless {
    java {
        palantirJavaFormat()
        removeUnusedImports()
    }
}
```

주의:

- **Boot 4부터 웹 스타터 이름이 `spring-boot-starter-webmvc`** 다 (`-web`도 당분간 동작하지만 새 이름 사용).
- Flyway, Testcontainers, PostgreSQL 드라이버는 **Boot BOM이 버전을 관리**하므로 버전을 적지 않는다. 버전을 직접 적는 것은 BOM 밖의 라이브러리(springdoc, JJWT, MapStruct)뿐.
- `annotationProcessor` 순서: Lombok → lombok-mapstruct-binding → MapStruct 순으로 두면 충돌이 없다.

## 환경별 프로필 구성

`src/main/resources/` 아래에 프로필별로 분리한다.

```
application.yml          # 공통 설정 + 기본 프로필 지정
application-local.yml    # 로컬 개발 (Docker Compose DB)
application-dev.yml      # 개발 서버
application-prod.yml     # 운영
```

### application.yml (공통)

```yaml
spring:
  application:
    name: playground
  profiles:
    default: local            # 프로필 미지정 시 local
  jpa:
    open-in-view: false       # 이유는 03-data.md 참고
    hibernate:
      ddl-auto: validate

server:
  shutdown: graceful
```

### application-local.yml

```yaml
spring:
  datasource:
    url: jdbc:postgresql://localhost:5432/playground
    username: playground
    password: playground

logging:
  level:
    org.hibernate.SQL: debug   # 로컬에서만 SQL 로그
```

### application-prod.yml

```yaml
spring:
  datasource:
    url: ${DB_URL}
    username: ${DB_USERNAME}
    password: ${DB_PASSWORD}
```

원칙:

- **시크릿은 yml에 적지 않는다.** prod는 전부 환경변수 치환(`${...}`)으로 받는다. local의 비밀번호는 로컬 Docker 전용이므로 커밋해도 무방.
- 공통은 `application.yml`, 차이 나는 값만 프로필 파일에 둔다. 프로필 파일 간 중복이 생기면 공통으로 끌어올린다.

## 로컬 DB — Docker Compose

Initializr에서 Docker Compose Support를 선택하면 `compose.yaml`이 생성된다. 직접 만들 경우:

```yaml
# compose.yaml (프로젝트 루트)
services:
  postgres:
    image: postgres:17-alpine
    environment:
      POSTGRES_DB: playground
      POSTGRES_USER: playground
      POSTGRES_PASSWORD: playground
    ports:
      - "5432:5432"
    volumes:
      - postgres-data:/var/lib/postgresql/data

volumes:
  postgres-data:
```

`spring-boot-docker-compose` 의존성이 있으면 **`bootRun` 시 컨테이너를 자동으로 띄우고 datasource도 자동 연결**된다. 이 경우 local의 datasource 설정조차 생략 가능하다. 수동으로 관리하려면 `docker compose up -d`.

## 실행

```bash
./gradlew bootRun                                          # default = local 프로필
./gradlew bootRun --args='--spring.profiles.active=dev'    # 프로필 지정
./gradlew build                                            # 빌드 + 테스트
```

## 배포용 Dockerfile (Cycle 7)

Boot의 layered jar를 활용한 멀티 스테이지 빌드. 레이어 분리로 의존성 캐시가 살아 재빌드가 빠르다.

```dockerfile
# syntax=docker/dockerfile:1
FROM eclipse-temurin:25-jdk AS build
WORKDIR /app
COPY gradlew settings.gradle.kts build.gradle.kts ./
COPY gradle gradle
RUN ./gradlew dependencies --no-daemon || true   # 의존성 레이어 캐시
COPY src src
RUN ./gradlew bootJar --no-daemon

FROM eclipse-temurin:25-jre AS layers
WORKDIR /app
COPY --from=build /app/build/libs/*.jar app.jar
RUN java -Djarmode=tools -jar app.jar extract --layers --destination extracted

FROM eclipse-temurin:25-jre
WORKDIR /app
COPY --from=layers /app/extracted/dependencies/ ./
COPY --from=layers /app/extracted/spring-boot-loader/ ./
COPY --from=layers /app/extracted/snapshot-dependencies/ ./
COPY --from=layers /app/extracted/application/ ./
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
```

```bash
docker build -t playground .
docker run -p 8080:8080 -e SPRING_PROFILES_ACTIVE=prod \
  -e DB_URL=... -e DB_USERNAME=... -e DB_PASSWORD=... playground
```
