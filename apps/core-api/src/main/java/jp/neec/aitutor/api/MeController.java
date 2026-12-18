package jp.neec.aitutor.api;

import java.time.Instant;
import jp.neec.aitutor.user.AppUser;
import jp.neec.aitutor.user.AppUserService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class MeController {

    private final AppUserService appUserService;

    public MeController(AppUserService appUserService) {
        this.appUserService = appUserService;
    }

    @GetMapping("/api/me")
    public MeResponse me(@AuthenticationPrincipal OidcUser principal) {
        AppUser user = appUserService.getByGoogleSub(principal.getSubject());
        return new MeResponse(user.getId(), user.getEmail(), user.getDisplayName(),
                user.getRole(), user.getLastLoginAt());
    }

    public record MeResponse(Long id, String email, String displayName, String role, Instant lastLoginAt) {
    }
}
