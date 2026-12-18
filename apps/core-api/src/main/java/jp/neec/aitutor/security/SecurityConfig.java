package jp.neec.aitutor.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.util.matcher.RequestMatcher;

/**
 * 既存 SSO の SecurityConfig がある場合は、そちらに差分（oidcUserService と /api/** の 401）を統合する。
 */
@Configuration
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, LoginUserService loginUserService) throws Exception {
        RequestMatcher api = request -> request.getRequestURI().startsWith("/api/");

        http
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/actuator/health", "/error").permitAll()
                .anyRequest().authenticated())
            .oauth2Login(oauth -> oauth
                .userInfoEndpoint(ui -> ui.oidcUserService(loginUserService))
                .defaultSuccessUrl("/", true))
            .logout(logout -> logout.logoutSuccessUrl("/"))
            // /api/** は未ログイン時にログイン画面へリダイレクトせず 401 を返す（フロントが判定する）
            .exceptionHandling(ex -> ex
                .defaultAuthenticationEntryPointFor(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED), api));

        return http.build();
    }
}
