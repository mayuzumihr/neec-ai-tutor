package jp.neec.aitutor.api;

import jakarta.validation.constraints.NotBlank;
import java.io.IOException;
import java.time.Instant;
import java.util.List;
import jp.neec.aitutor.material.ChunkRepository;
import jp.neec.aitutor.material.Material;
import jp.neec.aitutor.material.MaterialIngestionService;
import jp.neec.aitutor.material.MaterialService;
import jp.neec.aitutor.unit.Unit;
import jp.neec.aitutor.unit.UnitService;
import jp.neec.aitutor.user.AppUserService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/materials")
@Validated
public class MaterialController {

    private final MaterialIngestionService ingestion;
    private final MaterialService materials;
    private final AppUserService users;
    private final UnitService unitService;

    public MaterialController(MaterialIngestionService ingestion, MaterialService materials, AppUserService users,
                              UnitService unitService) {
        this.ingestion = ingestion;
        this.materials = materials;
        this.users = users;
        this.unitService = unitService;
    }

    @GetMapping("/{id}/units")
    public List<Unit> units(@PathVariable Long id, @AuthenticationPrincipal OidcUser principal) {
        return unitService.list(id, userId(principal));
    }

    /** 単元構成を作る（作り直す）。LLM を呼ぶので数秒〜数十秒かかる */
    @PostMapping("/{id}/units")
    public List<Unit> generateUnits(@PathVariable Long id, @AuthenticationPrincipal OidcUser principal) {
        return unitService.generate(id, userId(principal));
    }

    /** 資料をアップロードして取り込む（取り込みが終わるまで待つ）。失敗しても 201 で status=FAILED と error を返す */
    @PostMapping(consumes = "multipart/form-data")
    public ResponseEntity<MaterialResponse> upload(@RequestParam("file") MultipartFile file,
                                                   @AuthenticationPrincipal OidcUser principal) throws IOException {
        Material m = ingestion.ingest(userId(principal), file.getOriginalFilename(), file.getContentType(),
                file.getBytes());
        return ResponseEntity.status(HttpStatus.CREATED).body(MaterialResponse.of(m));
    }

    @GetMapping
    public List<MaterialResponse> list(@AuthenticationPrincipal OidcUser principal) {
        return materials.list(userId(principal)).stream().map(MaterialResponse::of).toList();
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id, @AuthenticationPrincipal OidcUser principal) {
        materials.delete(id, userId(principal));
    }

    /** 資料の検索（動作確認用。先生の対話では内部で同じ検索を使う） */
    @GetMapping("/search")
    public List<ChunkRepository.Hit> search(@RequestParam @NotBlank String q,
                                            @RequestParam(defaultValue = "5") int limit,
                                            @AuthenticationPrincipal OidcUser principal) {
        return materials.search(userId(principal), q, Math.clamp(limit, 1, 20));
    }

    private Long userId(OidcUser principal) {
        return users.getByGoogleSub(principal.getSubject()).getId();
    }

    public record MaterialResponse(Long id, String filename, String status, String error, Integer pageCount,
                                   Integer chunkCount, long sizeBytes, Instant createdAt) {
        static MaterialResponse of(Material m) {
            return new MaterialResponse(m.getId(), m.getFilename(), m.getStatus().name(), m.getError(),
                    m.getPageCount(), m.getChunkCount(), m.getSizeBytes(), m.getCreatedAt());
        }
    }
}
