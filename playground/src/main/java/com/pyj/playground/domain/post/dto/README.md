# domain/post/dto — 요청/응답의 모양

> DTO는 "API의 입출력 모양"이다. 엔티티(DB의 모양)와 분리하는 이유: API 응답이 테이블 구조에 끌려다니지 않게, 그리고 엔티티의 민감/불필요 필드가 새어나가지 않게.

## record — 클래스 한 줄 선언

```java
public record CreatePostRequest(
        @NotBlank @Size(max = 200) String title,
        @NotBlank String content
) {}
```

`record`는 Java의 불변 데이터 클래스 문법이다. 괄호 안(헤더)에 필드를 선언하면 생성자 + 접근자(`request.title()`) + `equals`/`hashCode`/`toString`이 전부 자동 생성된다.

```
NestJS:  class CreatePostDto { @IsNotEmpty() title: string }   ← class-validator
Python:  class CreatePostRequest(BaseModel): title: str        ← pydantic
Java:    record CreatePostRequest(@NotBlank String title) {}
```

⚠️ 문법 함정: 필드는 **괄호 안에만** 쓴다. 중괄호 `{}` 안에 인스턴스 필드를 쓰면 "인스턴스 필드는 레코드에서 사용할 수 없습니다" 컴파일 에러 (직접 겪은 것).

```java
// ❌ 안 됨
public record CreatePostRequest() {
    String title;       // 에러!
}
// ⭕ 헤더에
public record CreatePostRequest(String title) {}
```

불변(immutable)이라 setter가 없다 — 받은 요청이 처리 도중 변조될 걱정이 없고, 멀티스레드에서 안전하다.

## 검증 어노테이션 (Bean Validation)

| 어노테이션 | 의미 | class-validator | pydantic |
|---|---|---|---|
| `@NotBlank` | null ❌, 빈 문자열 ❌, 공백만 ❌ | `@IsNotEmpty()` | `min_length=1` + strip |
| `@Size(max = 200)` | 길이 제한 | `@MaxLength(200)` | `max_length=200` |
| `@NotNull` | null만 금지 (빈 문자열은 통과) | `@IsDefined()` | 필수 필드 |
| `@Email`, `@Min`, `@Pattern` | 이름 그대로 | 대응 데코레이터 | 대응 검증자 |

**검증이 실행되는 조건**: Controller 파라미터에 `@Valid`가 붙어 있을 때만. DTO에 어노테이션을 아무리 달아도 `@Valid`가 없으면 전부 무시된다.

```mermaid
flowchart LR
    A["JSON 바디"] -->|"Jackson: 역직렬화"| B["CreatePostRequest 객체"]
    B -->|"@Valid 있음"| C{"검증"}
    C -->|통과| D["Controller 메서드 실행"]
    C -->|실패| E["400 응답<br/>(Controller 도달 안 함)"]
    B -.->|"@Valid 없음"| D
```

pydantic과의 차이: pydantic은 모델 생성 자체가 검증이라 빼먹을 수가 없지만, Java는 "객체 생성(Jackson)"과 "검증(@Valid)"이 분리되어 있어서 **빼먹을 수 있다.** 그래서 컨벤션으로 강제한다.

## 요청/응답을 왜 분리하나 (Create vs Update vs Response)

지금은 `CreatePostRequest`와 `UpdatePostRequest`의 내용이 같지만 일부러 분리한다. "수정에서는 title만 받자"가 되는 순간 갈라지는데, 합쳐놨으면 그때 모든 사용처를 뒤져야 한다. 응답(`PostResponse`)은 방향 자체가 반대(서버 → 클라이언트)라 더더욱 섞지 않는다.

엔티티 → DTO 변환은 옆 폴더의 `PostMapper`(MapStruct)가 한다 — [domain/post/README.md](../README.md) 참고.
