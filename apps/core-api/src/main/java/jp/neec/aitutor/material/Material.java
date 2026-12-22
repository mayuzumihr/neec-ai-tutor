package jp.neec.aitutor.material;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "material")
public class Material {

    public enum Status { PROCESSING, READY, FAILED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false, updatable = false)
    private Long userId;

    @Column(nullable = false)
    private String filename;

    @Column(name = "content_type")
    private String contentType;

    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    @Column(nullable = false, length = 64)
    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.CHAR)
    private String sha256;

    @Column(name = "storage_uri", nullable = false, columnDefinition = "text")
    private String storageUri;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status = Status.PROCESSING;

    @Column(columnDefinition = "text")
    private String error;

    /** 共用する中身（material_content）。取り込みが終わるまで null */
    @Column(name = "content_id")
    private Long contentId;

    @Column(name = "page_count")
    private Integer pageCount;

    @Column(name = "chunk_count")
    private Integer chunkCount;

    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    protected Material() {
    }

    Material(Long userId, String filename, String contentType, long sizeBytes, String sha256, String storageUri) {
        this.userId = userId;
        this.filename = filename;
        this.contentType = contentType;
        this.sizeBytes = sizeBytes;
        this.sha256 = sha256;
        this.storageUri = storageUri;
    }

    void markReady(Long contentId, Integer pageCount, int chunkCount) {
        this.contentId = contentId;
        this.status = Status.READY;
        this.error = null;
        this.pageCount = pageCount;
        this.chunkCount = chunkCount;
        this.updatedAt = Instant.now();
    }

    void markFailed(String error) {
        this.status = Status.FAILED;
        this.error = error;
        this.updatedAt = Instant.now();
    }

    void restartProcessing(String storageUri) {
        this.status = Status.PROCESSING;
        this.error = null;
        this.storageUri = storageUri;
        this.updatedAt = Instant.now();
    }

    public Long getId() { return id; }
    public Long getUserId() { return userId; }
    public String getFilename() { return filename; }
    public String getContentType() { return contentType; }
    public long getSizeBytes() { return sizeBytes; }
    public String getSha256() { return sha256; }
    public String getStorageUri() { return storageUri; }
    public Status getStatus() { return status; }
    public String getError() { return error; }
    public Long getContentId() { return contentId; }
    public Integer getPageCount() { return pageCount; }
    public Integer getChunkCount() { return chunkCount; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
