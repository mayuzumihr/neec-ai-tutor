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

    /** persona は {@link jp.neec.aitutor.persona.Personas} にある id（呼び出し側で確かめる） */
    @Transactional
    public AppUser choosePersona(String googleSub, String persona) {
        AppUser user = getByGoogleSub(googleSub);
        user.choosePersona(persona);
        return user;
    }

    /** 学習者が選んだ先生（未選択なら既定の先生） */
    @Transactional(readOnly = true)
    public jp.neec.aitutor.persona.Persona personaOf(Long userId) {
        return jp.neec.aitutor.persona.Personas.orDefault(
                repository.findById(userId).map(AppUser::getPersona).orElse(null));
    }

    @Transactional(readOnly = true)
    public AppUser getByGoogleSub(String googleSub) {
        return repository.findByGoogleSub(googleSub)
                .orElseThrow(() -> new IllegalStateException("app_user not found: " + googleSub));
    }
}
