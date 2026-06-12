# domain/post/entity — 엔티티: 테이블과 자바 객체의 다리

> 엔티티는 테이블을 **만들지 않는다.** 테이블은 Flyway(`db/migration/V1__create_post.sql`)가 만들고, 엔티티는 "그 테이블의 한 행 ↔ 자바 객체 하나"의 매핑 선언이다. `ddl-auto: validate`가 기동 때 둘이 일치하는지 검사한다.

## Post.java 어노테이션

```java
@Entity                                          // ①
@Table(name = "post")                            // ②
@Getter                                          // ③
@NoArgsConstructor(access = AccessLevel.PROTECTED)  // ④
public class Post extends BaseTimeEntity {

    @Id                                          // ⑤
    @GeneratedValue(strategy = GenerationType.IDENTITY)  // ⑥
    private Long id;

    @Column(nullable = false, length = 200)      // ⑦
    private String title;
```

| | 어노테이션 | 하는 일 | NestJS(TypeORM) | Python(SQLAlchemy) |
|---|---|---|---|---|
| ① | `@Entity` | "이 클래스는 테이블에 대응된다" — JPA 관리 대상 등록 | `@Entity()` | `Base`를 상속한 모델 |
| ② | `@Table(name = "post")` | 어느 테이블인지 명시 | `@Entity('post')` | `__tablename__ = "post"` |
| ③ | `@Getter` (Lombok) | 모든 필드의 getter 생성 (`getTitle()` 등) | — (TS는 필드 접근) | — |
| ④ | `@NoArgsConstructor(PROTECTED)` | 빈 생성자를 만들되 외부에서 못 쓰게 | — | — |
| ⑤ | `@Id` | 기본키 표시 (**jakarta.persistence의 @Id**여야 함!) | `@PrimaryColumn` | `primary_key=True` |
| ⑥ | `@GeneratedValue(IDENTITY)` | id를 DB의 자동증가에 맡김 | `@PrimaryGeneratedColumn()` | `autoincrement=True` |
| ⑦ | `@Column(...)` | 컬럼 제약 명시 — validate 모드에선 **검증 기준**일 뿐 DDL이 되지 않음 | `@Column({...})` | `Column(String(200), nullable=False)` |

④가 왜 필요한가: JPA는 DB에서 행을 읽어올 때 **빈 생성자로 객체를 만들고 필드를 채운다.** 그래서 빈 생성자가 필수. 하지만 우리 코드가 `new Post()`로 빈 객체를 만들면 안 되니 PROTECTED로 잠근다. 객체 생성은 정적 팩토리 `Post.create(...)`로만.

## 왜 Setter가 없나

```java
post.setTitle("x")          // ❌ 이렇게 아무 데서나 바꾸는 걸 금지
post.update(title, content) // ⭕ 의도가 드러나는 메서드로만
```

Setter가 있으면 "어디서든 아무 필드나" 바뀔 수 있어서, 버그 추적이 "setTitle을 부른 모든 곳"이 된다. 의도가 담긴 메서드만 열어두면 변경 경로가 한정된다.

## 핵심 개념: 영속성 컨텍스트와 더티 체킹

**`post.update()`는 메모리의 객체만 바꾼다. DB 반영은 트랜잭션 커밋 때 자동으로 일어난다.**

```mermaid
sequenceDiagram
    participant S as PostService (@Transactional)
    participant PC as 영속성 컨텍스트
    participant DB as PostgreSQL

    S->>PC: findById(1)
    PC->>DB: SELECT * FROM post WHERE id=1
    DB-->>PC: 행 반환
    Note over PC: 객체 생성 + 스냅샷(복사본) 보관
    PC-->>S: post 객체
    S->>S: post.update("새 제목", ...) — 메모리만 변경
    Note over S: 메서드 끝 = 커밋 시점
    S->>PC: (자동) flush
    PC->>PC: 스냅샷과 현재 객체 비교 → title이 다르네?
    PC->>DB: UPDATE post SET title='새 제목', ... WHERE id=1
    PC->>DB: COMMIT
```

```
# 의사코드 — 커밋 직전에 JPA가 하는 일 (dirty checking)
for entity in persistence_context.managed_entities:
    if entity != snapshot[entity.id]:          # 조회 시점 복사본과 비교
        execute_update(diff(entity, snapshot)) # 바뀐 필드로 UPDATE 생성
```

그래서 `updatePost()`에 `save()` 호출이 없는 것. ORM 비교:

| | 수정 반영 |
|---|---|
| Prisma | `update()` 즉시 쿼리 |
| TypeORM | `repository.save(entity)` 명시 호출 |
| **JPA** | **객체만 바꾸면 커밋 때 자동** |

⚠️ 단, `@Transactional` 밖에서 조회한 객체는 추적이 끊겨 있어서(준영속) `update()`를 불러도 **에러 없이 아무 일도 안 일어난다.** Service에 트랜잭션을 거는 이유.

## IDENTITY 전략의 특이점

`save()`(INSERT)만은 커밋을 기다리지 않고 **즉시 실행**된다 — id를 DB가 만들어주므로(자동증가) 받아와야 객체가 완성되기 때문. 부작용으로 JDBC batch insert가 안 된다 (대량 insert 실험 때 SEQUENCE 전략과 비교 예정 — 로드맵 실험 6).
