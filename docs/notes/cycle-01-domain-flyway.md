---
title: "Cycle 0~1 학습 노트 — 도메인 + Flyway"
date: 2026-06-12
cycle: 1
range: "Cycle 0(골격) + Cycle 1의 1~4단계(마이그레이션, 엔티티)"
tags:
  - spring-boot
  - jpa
  - flyway
  - persistence-context
  - learning-note
---

# Cycle 0~1 학습 노트 — 도메인 + Flyway

## 1. Flyway의 동작 원리

### 필요한 것은 DataSource뿐

Flyway는 JPA와 무관하다. 동작 조건은 셋뿐:

1. 의존성 — `spring-boot-starter-flyway` + `flyway-database-postgresql`
2. DataSource
3. `db/migration/` 폴더의 마이그레이션 파일

JPA 설정이 없어도 Flyway는 돈다.

### 기동 순서 — Boot가 보장한다

```
DataSource 생성
  → Flyway migrate          ← 새 버전 적용 + flyway_schema_history 기록
    → Hibernate 초기화       ← ddl-auto: validate가 여기서 스키마와 엔티티 대조
```

"스키마를 만든 뒤 검증한다"는 전략이 성립하는 이유. 이 순서는 Boot 자동설정에 내장되어 있다.

### flyway_schema_history — DB 안의 장부

Flyway는 적용 이력을 **대상 DB 자체에 테이블로** 저장한다 (Prisma의 `_prisma_migrations`와 동일한 개념). 기동 때마다 이 장부와 폴더의 파일을 대조해서 없는 버전만 실행하므로, 재시작 100번 해도 V1은 한 번만 적용된다.

```bash
docker compose exec postgres psql -U playground -d playground \
  -c "select installed_rank, version, description, checksum, success from flyway_schema_history;"
```

> [!warning] checksum — 적용된 파일은 수정 금지
> `checksum` = 파일 내용의 해시. 적용된 파일을 한 글자라도 고치면 체크섬 불일치로 **기동 실패**. 잘못 만들었으면 새 버전(V2, V3…)으로 고친다.

> [!tip] 로컬 스키마 리셋
> `docker compose down -v` 로 볼륨을 날리면 장부도 사라져서 다음 기동 때 V1부터 전부 재적용된다.

> [!note] 폴더가 먼저
> `db/migration` 폴더가 아예 없으면 기동 실패 (`check-location` 기본 true) → 폴더 + V1을 먼저 만들고 기동하는 순서가 맞다.

### 스키마 변경은 항상 2단계

스키마의 진실의 원천은 SQL이고, 엔티티는 "그 테이블을 자바에서 어떻게 다룰지"의 매핑 선언일 뿐이다 (validate 모드에서 엔티티는 아무것도 생성하지 않는다).

```
1. V{n}__*.sql 작성            ← DB 변경
2. 엔티티 필드 추가/수정         ← 자바 변경
3. 기동 → validate가 일치 검증   ← 한쪽만 하면 여기서 기동 실패로 잡힘
```

> [!note] Prisma와 방향이 반대
> Prisma는 schema.prisma에서 SQL을 **생성**하지만, JPA 진영은 SQL이 원천이고 엔티티를 손으로 맞춘다. `ddl-auto: update`가 신뢰 불가라서 정착한 관행 — 상세는 [[03-data]] 참고.

## 2. 영속성 컨텍스트 — JPA의 핵심 멘탈 모델

`Post.create()`, `post.update()` 같은 엔티티 메서드는 **메모리의 자바 객체만 바꾼다.** DB 반영은 영속성 컨텍스트가 트랜잭션 커밋 시점에 한다.

```java
@Transactional
public void updatePost(Long id, ...) {
    Post post = postRepository.findById(id).orElseThrow(); // 조회 → 관리 상태 + 스냅샷 저장
    post.update(title, content);                           // 메모리만 변경
    // save() 호출 없음!
}   // 커밋 직전 flush: 스냅샷과 비교(더티 체킹) → 달라진 필드로 UPDATE 자동 실행
```

| ORM | 수정 반영 |
|---|---|
| Prisma | `update()` 호출 즉시 쿼리 |
| TypeORM | 수정 후 `save()` 명시 호출 |
| JPA | 수정만 하면 커밋 때 자동 (save 불필요) |

> [!warning] @Transactional 없이 수정하면 조용히 무시된다
> 트랜잭션 밖 엔티티는 추적이 끊긴 준영속 상태 — 에러도 없이 SQL이 안 나간다. Service에 `@Transactional`을 박는 컨벤션의 이유.

- `readOnly = true` 는 스냅샷 저장/더티 체킹을 생략한다 → 조회 성능 이득 (로드맵 실험 9에서 실측 예정 — [[00-roadmap]])
- IDENTITY 전략은 예외적으로 `save()` 시점에 INSERT가 즉시 나간다 (DB가 만든 ID를 받아야 해서). batch insert가 안 되는 이유이기도 하다.

> [!tip] 체화하는 법
> SQL이 **언제** 찍히는지 로그로 관찰하라 — 메서드 호출 시점이 아니라 커밋 시점에 찍힌다. (`logging.level.org.hibernate.SQL: debug`)

## 3. 엔티티 설계에서 배운 것

### 직렬화(toDict)는 엔티티 책임이 아니다

Python의 `toDict`에 해당하는 일은 엔티티 메서드가 아니라 변환 레이어가 한다:

```
Post ──(PostMapper/MapStruct, Service에서)──→ PostResponse(record) ──(Jackson, 자동)──→ JSON
```

엔티티를 Controller에서 직접 반환하면: lazy 프록시 직렬화 실패(`open-in-view: false`면 100%), 양방향 무한 재귀, 민감 필드 노출. "Controller는 엔티티를 모른다" 규칙([[02-conventions]])이 이를 막는다.

| 엔티티에 둬도 되는 것 | 두면 안 되는 것 |
|---|---|
| 도메인 행위 (`update()`, `publish()`) | `toDict()` / `toResponse()` — 표현 관심사 |
| 불변식 검증 | Lombok `@ToString` / `@EqualsAndHashCode` — lazy 필드를 건드려 N+1/예외 유발 |

> [!failure] 실수 회고: updatedAt에 updatable = false
> `createdAt`의 어노테이션을 복사하면서 `updatable = false`까지 따라왔다. 이러면 `@LastModifiedDate`가 값을 바꿔도 UPDATE 문에서 컬럼이 제외되어 **updated_at이 영원히 생성 시각으로 남는다.** 에러 없이 틀린 데이터가 쌓이는 류의 버그. `updatable = false`는 createdAt에만.

## 4. 어노테이션 모듈 구분 — 같은 이름, 다른 패키지

### 층위

| 모듈 | 정체 | NestJS 대응 | Python 대응 |
|---|---|---|---|
| `jakarta.persistence.*` | JPA **표준 스펙** (Hibernate가 구현) | TypeORM 코어 데코레이터 | SQLAlchemy `Column` |
| `org.springframework.data.annotation.*` | Spring Data **Commons** (모든 저장소 공용) | `@CreateDateColumn` 류 | `auto_now_add` 류 |
| `org.springframework.data.jpa.*` | Spring Data **JPA** (JPA 위 편의 레이어) | `@nestjs/typeorm` 통합 | Django `objects` 매니저 |
| `lombok.*` | 컴파일 타임 코드 생성 | (대응 없음) | `dataclasses` |

### 자동완성 함정 — 선택 규칙

| 어노테이션 | 함정 | 정답 |
|---|---|---|
| `@Id` | `org.springframework.data.annotation.Id` (Mongo/JDBC용)를 고르면 매핑이 깨짐 | **jakarta.persistence** |
| `@Table` | Spring Data JDBC에 동명 존재 | **jakarta.persistence** |
| `@Transactional` | `jakarta.transaction`에 동명 존재 | **org.springframework.transaction.annotation** (기능 더 많음) |
| `@CreatedDate` / `@LastModifiedDate` | — | **org.springframework.data.annotation** |

> [!tip] 한 줄 규칙
> **엔티티 매핑은 jakarta, 감사는 spring data, 트랜잭션은 springframework.** 동작이 이상하면 import부터 의심.

## 5. JPA 설정에서 배운 것 (레거시 설정 반면교사)

| 레거시 관행 | 문제 | 우리 선택 |
|---|---|---|
| `ddl-auto: update` | Hibernate가 DDL을 임의 실행 — 컬럼 rename 시 고아 컬럼, 이력 없음 | `validate` + Flyway |
| `show-sql: true` | 로거가 아닌 **System.out** 출력 — 프로필 제어 불가 | `logging.level.org.hibernate.SQL: debug` (local만) |
| `spring.jpa.hibernate.jdbc.time_zone` | **조용히 무시됨** — Hibernate 속성은 `spring.jpa.properties.hibernate.` 아래여야 전달됨 | yml 위치 항상 확인 (오타·위치 오류는 에러가 안 남) |
| `database-platform` 지정 | Hibernate 6부터 자동 감지, 지정 불필요 | 생략 |
| `open-in-view: true` (기본값) | 커넥션을 응답 직렬화까지 점유 → 풀 고갈 | `false` 고정 |

## 다음 (5~9단계)

Repository → DTO/Mapper(MapStruct 의존성 추가 필요) → Service → Controller → curl 검증.
변환 흐름(엔티티 → DTO → JSON)을 직접 구현하면서 3장의 내용을 체감하는 단계. 진행 체크리스트는 [[00-roadmap]] 참고.
