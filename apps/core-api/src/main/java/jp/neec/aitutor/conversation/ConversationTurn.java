package jp.neec.aitutor.conversation;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "conversation_turn")
public class ConversationTurn {

    public enum Role { USER, ASSISTANT }

    public enum Status { COMPLETED, INTERRUPTED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "conversation_id", nullable = false, updatable = false)
    private Long conversationId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Role role;

    @Column(nullable = false, columnDefinition = "text")
    private String content;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status = Status.COMPLETED;

    private String model;

    @Column(name = "input_tokens")
    private Integer inputTokens;

    @Column(name = "output_tokens")
    private Integer outputTokens;

    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    private Instant createdAt;

    protected ConversationTurn() {
    }

    static ConversationTurn user(Long conversationId, String content) {
        ConversationTurn t = new ConversationTurn();
        t.conversationId = conversationId;
        t.role = Role.USER;
        t.content = content;
        return t;
    }

    static ConversationTurn assistant(Long conversationId, String content, Status status,
                                      String model, Integer inputTokens, Integer outputTokens) {
        ConversationTurn t = new ConversationTurn();
        t.conversationId = conversationId;
        t.role = Role.ASSISTANT;
        t.content = content;
        t.status = status;
        t.model = model;
        t.inputTokens = inputTokens;
        t.outputTokens = outputTokens;
        return t;
    }

    public Long getId() { return id; }
    public Long getConversationId() { return conversationId; }
    public Role getRole() { return role; }
    public String getContent() { return content; }
    public Status getStatus() { return status; }
    public String getModel() { return model; }
    public Integer getInputTokens() { return inputTokens; }
    public Integer getOutputTokens() { return outputTokens; }
    public Instant getCreatedAt() { return createdAt; }
}
