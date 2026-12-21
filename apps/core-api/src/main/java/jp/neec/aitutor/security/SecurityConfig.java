package jp.neec.aitutor.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestRedirectFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler;
import org.springframework.security.web.util.matcher.RequestMatcher;

/**
 * 既存 SSO の SecurityConfig がある場合は、そちらに差分（oidcUserService と /api/** の 401）を統合する。
 */
@Configuration
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, LoginUserService loginUserService,
                                           TeacherAccess teachers,
                                           ClientRegistrationRepository clients,
                                           AllowedDomain allowedDomain) throws Exception {
        // Google は前回のアカウントで自動的にログインを済ませるため、ログアウト後に別のアカウントへ切り替えられない。
        // prompt=select_account で毎回アカウントの選択画面を出す
        var authorizationRequests = new DefaultOAuth2AuthorizationRequestResolver(clients,
                OAuth2AuthorizationRequestRedirectFilter.DEFAULT_AUTHORIZATION_REQUEST_BASE_URI);
        authorizationRequests.setAuthorizationRequestCustomizer(
                c -> c.additionalParameters(p -> {
                    p.put("prompt", "select_account");
                    // 利用ドメインのアカウントだけを選択画面に出す（制限そのものは LoginUserService で行う）
                    if (!allowedDomain.domain().isEmpty()) p.put("hd", allowedDomain.domain());
                }));

        RequestMatcher api = request -> request.getRequestURI().startsWith("/api/");

        http
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/actuator/health", "/error", "/api/csrf").permitAll()
                // 教員の画面の API。未ログインは 401、教員でなければ 403
                .requestMatchers("/api/teacher/**")
                    .access((authentication, ctx) -> new AuthorizationDecision(teachers.isTeacher(authentication.get())))
                .anyRequest().authenticated())
            .oauth2Login(oauth -> oauth
                .authorizationEndpoint(a -> a.authorizationRequestResolver(authorizationRequests))
                .userInfoEndpoint(ui -> ui.oidcUserService(loginUserService))
                .defaultSuccessUrl("/", true)
                // ログインできなかった（利用ドメイン外など）ときは web のトップへ戻し、理由を表示させる
                .failureUrl("/?loginError"))
            // SPA 向け CSRF: トークンを XSRF-TOKEN Cookie（JS から読める）で渡し、
            // フロントは更新系リクエストに X-XSRF-TOKEN ヘッダーで付けて送る
            .csrf(csrf -> csrf.spa())
            // POST /logout（CSRF トークン必須）。fetch で呼ぶのでリダイレクトせず 204 を返す
            .logout(logout -> logout.deleteCookies("JSESSIONID").logoutSuccessHandler(new HttpStatusReturningLogoutSuccessHandler(HttpStatus.NO_CONTENT)))
            // /api/** は未ログイン時にログイン画面へリダイレクトせず 401 を返す（フロントが判定する）
            .exceptionHandling(ex -> ex
                .defaultAuthenticationEntryPointFor(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED), api));

        return http.build();
    }
}
