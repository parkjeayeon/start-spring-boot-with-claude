# domain/post — Controller / Service / Repository / Mapper

> 전체 흐름은 [상위 README](../../README.md) 참고. 여기서는 이 폴더 4개 파일의 어노테이션을 하나씩 뜯는다.

## PostController.java

```java
@RestController                      // ①
@RequestMapping("/api/posts")        // ②
@RequiredArgsConstructor             // ③
public class PostController {

    @PostMapping                     // ④
    @ResponseStatus(HttpStatus.CREATED)   // ⑤
    public PostResponse create(@Valid @RequestBody CreatePostRequest request) {  // ⑥⑦
```

| | 어노테이션 | 하는 일 | 없으면? | NestJS | Python(FastAPI) |
|---|---|---|---|---|---|
| ① | `@RestController` | "이 클래스는 HTTP 요청을 받는다" + **반환값을 JSON으로** | 그냥 평범한 클래스. 어떤 URL도 연결 안 됨 | `@Controller()` | `APIRouter()` 인스턴스 |
| ② | `@RequestMapping("/api/posts")` | 클래스 전체의 URL 접두사 | 메서드마다 전체 경로를 써야 함 | `@Controller('api/posts')` | `APIRouter(prefix="/api/posts")` |
| ③ | `@RequiredArgsConstructor` | `final` 필드 생성자를 Lombok이 생성 → Spring이 그 생성자로 주입 | 생성자를 손으로 써야 함 (동작은 같음) | `constructor(private s: ...)` | `Depends()` |
| ④ | `@PostMapping` | "POST 요청이 오면 이 메서드" (`@GetMapping`, `@PutMapping`, `@DeleteMapping` 동일 계열) | 호출될 일 없는 메서드 | `@Post()` | `@router.post("")` |
| ⑤ | `@ResponseStatus(CREATED)` | 성공 시 상태 코드를 201로 | 기본 200 | `@HttpCode(201)` | `status_code=201` |
| ⑥ | `@Valid` | 바디 객체의 검증 어노테이션(@NotBlank 등)을 **실행하라** | 검증이 조용히 전부 건너뛰어짐 — 빈 title도 통과! | `ValidationPipe` | pydantic이 자동 |
| ⑦ | `@RequestBody` | HTTP 바디의 JSON → 객체 변환 (Jackson) | 바디가 객체에 안 들어옴 | `@Body()` | 파라미터 타입 선언 |

그 외: `@PathVariable Long postId` = URL의 `{postId}` 조각 (NestJS `@Param()`, FastAPI 경로 파라미터). `@PageableDefault(...) Pageable` = `?page=0&size=20&sort=id,desc` 쿼리 파라미터를 페이징 객체로 자동 변환 + 기본값 지정.

⑥이 최대 함정: **`@RequestBody`만 쓰고 `@Valid`를 빼먹으면 에러 없이 검증만 사라진다.** NestJS에서 글로벌 ValidationPipe를 안 켠 것과 같은 상태.

## PostService.java

```java
@Service                              // ①
@RequiredArgsConstructor
@Transactional(readOnly = true)       // ② 클래스 기본: 읽기 전용
public class PostService {

    @Transactional                    // ③ 쓰기 메서드만 덮어씀
    public PostResponse createPost(...) {
```

| | 어노테이션 | 하는 일 | NestJS | Python |
|---|---|---|---|---|
| ① | `@Service` | "이 클래스를 빈으로 등록해라" (의미상 '비즈니스 로직 담당' 표시) | `@Injectable()` | — (DI 컨테이너 없음) |
| ②③ | `@Transactional` | 메서드 전체를 **하나의 DB 트랜잭션으로 감싼다** | TypeORM `@Transaction` / queryRunner | SQLAlchemy `with session.begin():` |

`@Transactional`이 실제로 하는 일 (의사코드):

```
# Spring은 PostService를 그대로 쓰지 않고 "프록시"로 감싸서 등록한다
class PostServiceProxy:
    def createPost(self, request):
        tx = begin_transaction()
        try:
            result = real_service.createPost(request)   # 진짜 코드 실행
            tx.commit()        # ← 여기서 dirty checking → 변경분 UPDATE 실행
            return result
        except Exception:
            tx.rollback()      # 예외 나면 전부 없던 일로
            raise
```

```mermaid
flowchart LR
    A["updatePost() 호출"] --> B["프록시: 트랜잭션 시작"]
    B --> C["엔티티 조회 (스냅샷 저장)"]
    C --> D["post.update() — 메모리만 변경"]
    D --> E["메서드 끝 → 프록시: 커밋"]
    E --> F["커밋 직전 스냅샷 비교<br/>→ 바뀐 필드로 UPDATE 자동 실행"]
```

알아둘 것:

- `readOnly = true`(클래스 기본)는 "이 트랜잭션에선 안 바꿀 거야" 선언 → 스냅샷 저장을 생략해서 조회가 가벼워진다. 쓰기 메서드만 `@Transactional`로 덮어쓴다.
- **프록시 함정**: 같은 클래스 안에서 `this.다른메서드()`를 부르면 프록시를 안 거쳐서 `@Transactional`이 무시된다 (self-invocation). 외부에서 들어오는 호출만 트랜잭션이 걸린다.

## PostRepository.java — 어노테이션이 하나도 없는 이유

```java
public interface PostRepository extends JpaRepository<Post, Long> {}
```

구현 클래스가 없다. **Spring Data JPA가 기동 시점에 이 인터페이스의 구현체를 만들어서 빈으로 등록**한다. `JpaRepository<Post, Long>`를 상속하는 것만으로 `save`, `findById`, `findAll`, `delete` 등 수십 개 메서드가 공짜로 생긴다.

```
# 의사코드 — 기동 시 Spring Data가 하는 일
for interface in scan(JpaRepository를_상속한_인터페이스들):
    impl = generate_implementation(interface)   # save/findById/... 구현 생성
    container.register(impl)                    # PostRepository 빈으로 등록
```

메서드 이름으로 쿼리도 만들 수 있다: `findByTitle(String title)`이라고 선언만 하면 `WHERE title = ?` 쿼리가 생성된다 (NestJS로 치면 TypeORM Repository + 쿼리빌더를 이름 규칙으로 대체하는 것).

## PostMapper.java

```java
@Mapper(componentModel = MappingConstants.ComponentModel.SPRING)
public interface PostMapper {
    PostResponse toResponse(Post post);
}
```

- `@Mapper` = "컴파일할 때 이 인터페이스의 구현체를 **생성해라**" (MapStruct에게 하는 지시. Spring 어노테이션이 아님!)
- `componentModel = SPRING` = 생성된 구현체에 `@Component`를 붙여라 → Service에 주입 가능. **이거 빼먹으면 "PostMapper 빈을 못 찾음" 기동 에러.**

런타임 마법이 아니다. 빌드하면 `build/generated/sources/annotationProcessor/` 아래에 이런 평범한 클래스가 생긴다:

```java
// MapStruct가 생성한 코드 (요약)
@Component
public class PostMapperImpl implements PostMapper {
    public PostResponse toResponse(Post post) {
        if (post == null) return null;
        return new PostResponse(post.getId(), post.getTitle(), post.getContent(), post.getCreatedAt());
    }
}
```

손으로 쓸 코드를 대신 써주는 것뿐이라 성능 비용이 0이다. Python의 pydantic `model_validate(obj, from_attributes=True)`, NestJS의 class-transformer `plainToInstance`에 해당하는 일을 컴파일 타임에 한다.
