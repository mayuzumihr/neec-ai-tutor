package jp.neec.aitutor.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.time.Instant;
import java.util.List;
import jp.neec.aitutor.persona.Persona;
import jp.neec.aitutor.persona.Personas;
import jp.neec.aitutor.security.TeacherAccess;
import jp.neec.aitutor.user.AppUser;
import jp.neec.aitutor.user.AppUserService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.server.ResponseStatusException;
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
        return MeResponse.of(user, teachers.isTeacher(principal));
    }

    /** 選べる先生の一覧（先頭が既定の先生）。見た目は web が id ごとに持つ */
    @GetMapping("/api/personas")
    public List<PersonaView> personas() {
        return Personas.ALL.stream().map(PersonaView::of).toList();
    }

    /** 先生を選ぶ。以後の返答の口調と読み上げの声が変わる（教える内容・採点は変わらない） */
    @PutMapping("/api/me/persona")
    public MeResponse choosePersona(@AuthenticationPrincipal OidcUser principal,
                                    @Valid @RequestBody PersonaRequest request) {
        if (Personas.find(request.persona()).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "先生が見つかりません");
        }
        AppUser user = appUserService.choosePersona(principal.getSubject(), request.persona());
        return MeResponse.of(user, teachers.isTeacher(principal));
    }

    /** teacher: 教員の画面を使えるか。persona: 選んでいる先生（未選択なら既定の先生） */
    public record MeResponse(Long id, String email, String displayName, String role, boolean teacher,
                             Instant lastLoginAt, String persona) {
        static MeResponse of(AppUser user, boolean teacher) {
            return new MeResponse(user.getId(), user.getEmail(), user.getDisplayName(), user.getRole(), teacher,
                    user.getLastLoginAt(), Personas.orDefault(user.getPersona()).id());
        }
    }

    public record PersonaView(String id, String name, String description) {
        static PersonaView of(Persona p) {
            return new PersonaView(p.id(), p.name(), p.description());
        }
    }

    public record PersonaRequest(@NotBlank String persona) {
    }
}
