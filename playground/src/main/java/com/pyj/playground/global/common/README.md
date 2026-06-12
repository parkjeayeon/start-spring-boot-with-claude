# global/common — 모든 도메인이 공유하는 것들

## BaseTimeEntity.java — created_at/updated_at 자동 기록

모든 엔티티에 created_at/updated_at 필드를 복붙하는 대신, 이 클래스를 상속하면 자동으로 따라오고 **값도 자동으로 채워진다.**

```java
@Getter
@MappedSuperclass                                    // ①
@EntityListeners(AuditingEntityListener.class)       // ②
public abstract class BaseTimeEntity {

    @CreatedDate                                     // ③
    @Column(updatable = false, nullable = false)     // ④
    private LocalDateTime createdAt;

    @LastModifiedDate                                // ⑤
    @Column(nullable = false)
    private LocalDateTime updatedAt;
}
```

| | 어노테이션 | 하는 일 | NestJS(TypeORM) | Python |
|---|---|---|---|---|
| ① | `@MappedSuperclass` | "나는 테이블이 아니다. 상속하는 엔티티에 **필드만 물려준다**" — base_time_entity 테이블은 안 생기고, post 테이블에 created_at/updated_at 컬럼이 생기는 이유 | 추상 엔티티 상속 | SQLAlchemy mixin 클래스 |
| ② | `@EntityListeners(...)` | "INSERT/UPDATE 직전에 이 리스너를 실행해라" — 시간을 채워주는 주체 | TypeORM이 내장 처리 | SQLAlchemy event listener |
| ③ | `@CreatedDate` | INSERT 직전에 현재 시각 주입 | `@CreateDateColumn()` | `default=func.now()` |
| ④ | `updatable = false` | UPDATE 문에서 이 컬럼 제외 — 생성 시각은 불변 | TypeORM이 내장 처리 | — |
| ⑤ | `@LastModifiedDate` | INSERT/UPDATE 직전에 현재 시각 주입 | `@UpdateDateColumn()` | `onupdate=func.now()` |

동작 흐름:

```mermaid
flowchart LR
    A["save() 또는<br/>dirty checking UPDATE"] --> B["AuditingEntityListener 실행<br/>(②가 연결해둔 것)"]
    B --> C["@CreatedDate 필드: INSERT면 now() 주입<br/>@LastModifiedDate 필드: 항상 now() 주입"]
    C --> D["SQL 실행"]
```

```
# 의사코드
on_before_insert(entity):
    entity.createdAt = now()
    entity.updatedAt = now()

on_before_update(entity):
    entity.updatedAt = now()    # createdAt은 updatable=false라 건드려도 SQL에서 제외
```

⚠️ 이 리스너는 공짜로 안 켜진다 — `@EnableJpaAuditing`([global/config](../config/README.md)의 JpaConfig)이 스위치다. 그게 없으면 createdAt이 null인 채로 INSERT를 시도하다 `nullable = false` 제약에 걸려 터진다.

⚠️ 직접 겪은 버그: ④를 `updatedAt`에도 복사하면, `@LastModifiedDate`가 값을 바꿔도 UPDATE 문에서 컬럼이 빠져서 **updated_at이 영원히 생성 시각으로 남는다.** 에러가 안 나서 더 위험하다.

> 앞으로 이 폴더에 추가될 것 (Cycle 2): `ApiResponse<T>`(공통 응답 envelope), `PageResponse<T>`(페이지네이션 응답).
