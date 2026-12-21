package jp.neec.aitutor.security;

import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Component;

/**
 * 利用できる Google Workspace のドメイン（tutor.auth.allowed-domain、環境変数 ALLOWED_DOMAIN）。
 * 空なら制限しない。ログイン画面の hd パラメーターは URL から外せるので、ID トークンの hd クレームでも確かめる
 */
@Component
public class AllowedDomain {

    private final String domain;

    public AllowedDomain(@Value("${tutor.auth.allowed-domain:}") String domain) {
        this.domain = domain == null ? "" : domain.strip().toLowerCase(Locale.ROOT);
    }

    /** 制限するドメイン（制限しないなら空） */
    public String domain() {
        return domain;
    }

    public boolean allows(OidcUser user) {
        if (domain.isEmpty()) return true;
        Object hd = user.getClaims().get("hd");
        String email = user.getEmail();
        return hd instanceof String h && h.toLowerCase(Locale.ROOT).equals(domain)
                && Boolean.TRUE.equals(user.getEmailVerified())
                && email != null && email.toLowerCase(Locale.ROOT).endsWith("@" + domain);
    }
}
