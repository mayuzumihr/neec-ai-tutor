package jp.neec.aitutor.user;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AppUserService {

    private final AppUserRepository repository;

    public AppUserService(AppUserRepository repository) {
        this.repository = repository;
    }

    /** 初回ログインなら登録、2 回目以降はメール・表示名・最終ログイン日時を更新 */
    @Transactional
    public AppUser upsertOnLogin(String googleSub, String email, String displayName) {
        AppUser user = repository.findByGoogleSub(googleSub)
                .orElseGet(() -> new AppUser(googleSub));
        user.updateOnLogin(email, displayName);
        return repository.save(user);
    }

    @Transactional(readOnly = true)
    public AppUser getByGoogleSub(String googleSub) {
        return repository.findByGoogleSub(googleSub)
                .orElseThrow(() -> new IllegalStateException("app_user not found: " + googleSub));
    }
}
