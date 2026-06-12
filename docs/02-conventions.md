# 02. 코드 컨벤션

## 패키지 구조 — 도메인 기반

NestJS의 모듈 구조와 대응되는 **도메인(기능) 기반 패키지**를 사용한다. 레이어 기반(`controller/`, `service/` 최상위)은 도메인이 늘수록 응집도가 떨어지므로 쓰지 않는다.

```
com.example.playground
├── PlaygroundApplication.java
├── domain/
│   ├── post/
│   │   ├── PostController.java
│   │   ├── PostService.java
│   │   ├── PostRepository.java
│   │   ├── PostMapper.java          # MapStruct
│   │   ├── entity/
│   │   │   └── Post.java
│   │   └── dto/
│   │       ├── CreatePostRequest.java
│   │       ├── UpdatePostRequest.java
│   │       └── PostResponse.java
│   └── user/
│       └── ...
└── global/
    ├── config/                      # JpaConfig, SwaggerConfig 등
    ├── common/                      # ApiResponse, PageResponse, BaseTimeEntity
    ├── error/                       # ErrorCode, BusinessException, GlobalExceptionHandler
    └── security/                    # SecurityConfig, JwtTokenProvider, JwtAuthenticationFilter
```

- 도메인 패키지 안은 파일 수가 적으므로 하위 패키지(`controller/`, `service/`)로 더 쪼개지 않는다. `entity/`와 `dto/`만 분리.
- 도메인 간 참조는 Service 레이어에서만 한다 (PostService → UserService O, PostService → UserRepository X).

## 레이어 책임

| 레이어 | 책임 | 금지 사항 |
|---|---|---|
| Controller | 요청 바인딩/검증(@Valid), 응답 변환, 인증 주체 추출 | 비즈니스 로직, Repository 직접 호출 |
| Service | 비즈니스 로직, 트랜잭션 경계(@Transactional) | HttpServletRequest 등 웹 계층 타입 의존 |
| Repository | 데이터 접근 (Spring Data JPA) | 비즈니스 판단 |

- Controller는 Entity를 모른다. **요청/응답은 항상 DTO.**
- 조회 메서드는 `@Transactional(readOnly = true)` 를 기본으로 한다.

## 레이어 구현 예시 — Post

최종 형태(Cycle 2의 ApiResponse/PageResponse/BusinessException 포함) 기준. **Cycle 1 시점에는** envelope 없이 `PostResponse`를 그대로 반환하고, 예외는 `orElseThrow()` 기본 예외로 두었다가 Cycle 2에서 교체한다.

### Repository

```java
public interface PostRepository extends JpaRepository<Post, Long> {}
```

### Service

```java
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)   // 클래스 기본은 읽기 전용
public class PostService {

    private final PostRepository postRepository;
    private final PostMapper postMapper;

    @Transactional                // 쓰기 메서드만 덮어쓴다
    public PostResponse createPost(CreatePostRequest request) {
        Post post = Post.create(request.title(), request.content());
        return postMapper.toResponse(postRepository.save(post));
    }

    public PostResponse getPost(Long postId) {
        return postMapper.toResponse(findPostOrThrow(postId));
    }

    public PageResponse<PostResponse> getPosts(Pageable pageable) {
        // Cycle 1: PageResponse가 아직 없으므로 Page<PostResponse>를 그대로 반환
        return PageResponse.from(postRepository.findAll(pageable).map(postMapper::toResponse));
    }

    @Transactional
    public PostResponse updatePost(Long postId, UpdatePostRequest request) {
        Post post = findPostOrThrow(postId);
        post.update(request.title(), request.content());   // dirty checking — no save()
        return postMapper.toResponse(post);
    }

    @Transactional
    public void deletePost(Long postId) {
        postRepository.delete(findPostOrThrow(postId));
    }

    private Post findPostOrThrow(Long postId) {
        // Cycle 1: orElseThrow() 기본 예외(NoSuchElementException -> 500)로 시작,
        // Cycle 2에서 BusinessException + ErrorCode로 교체 (404 + 공통 에러 형식)
        return postRepository.findById(postId)
                .orElseThrow(() -> new BusinessException(ErrorCode.POST_NOT_FOUND));
    }
}
```

- 트랜잭션 컨벤션: **클래스 레벨 `@Transactional(readOnly = true)` + 쓰기 메서드만 `@Transactional`** — 조회 메서드에 어노테이션을 깜빡해도 안전한 쪽으로 기운다.
- 변환(Entity → DTO)은 Service에서 끝낸다. `open-in-view: false`라 트랜잭션 밖에서 lazy 필드를 건드리면 예외가 나기 때문.
- 반복되는 단건 조회는 private 헬퍼(`findPostOrThrow`)로.

### Controller

```java
// Cycle 1: ApiResponse가 아직 없으므로 PostResponse / Page<PostResponse>를 직접 반환,
// Cycle 2에서 모든 반환 타입을 ApiResponse<T>로 감싼다
@RestController
@RequestMapping("/api/posts")
@RequiredArgsConstructor
public class PostController {

    private final PostService postService;

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<PostResponse> create(@Valid @RequestBody CreatePostRequest request) {
        return ApiResponse.ok(postService.createPost(request));
    }

    @GetMapping("/{postId}")
    public ApiResponse<PostResponse> get(@PathVariable Long postId) {
        return ApiResponse.ok(postService.getPost(postId));
    }

    @GetMapping
    public ApiResponse<PageResponse<PostResponse>> list(
            @PageableDefault(size = 20, sort = "id", direction = Sort.Direction.DESC) Pageable pageable) {
        return ApiResponse.ok(postService.getPosts(pageable));
    }

    @PutMapping("/{postId}")
    public ApiResponse<PostResponse> update(
            @PathVariable Long postId,
            @Valid @RequestBody UpdatePostRequest request) {
        return ApiResponse.ok(postService.updatePost(postId, request));
    }

    @DeleteMapping("/{postId}")
    public ApiResponse<Void> delete(@PathVariable Long postId) {
        postService.deletePost(postId);
        return ApiResponse.ok(null);
    }
}
```

- 메서드명은 짧게 (`create`, `get`, `list`, `update`, `delete`) — URL이 이미 도메인을 말해준다.
- 상태 코드: 생성만 `@ResponseStatus(CREATED)`, 나머지는 200. 에러 상태 코드는 예외 → `GlobalExceptionHandler`가 결정.
- `@RequestBody` 앞에 `@Valid` 필수 — 빠뜨리면 검증이 조용히 건너뛰어진다.

## DTO 규칙

- **record 사용** (Java 25이므로 Lombok 불필요).
- 요청/응답 분리: `CreatePostRequest`, `UpdatePostRequest`, `PostResponse` — 재사용하려고 하나로 합치지 않는다.
- 네이밍: 요청은 `{동사}{도메인}Request`, 응답은 `{도메인}Response` (목적별 변형은 `PostSummaryResponse` 식).

```java
public record CreatePostRequest(
        @NotBlank @Size(max = 200) String title,
        @NotBlank String content
) {}

public record PostResponse(Long id, String title, String content, LocalDateTime createdAt) {}
```

## Lombok 사용 기준

Lombok은 **쓰는 곳과 안 쓰는 곳을 명확히 나눈다.** 기준: 보일러플레이트가 기계적인 곳(생성자, getter, 로거)에만 쓰고, 동작에 영향을 주는 생성(equals/toString/setter)은 쓰지 않는다.

### 사용하는 곳

| 대상 | 어노테이션 | 비고 |
|---|---|---|
| Entity | `@Getter`, `@NoArgsConstructor(access = PROTECTED)` | record 불가(JPA)라서 사용 |
| Service/Controller/Filter/Config | `@RequiredArgsConstructor` | DI 생성자 |
| 로거가 필요한 클래스 | `@Slf4j` | |
| enum (ErrorCode 등) | `@Getter`, `@RequiredArgsConstructor` | |

### 사용하지 않는 곳

| 대상 | 대신 | 이유 |
|---|---|---|
| DTO (요청/응답) | **record** | 불변 + equals/hashCode/toString 공짜. Lombok이 필요 없음 |
| Entity의 setter | 의도가 드러나는 메서드 (`update()` 등) | `@Setter` 금지 — 불변식 보호 |
| Entity의 `@Data`/`@ToString`/`@EqualsAndHashCode` | 필요 시 직접 작성 | toString/equals가 lazy 연관관계를 건드려 **N+1 또는 LazyInitializationException 유발**, 양방향 관계면 무한 재귀 |
| Entity 생성 | 정적 팩토리 (`Post.create()`) | `@Builder`보다 필수값이 명확함 |

> 이렇게 나누는 이유: Lombok의 위험은 대부분 `@Data`류가 Entity에서 만드는 숨은 동작(lazy 로딩 트리거, 무한 재귀)에서 나온다. 기계적인 생성자/getter만 쓰면 위험 없이 편의만 취할 수 있다. MapStruct와 함께 쓰기 위한 `lombok-mapstruct-binding` 설정은 [01-project-setup.md](01-project-setup.md) 참고.

## MapStruct — Entity ↔ DTO 매핑

```java
@Mapper(componentModel = MappingConstants.ComponentModel.SPRING)
public interface PostMapper {

    PostResponse toResponse(Post post);

    List<PostResponse> toResponses(List<Post> posts);
}
```

- `componentModel = SPRING` 으로 빈 주입해서 사용.
- 필드명이 다르면 `@Mapping(source, target)` 명시. **매핑 누락 경고를 무시하지 않는다.**
- 생성(Entity 생성)은 MapStruct보다 Entity의 정적 팩토리/빌더를 쓰는 편이 명확하다. MapStruct는 조회 방향(Entity → DTO)에 주로 사용.

## 공통 응답 형식 — ApiResponse

모든 API는 아래 envelope으로 응답한다 (글로벌 규칙: API 응답 형식 일관성).

```java
public record ApiResponse<T>(boolean success, T data, ErrorBody error) {

    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(true, data, null);
    }

    public static ApiResponse<Void> error(ErrorCode code, String message) {
        return new ApiResponse<>(false, null, new ErrorBody(code.name(), message));
    }

    public record ErrorBody(String code, String message) {}
}
```

응답 예:

```json
// 성공
{ "success": true, "data": { "id": 1, "title": "..." }, "error": null }

// 실패
{ "success": false, "data": null, "error": { "code": "POST_NOT_FOUND", "message": "게시글을 찾을 수 없습니다." } }
```

Controller에서는 `ApiResponse.ok(...)` 로 감싸서 반환한다. 모든 Controller가 수동으로 감싸는 게 번거로우면 `ResponseBodyAdvice` 로 자동화할 수 있지만, **장난감 프로젝트에서는 명시적으로 감싸는 쪽이 단순**하다.

## 예외 처리 — ErrorCode + GlobalExceptionHandler

예외는 도메인별로 새 예외 클래스를 만들지 않고 **`ErrorCode` enum + 단일 `BusinessException`** 으로 처리한다 (과도한 추상화 금지).

```java
@Getter
@RequiredArgsConstructor
public enum ErrorCode {
    // common
    INVALID_INPUT(HttpStatus.BAD_REQUEST, "잘못된 입력입니다."),
    UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "인증이 필요합니다."),
    FORBIDDEN(HttpStatus.FORBIDDEN, "권한이 없습니다."),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "서버 오류가 발생했습니다."),

    // post
    POST_NOT_FOUND(HttpStatus.NOT_FOUND, "게시글을 찾을 수 없습니다.");

    private final HttpStatus status;
    private final String message;
}
```

```java
@Getter
public class BusinessException extends RuntimeException {

    private final ErrorCode errorCode;

    public BusinessException(ErrorCode errorCode) {
        super(errorCode.getMessage());
        this.errorCode = errorCode;
    }
}
```

```java
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ApiResponse<Void>> handleBusiness(BusinessException e) {
        ErrorCode code = e.getErrorCode();
        return ResponseEntity.status(code.getStatus())
                .body(ApiResponse.error(code, code.getMessage()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<Void>> handleValidation(MethodArgumentNotValidException e) {
        String message = e.getBindingResult().getFieldErrors().stream()
                .map(err -> err.getField() + ": " + err.getDefaultMessage())
                .collect(Collectors.joining(", "));
        return ResponseEntity.badRequest()
                .body(ApiResponse.error(ErrorCode.INVALID_INPUT, message));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleUnexpected(Exception e) {
        log.error("unexpected error", e);
        return ResponseEntity.internalServerError()
                .body(ApiResponse.error(ErrorCode.INTERNAL_ERROR, ErrorCode.INTERNAL_ERROR.getMessage()));
    }
}
```

사용:

```java
Post post = postRepository.findById(id)
        .orElseThrow(() -> new BusinessException(ErrorCode.POST_NOT_FOUND));
```

## Validation

- 검증은 **Controller 진입 시점**에 `@Valid` + Bean Validation 어노테이션으로 끝낸다. Service에서 같은 검증을 반복하지 않는다 (불필요한 방어 코드 금지).
- 자주 쓰는 어노테이션: `@NotBlank`, `@NotNull`, `@Size`, `@Min`/`@Max`, `@Email`, `@Pattern`.
- 쿼리 파라미터/PathVariable 검증이 필요하면 Controller 클래스에 `@Validated`를 붙인다.

## 페이지네이션 — 모든 목록 API 필수

글로벌 규칙(리스트 API는 반드시 페이지네이션)의 Spring 버전. Spring Data의 `Pageable`을 받고, 응답은 `PageResponse`로 감싼다 (`Page<T>` 직접 노출 금지 — 직렬화 형식이 불안정).

```java
public record PageResponse<T>(
        List<T> items,
        int page,
        int size,
        long totalItems,
        int totalPages
) {
    public static <T> PageResponse<T> from(Page<T> page) {
        return new PageResponse<>(
                page.getContent(),
                page.getNumber(),
                page.getSize(),
                page.getTotalElements(),
                page.getTotalPages()
        );
    }
}
```

```java
@GetMapping
public ApiResponse<PageResponse<PostResponse>> list(
        @PageableDefault(size = 20, sort = "id", direction = Sort.Direction.DESC) Pageable pageable) {
    return ApiResponse.ok(postService.getPosts(pageable));
}
```

- 기본 size 20, 최대 size 제한은 `spring.data.web.pageable.max-page-size` 로 설정 (기본 2000 → 100 권장).
- 요청 파라미터는 Spring 표준 그대로: `?page=0&size=20&sort=id,desc`

## URL/네이밍 컨벤션

- URL: 복수형 명사, kebab-case — `GET /api/posts`, `GET /api/posts/{postId}`
- 버전 프리픽스는 쓰지 않는다 (장난감 프로젝트).
- JSON 필드: camelCase (Jackson 기본값 그대로).
- 코드 주석은 영어, 식별자는 영어 (글로벌 규칙).
