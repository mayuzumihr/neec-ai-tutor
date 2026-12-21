package jp.neec.aitutor.conversation;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "conversation")
public class Conversation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false, updatable = false)
    private Long userId;

    private String title;

    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    protected Conversation() {
    }

    public Conversation(Long userId) {
        this.userId = userId;
    }

    /** 発話があるたびに呼ぶ。タイトルが無ければ最初の発話から付ける */
    void touch(String firstUserMessage) {
        this.updatedAt = Instant.now();
        if (title == null && firstUserMessage != null) {
            String oneLine = firstUserMessage.strip().replaceAll("\\s+", " ");
            this.title = oneLine.length() > 40 ? oneLine.substring(0, 40) + "…" : oneLine;
        }
    }

    public Long getId() { return id; }
    public Long getUserId() { return userId; }
    public String getTitle() { return title; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
