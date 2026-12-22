package jp.neec.aitutor.user;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "app_user")
public class AppUser {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "google_sub", nullable = false, unique = true)
    private String googleSub;

    @Column(nullable = false)
    private String email;

    @Column(name = "display_name")
    private String displayName;

    @Column(nullable = false)
    private String role = "LEARNER";

    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "last_login_at")
    private Instant lastLoginAt;

    /** 選んだ先生（{@link jp.neec.aitutor.persona.Personas}）。NULL は既定の先生 */
    @Column
    private String persona;

    protected AppUser() {
    }

    public AppUser(String googleSub) {
        this.googleSub = googleSub;
    }

    /** ログインのたびに IdP の最新情報で更新する */
    public void updateOnLogin(String email, String displayName) {
        this.email = email;
        this.displayName = displayName;
        this.lastLoginAt = Instant.now();
    }

    public void choosePersona(String persona) {
        this.persona = persona;
    }

    public Long getId() { return id; }
    public String getGoogleSub() { return googleSub; }
    public String getEmail() { return email; }
    public String getDisplayName() { return displayName; }
    public String getRole() { return role; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getLastLoginAt() { return lastLoginAt; }
    public String getPersona() { return persona; }
}
