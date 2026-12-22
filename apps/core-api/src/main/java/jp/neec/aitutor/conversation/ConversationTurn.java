package jp.neec.aitutor.conversation;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "conversation_turn")
public class ConversationTurn {

    public enum Role { USER, ASSISTANT }

    public enum Status { COMPLETED, INTERRUPTED }

    /** 学習者の発話の分類（雑談ガード） */
    public enum Intent { LEARNING, CONSULTATION, CHITCHAT }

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

    @Enumerated(EnumType.STRING)
    private Intent intent;

    @Column(name = "learning_nudge", nullable = false)
    private boolean learningNudge;

    /** 単元の学習中の発話なら、そのときの段階 */
    @Enumerated(EnumType.STRING)
    private Stage stage;

    /** 返答した先生（先生の返答だけ） */
    @Column
    private String persona;

    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    private Instant createdAt;

    protected ConversationTurn() {
    }

    static ConversationTurn user(Long conversationId, String content, Intent intent) {
        ConversationTurn t = new ConversationTurn();
        t.conversationId = conversationId;
        t.role = Role.USER;
        t.content = content;
        t.intent = intent;
        return t;
    }

    static ConversationTurn assistant(Long conversationId, String content, Status status, boolean learningNudge,
                                      String model, Integer inputTokens, Integer outputTokens, String persona) {
        ConversationTurn t = new ConversationTurn();
        t.persona = persona;
        t.conversationId = conversationId;
        t.role = Role.ASSISTANT;
        t.content = content;
        t.status = status;
        t.learningNudge = learningNudge;
        t.model = model;
        t.inputTokens = inputTokens;
        t.outputTokens = outputTokens;
        return t;
    }

    void classifyAs(Intent intent) {
        this.intent = intent;
    }

    public Long getId() { return id; }
    public Long getConversationId() { return conversationId; }
    public Role getRole() { return role; }
    public String getContent() { return content; }
    public Status getStatus() { return status; }
    public String getModel() { return model; }
    public Integer getInputTokens() { return inputTokens; }
    public Integer getOutputTokens() { return outputTokens; }
    public Intent getIntent() { return intent; }
    public Stage getStage() { return stage; }
    public String getPersona() { return persona; }

    ConversationTurn inStage(Stage stage) {
        this.stage = stage;
        return this;
    }
    public boolean isLearningNudge() { return learningNudge; }
    public Instant getCreatedAt() { return createdAt; }
}
