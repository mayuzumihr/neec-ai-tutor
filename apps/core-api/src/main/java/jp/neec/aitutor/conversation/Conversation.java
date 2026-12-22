package jp.neec.aitutor.conversation;

import jakarta.persistence.*;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import tools.jackson.databind.json.JsonMapper;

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

    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** 単元の学習なら単元（作り直されたら NULL）。ただの会話なら NULL */
    @Column(name = "unit_id")
    private Long unitId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "unit_snapshot")
    private String unitSnapshot;

    /** 学習開始時に確定した評価基準 */
    @Column(name = "rubric_id")
    private Long rubricId;

    @Enumerated(EnumType.STRING)
    private Stage stage;

    /** 学習者が履歴から消した日時（単元の学習だけ。教員の画面には残る） */
    @Column(name = "hidden_at")
    private Instant hiddenAt;

    protected Conversation() {
    }

    public Conversation(Long userId) {
        this.userId = userId;
    }

    /** 単元の学習として始める会話（段階は提示から） */
    public static Conversation forUnit(Long userId, UnitSnapshot unit, Long rubricId) {
        Conversation c = new Conversation(userId);
        c.unitId = unit.unitId();
        c.unitSnapshot = JSON.writeValueAsString(unit);
        c.rubricId = rubricId;
        c.stage = Stage.PRESENT;
        c.title = unit.title();
        return c;
    }

    void moveTo(Stage stage) {
        this.stage = stage;
        this.updatedAt = Instant.now();
    }

    void hide() {
        this.hiddenAt = Instant.now();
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
    public Long getUnitId() { return unitId; }
    public Long getRubricId() { return rubricId; }
    public Stage getStage() { return stage; }
    public boolean isStudy() { return stage != null; }
    public UnitSnapshot getUnitSnapshot() {
        return unitSnapshot == null ? null : JSON.readValue(unitSnapshot, UnitSnapshot.class);
    }
}
