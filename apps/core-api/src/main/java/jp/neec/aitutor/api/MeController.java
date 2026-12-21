package jp.neec.aitutor.api;

import java.time.Instant;
import jp.neec.aitutor.security.TeacherAccess;
import jp.neec.aitutor.user.AppUser;
import jp.neec.aitutor.user.AppUserService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class MeController {

    private final AppUserService appUserService;
    private final TeacherAccess teachers;

    public MeController(AppUserService appUserService, TeacherAccess teachers) {
        this.appUserService = appUserService;
        this.teachers = teachers;
    }

    @GetMapping("/api/me")
    public MeResponse me(@AuthenticationPrincipal OidcUser principal) {
        AppUser user = appUserService.getByGoogleSub(principal.getSubject());
        return new MeResponse(user.getId(), user.getEmail(), user.getDisplayName(),
                user.getRole(), teachers.isTeacher(principal), user.getLastLoginAt());
    }

    /** teacher: 教員の画面を使えるか */
    public record MeResponse(Long id, String email, String displayName, String role, boolean teacher,
                             Instant lastLoginAt) {
    }
}
