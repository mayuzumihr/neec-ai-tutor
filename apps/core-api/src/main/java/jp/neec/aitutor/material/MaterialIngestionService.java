package jp.neec.aitutor.material;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

/**
 * 資料の取り込み: 原本を保存 → テキスト抽出 → チャンク分割 → 埋め込み → material_chunk に保存。
 * 同じ資料の中身（material_content）は学習者をまたいで共用し、処理は 1 回だけ行う。原本と一覧の登録は学習者ごとに持つ。
 * いまはアップロードのリクエスト内で同期的に処理する（Cloud Run はレスポンス後の処理に CPU が割り当てられないため）。
 * 大きな資料で時間がかかるようになったら Cloud Tasks などの非同期処理に移す。
 */
@Service
public class MaterialIngestionService {

    private static final Logger log = LoggerFactory.getLogger(MaterialIngestionService.class);

    public static final long MAX_BYTES = 20L * 1024 * 1024;
    static final int MAX_CHUNKS = 2000;

    /** 文字の取り出し方・分け方（SPLITTER）を変えたら上げる。上げないと、以前の結果が使い回される */
    static final String RECIPE_VERSION = "v1";
    /** 同じ資料をほかの人が処理しているときに待つ長さ（web の中継は 300 秒で切れる） */
    private static final Duration WAIT = Duration.ofMinutes(4);
    /** 処理中のままこれより経ったら、止まったとみなして引き継ぐ（Cloud Run の要求は 300 秒で切れる） */
    private static final Duration STALE = Duration.ofMinutes(6);
    private static final Duration POLL = Duration.ofMillis(500);

    /** 日本語の句読点でも区切れるようにする（既定は英語の . ? ! と改行のみ） */
    private static final TokenTextSplitter SPLITTER = TokenTextSplitter.builder()
            .withChunkSize(500)
            .withChunkOverlap(50)
            .withMinChunkSizeChars(200)
            .withMinChunkLengthToEmbed(10)
            .withMaxNumChunks(MAX_CHUNKS)
            .withKeepSeparator(true)
            .withPunctuationMarks(List.of('。', '！', '？', '.', '!', '?', '\n'))
            .build();

    private final MaterialRepository materials;
    private final ChunkRepository chunks;
    private final ContentRepository contents;
    private final MaterialStorage storage;
    private final TextExtractor extractor;
    private final Embedder embedder;
    private final TransactionTemplate tx;

    public MaterialIngestionService(MaterialRepository materials, ChunkRepository chunks,
                                    ContentRepository contents, MaterialStorage storage, TextExtractor extractor, Embedder embedder, TransactionTemplate tx) {
        this.materials = materials;
        this.chunks = chunks;
        this.contents = contents;
        this.storage = storage;
        this.extractor = extractor;
        this.embedder = embedder;
        this.tx = tx;
    }

    /** 取り込みを最後まで行い、結果（READY / FAILED）を返す。同じ資料が登録済みならそれを返す（FAILED なら取り込み直す） */
    public Material ingest(Long userId, String filename, String contentType, byte[] content) {
        if (content.length == 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "空のファイルです");
        if (content.length > MAX_BYTES) {
            throw new ResponseStatusException(HttpStatus.CONTENT_TOO_LARGE, "ファイルは 20MB までです");
        }
        String name = sanitize(filename);
        String sha = sha256(content);

        Optional<Material> existing = materials.findByUserIdAndSha256(userId, sha);
        if (existing.isPresent() && existing.get().getStatus() != Material.Status.FAILED) {
            return existing.get();
        }
        String uri = storage.save(userId + "/" + sha + "/" + name, content, contentType);
        Material material = tx.execute(s -> {
            if (existing.isPresent()) {
                Material m = materials.findById(existing.get().getId()).orElseThrow();
                m.restartProcessing(uri);
                return m;
            }
            return materials.save(new Material(userId, name, contentType, content.length, sha, uri));
        });

        try {
            return attachOrProcess(material.getId(), name, contentType, content, sha);
        } catch (NoTextException e) {
            return fail(material.getId(), "テキストを取り出せませんでした（画像だけの PDF やスキャンした資料には未対応です）");
        } catch (RuntimeException e) {
            log.warn("material ingestion failed: material={} file={}", material.getId(), name, e);
            return fail(material.getId(), "資料の取り込みに失敗しました（" + e.getClass().getSimpleName() + "）");
        }
    }

    /** 同じ中身が処理済みならそれを使い、処理中なら終わるのを待つ。どちらでもなければ自分が処理する */
    private Material attachOrProcess(Long materialId, String name, String contentType, byte[] content, String sha) {
        String recipe = RECIPE_VERSION + (TextExtractor.isPdf(name, contentType) ? "|pdf|" : "|text|") + embedder.modelName();
        long deadline = System.nanoTime() + WAIT.toNanos();
        while (true) {
            Optional<ContentRepository.Content> found = contents.find(sha, recipe);
            if (found.isPresent() && found.get().ready()) {
                Material attached = tx.execute(s -> contents.lockReady(found.get().id())
                        ? ready(materialId, found.get().id(), found.get().pageCount(), found.get().chunkCount()) : null);
                if (attached != null) return attached;
                continue; // 直前に消された → もう一度
            }
            UUID claim = UUID.randomUUID();
            Optional<Long> mine = contents.claim(sha, recipe, claim, STALE);
            if (mine.isPresent()) {
                try {
                    return process(materialId, mine.get(), claim, name, contentType, content);
                } catch (RuntimeException e) {
                    contents.release(mine.get(), claim);
                    throw e;
                }
            }
            if (System.nanoTime() > deadline) throw new IllegalStateException("timed out waiting for shared content");
            try {
                Thread.sleep(POLL);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
    }

    private Material process(Long materialId, long contentId, UUID claim, String name, String contentType, byte[] content) {
        TextExtractor.Extracted extracted = extractor.extract(name, contentType, content);
        List<ChunkRepository.NewChunk> newChunks = split(extracted.pages());
        if (newChunks.isEmpty()) throw new NoTextException();
        List<float[]> vectors = embedder.embedDocuments(newChunks.stream().map(ChunkRepository.NewChunk::content).toList());
        List<ChunkRepository.NewChunk> embedded = new ArrayList<>(newChunks.size());
        for (int i = 0; i < newChunks.size(); i++) {
            ChunkRepository.NewChunk c = newChunks.get(i);
            embedded.add(new ChunkRepository.NewChunk(c.chunkIndex(), c.pageNumber(), c.content(), vectors.get(i)));
        }
        return tx.execute(s -> {
            if (!contents.markReady(contentId, claim, extracted.pageCount(), embedded.size())) {
                throw new IllegalStateException("content claim was taken over: " + contentId);
            }
            chunks.insertAll(contentId, embedder.modelName(), embedded);
            return ready(materialId, contentId, extracted.pageCount(), embedded.size());
        });
    }

    private Material ready(Long materialId, long contentId, Integer pageCount, int chunkCount) {
        Material m = materials.findById(materialId).orElseThrow();
        m.markReady(contentId, pageCount, chunkCount);
        return m;
    }

    private static class NoTextException extends RuntimeException {
    }

    /** ページ（PDF）または資料全体を、ページ番号を保ったままチャンクに分ける */
    static List<ChunkRepository.NewChunk> split(List<Document> pages) {
        List<ChunkRepository.NewChunk> out = new ArrayList<>();
        for (Document piece : SPLITTER.apply(pages)) {
            String text = piece.getText() == null ? "" : piece.getText().strip();
            if (text.isEmpty()) continue;
            Object page = piece.getMetadata().get(TextExtractor.PAGE_NUMBER);
            out.add(new ChunkRepository.NewChunk(out.size(),
                    page instanceof Number n ? n.intValue() : null, text, null));
        }
        if (out.size() > MAX_CHUNKS) {
            throw new IllegalStateException("too many chunks: " + out.size());
        }
        return out;
    }

    private Material fail(Long materialId, String message) {
        return tx.execute(s -> {
            Material m = materials.findById(materialId).orElseThrow();
            m.markFailed(message);
            return m;
        });
    }

    static String sanitize(String filename) {
        String base = filename == null ? "material" : filename.replace('\\', '/');
        base = base.substring(base.lastIndexOf('/') + 1).replaceAll("[\\p{Cntrl}]", "").strip();
        if (base.isEmpty()) base = "material";
        return base.length() > 200 ? base.substring(base.length() - 200) : base;
    }

    static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
