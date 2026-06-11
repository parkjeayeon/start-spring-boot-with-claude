# 04. Spring Security + JWT

> Boot 4 = Spring Security 7. 옛 자료의 체이닝 DSL(`http.csrf().disable().and()...`)은 **삭제되어 컴파일되지 않는다.** 반드시 람다 DSL 기준 자료를 볼 것.

## 의존성

```kotlin
implementation("org.springframework.boot:spring-boot-starter-security")
implementation("io.jsonwebtoken:jjwt-api:0.13.0")
runtimeOnly("io.jsonwebtoken:jjwt-impl:0.13.0")
runtimeOnly("io.jsonwebtoken:jjwt-jackson:0.13.0")
testImplementation("org.springframework.security:spring-security-test")
```

## 구조

```
global/security/
├── SecurityConfig.java            # SecurityFilterChain, 경로별 권한
├── JwtTokenProvider.java          # 토큰 발급/검증/파싱
├── JwtAuthenticationFilter.java   # 요청마다 토큰 검사 → SecurityContext 세팅
└── SecurityExceptionHandlers.java # 401/403을 공통 에러 형식으로
domain/auth/
├── AuthController.java            # POST /api/auth/signup, /api/auth/login
├── AuthService.java
└── dto/ (SignupRequest, LoginRequest, TokenResponse)
```

흐름: 로그인 성공 → access token 발급 → 클라이언트가 `Authorization: Bearer {token}` 헤더로 전송 → `JwtAuthenticationFilter`가 검증 후 `SecurityContext`에 인증 정보 저장.

> 장난감 프로젝트이므로 **access token만** 사용한다. refresh token(저장소, 회전 정책)은 필요해지면 추가.

## SecurityConfig

```java
@Configuration
@EnableWebSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtAuthenticationFilter;
    private final AuthenticationEntryPoint authenticationEntryPoint;   // 401
    private final AccessDeniedHandler accessDeniedHandler;             // 403

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
            .csrf(csrf -> csrf.disable())                 // stateless API라 불필요
            .httpBasic(basic -> basic.disable())
            .formLogin(form -> form.disable())
            .sessionManagement(session ->
                session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/api/auth/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/posts/**").permitAll()
                .requestMatchers("/actuator/health").permitAll()
                .requestMatchers("/swagger-ui/**", "/v3/api-docs/**").permitAll()  // local/dev만 노출, 05 참고
                .anyRequest().authenticated())
            .exceptionHandling(ex -> ex
                .authenticationEntryPoint(authenticationEntryPoint)
                .accessDeniedHandler(accessDeniedHandler))
            .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
```

## JwtTokenProvider (JJWT 0.13 API)

```java
@Component
public class JwtTokenProvider {

    private final SecretKey key;
    private final long validityMillis;

    public JwtTokenProvider(
            @Value("${jwt.secret}") String secret,
            @Value("${jwt.validity-millis:3600000}") long validityMillis) {
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.validityMillis = validityMillis;
    }

    public String createToken(Long userId, String role) {
        Date now = new Date();
        return Jwts.builder()
                .subject(String.valueOf(userId))
                .claim("role", role)
                .issuedAt(now)
                .expiration(new Date(now.getTime() + validityMillis))
                .signWith(key)
                .compact();
    }

    public Claims parse(String token) {
        return Jwts.parser()
                .verifyWith(key)
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }
}
```

> JJWT 0.12+에서 API가 크게 바뀌었다. `setSubject/setExpiration/parseClaimsJws`는 구버전 — 위처럼 `subject()/expiration()/parseSignedClaims()`를 쓴다.

## JwtAuthenticationFilter

```java
@Component
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtTokenProvider tokenProvider;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {

        String token = resolveToken(request);
        if (token != null) {
            try {
                Claims claims = tokenProvider.parse(token);
                String userId = claims.getSubject();
                String role = claims.get("role", String.class);
                var authentication = new UsernamePasswordAuthenticationToken(
                        userId, null, List.of(new SimpleGrantedAuthority("ROLE_" + role)));
                SecurityContextHolder.getContext().setAuthentication(authentication);
            } catch (JwtException | IllegalArgumentException e) {
                // invalid token -> stay unauthenticated, entry point returns 401
                SecurityContextHolder.clearContext();
            }
        }
        filterChain.doFilter(request, response);
    }

    private String resolveToken(HttpServletRequest request) {
        String bearer = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (bearer != null && bearer.startsWith("Bearer ")) {
            return bearer.substring(7);
        }
        return null;
    }
}
```

## 401/403도 공통 에러 형식으로

Security 필터에서 터지는 인증/인가 실패는 `GlobalExceptionHandler`(@RestControllerAdvice)에 **도달하지 않는다**. 별도 핸들러로 같은 JSON 형식을 맞춘다.

```java
@Component
@RequiredArgsConstructor
public class SecurityExceptionHandlers implements AuthenticationEntryPoint, AccessDeniedHandler {

    private final ObjectMapper objectMapper;

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
            AuthenticationException e) throws IOException {
        write(response, ErrorCode.UNAUTHORIZED);
    }

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response,
            AccessDeniedException e) throws IOException {
        write(response, ErrorCode.FORBIDDEN);
    }

    private void write(HttpServletResponse response, ErrorCode code) throws IOException {
        response.setStatus(code.getStatus().value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        objectMapper.writeValue(response.getWriter(),
                ApiResponse.error(code, code.getMessage()));
    }
}
```

## 시크릿 관리

```yaml
# application.yml (공통)
jwt:
  validity-millis: 3600000   # 1h

# application-local.yml — 로컬 전용 키는 커밋 가능
jwt:
  secret: local-only-secret-key-must-be-at-least-32-bytes!!

# application-prod.yml — 반드시 환경변수
jwt:
  secret: ${JWT_SECRET}
```

- HS256 기준 **시크릿은 최소 32바이트(256bit)**. 짧으면 JJWT가 기동 시 예외를 던진다.
- 운영 키 생성: `openssl rand -base64 48`

## Controller에서 인증 주체 사용

```java
@GetMapping("/me")
public ApiResponse<UserResponse> me(@AuthenticationPrincipal String userId) {
    return ApiResponse.ok(userService.getUser(Long.valueOf(userId)));
}
```

## 테스트

- `@WithMockUser` 또는 `SecurityMockMvcRequestPostProcessors.jwt()` 활용 (`spring-security-test`).
- 통합 테스트에서는 실제 로그인 API로 토큰을 받아 헤더에 실어 보내는 시나리오가 가장 단순하고 현실적이다. 상세는 [06-testing-quality.md](06-testing-quality.md).
