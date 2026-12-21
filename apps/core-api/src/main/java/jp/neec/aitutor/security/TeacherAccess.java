package jp.neec.aitutor.security;

import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Component;

/**
 * 教員の判別。Google アカウントのメールアドレスが一覧（tutor.teachers.emails、環境変数 TEACHER_EMAILS）にあり、
 * Google が確認済み（email_verified）なら教員。リクエストごとに判定するので、一覧から外せばすぐ権限がなくなる
 */
@Component
public class TeacherAccess {

    private final Set<String> emails;

    public TeacherAccess(@Value("${tutor.teachers.emails:}") String csv) {
        this.emails = Arrays.stream(csv.split("[,\\s]+"))
                .map(String::strip).filter(s -> !s.isEmpty())
                .map(s -> s.toLowerCase(Locale.ROOT))
                .collect(Collectors.toUnmodifiableSet());
    }

    public boolean isTeacher(OidcUser user) {
        return user != null && user.getEmail() != null && Boolean.TRUE.equals(user.getEmailVerified())
                && isTeacherEmail(user.getEmail());
    }

    public boolean isTeacher(Authentication auth) {
        return auth != null && auth.isAuthenticated() && auth.getPrincipal() instanceof OidcUser u && isTeacher(u);
    }

    public boolean isTeacherEmail(String email) {
        return email != null && emails.contains(email.toLowerCase(Locale.ROOT));
    }
}
