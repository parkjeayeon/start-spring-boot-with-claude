# 전체 그림 — 이 앱이 돌아가는 방식

> 각 폴더의 README가 그 폴더 코드의 어노테이션을 세부 설명한다. 이 문서는 **전체 흐름**만 담는다.
>
> - [domain/post/README.md](domain/post/README.md) — Controller / Service / Repository / Mapper
> - [domain/post/entity/README.md](domain/post/entity/README.md) — 엔티티, 영속성 컨텍스트
> - [domain/post/dto/README.md](domain/post/dto/README.md) — record DTO, 검증
> - [global/common/README.md](global/common/README.md) — BaseTimeEntity (시간 자동 기록)
> - [global/config/README.md](global/config/README.md) — 설정 클래스

## 0. 가장 큰 오해부터: 어노테이션 = NestJS 데코레이터

Spring 어노테이션은 NestJS 데코레이터와 같은 물건이다. **클래스/메서드에 붙이는 메모**이고, 프레임워크가 기동할 때 그 메모를 읽고 "아 이건 컨트롤러구나, 이건 주입해야겠구나"를 처리한다. 문법만 `@Controller()` → `@RestController`로 바뀐 것.

```
NestJS                          Spring
@Controller('posts')      ≈     @RestController + @RequestMapping("/api/posts")
@Injectable()             ≈     @Service
@Module + providers       ≈     컴포넌트 스캔 (모듈 파일 자체가 없음 — 아래 참고)
constructor(private s)    ≈     @RequiredArgsConstructor + private final 필드
```

NestJS와 가장 다른 점 하나: **모듈 파일이 없다.** NestJS는 `post.module.ts`에 providers/controllers를 손으로 등록하지만, Spring은 기동할 때 메인 클래스 아래 패키지를 전부 스캔해서 `@Service`, `@RestController` 등이 붙은 클래스를 **자동으로** 찾아 등록한다. "등록을 깜빡해서 안 뜨는" 일이 없는 대신, 스캔 범위 밖에 클래스를 두면 조용히 무시된다.

## 1. 기동 흐름 (bootRun 하면 일어나는 일)

```mermaid
flowchart TD
    A["./gradlew bootRun"] --> B["컴포넌트 스캔<br/>com.pyj.playground 아래에서<br/>@RestController @Service @Configuration 등을 찾아 빈(객체)으로 등록"]
    B --> C["DataSource 준비<br/>(Docker Compose Support가 postgres 컨테이너 자동 기동 + 연결)"]
    C --> D["Flyway 실행<br/>db/migration의 SQL을 flyway_schema_history와 대조,<br/>아직 적용 안 된 버전만 실행"]
    D --> E["Hibernate 초기화<br/>ddl-auto: validate —<br/>Post 엔티티와 실제 post 테이블이 일치하는지 검증"]
    E --> F["Tomcat이 8080 포트에서 listen<br/>이제 요청 받을 수 있음"]
    E -.->|불일치| X["기동 실패<br/>Schema-validation: missing column ..."]
```

순서가 중요하다: **스키마를 만들고(Flyway) → 검증한다(Hibernate)**. 이 순서는 Boot가 보장한다.

## 2. 스키마/데이터의 흐름 — Flyway → JPA → Mapper → JSON

질문했던 "Flyway → jpa → mapper" 흐름이 정확히 이것:

```mermaid
flowchart LR
    SQL["V1__create_post.sql<br/>(스키마의 진실의 원천)"] -->|"기동 시 Flyway가 실행"| TABLE[("post 테이블")]
    TABLE <-->|"validate가 대조<br/>(생성 아님!)"| E["Post 엔티티<br/>(테이블 ↔ 자바 객체 매핑)"]
    E -->|"PostMapper (MapStruct)<br/>Service에서 호출"| DTO["PostResponse (record)<br/>(API 응답의 모양)"]
    DTO -->|"Jackson (자동)<br/>Controller가 반환하면"| JSON["{...} JSON 응답"]
```

역할이 전부 다르다:

| 단계 | 담당 | 비유 |
|---|---|---|
| SQL 마이그레이션 | 테이블을 **만든다** | 건물 설계도 + 시공 |
| 엔티티 | 테이블의 행을 자바 객체로 **읽고 쓴다** | 건물 열쇠 |
| Mapper | 엔티티에서 응답에 필요한 것만 **뽑는다** | 외부 공개용 사진 |
| Jackson | 그걸 JSON 문자열로 **바꾼다** | 인쇄 |

Python 비유: SQL = alembic 마이그레이션, 엔티티 = SQLAlchemy 모델, DTO+Jackson = pydantic 응답 모델. NestJS 비유: SQL = TypeORM migration, 엔티티 = TypeORM entity, Mapper+DTO = class-transformer + 응답 DTO.

## 3. 요청 흐름 (POST /api/posts 한 번에 일어나는 일)

```mermaid
sequenceDiagram
    participant C as 클라이언트
    participant T as Tomcat + DispatcherServlet
    participant PC as PostController
    participant PS as PostService
    participant PR as PostRepository
    participant DB as PostgreSQL

    C->>T: POST /api/posts {"title":"...","content":"..."}
    T->>T: ① JSON → CreatePostRequest 객체 (Jackson)
    T->>T: ② @Valid 검증 — 실패면 여기서 400, Controller 도달 안 함
    T->>PC: ③ create(request)
    PC->>PS: ④ createPost(request)
    Note over PS: ⑤ @Transactional — 트랜잭션 시작
    PS->>PS: ⑥ Post.create(...) — 아직 메모리의 객체일 뿐
    PS->>PR: ⑦ save(post)
    PR->>DB: ⑧ INSERT INTO post ... (IDENTITY라 즉시 실행, id 받아옴)
    PS->>PS: ⑨ postMapper.toResponse(post) — 엔티티 → DTO
    Note over PS: ⑩ 메서드 끝 = 커밋
    PS-->>PC: PostResponse
    PC-->>T: PostResponse
    T-->>C: ⑪ 201 Created + JSON (Jackson이 직렬화)
```

- ②에서 막히면 Controller 코드는 실행조차 안 된다. 검증은 문 앞에서 끝난다.
- UPDATE 요청이면 ⑦~⑧ 대신 "조회 → 객체 수정 → (save 없이) 커밋 시점에 자동 UPDATE"가 된다. 이유는 [entity/README.md](domain/post/entity/README.md)의 더티 체킹 참고.

## 4. DI(의존성 주입)는 NestJS와 동일한 개념

```java
@Service
@RequiredArgsConstructor              // final 필드를 받는 생성자를 Lombok이 생성
public class PostService {
    private final PostRepository postRepository;   // Spring이 생성자로 넣어줌
    private final PostMapper postMapper;
}
```

NestJS의 `constructor(private readonly postService: PostService)`와 완전히 같은 일이다. 차이는 TS가 생성자 문법으로 처리하는 걸 Java는 필드 + 생성자로 쓰는데, 그 생성자를 `@RequiredArgsConstructor`(Lombok)가 대신 써준다는 것뿐.

```
# 의사코드 — Spring이 기동 때 하는 일
for class in scan("com.pyj.playground"):
    if has_annotation(class, [@Service, @RestController, @Configuration, ...]):
        instance = new class(필요한_의존성들...)   # 생성자 파라미터를 보고 이미 만든 빈을 꽂아줌
        container.register(instance)               # 싱글톤으로 1개만 만들어 보관
```

마지막 줄이 중요하다: **빈은 싱글톤**(앱 전체에 1개)이고, 모든 요청 스레드가 같은 객체를 공유한다. Service에 가변 인스턴스 필드를 두면 안 되는 이유 (동시성 — docs/06 참고).
