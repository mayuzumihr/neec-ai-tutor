package jp.neec.aitutor.unit;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import jp.neec.aitutor.material.Material;
import jp.neec.aitutor.material.MaterialIngestionService;
import jp.neec.aitutor.user.AppUserService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * 実際の Gemini で単元構成を作る（課金あり）。
 * 実行: RUN_LLM_TESTS=true ./mvnw test -Dtest=UnitPlannerLiveTests
 */
@SpringBootTest(properties = {"tutor.storage.gcs-bucket=", "tutor.storage.local-dir=target/test-materials"})
@EnabledIfEnvironmentVariable(named = "RUN_LLM_TESTS", matches = "true")
class UnitPlannerLiveTests {

    @Autowired
    MaterialIngestionService ingestion;

    @Autowired
    UnitService unitService;

    @Autowired
    AppUserService users;

    @Test
    void plansUnitsCoveringWholeMaterial() {
        StringBuilder md = new StringBuilder("# Git 入門\n\n");
        String[][] sections = {
                {"リポジトリを作る", "git init でリポジトリを作ります。.git ディレクトリに履歴が保存されます。git clone で既存のリポジトリを複製できます。"},
                {"変更を記録する", "git add で変更をステージし、git commit で記録します。git status で状態を、git diff で差分を確認します。コミットメッセージは変更の理由を書きます。"},
                {"履歴を見る", "git log で履歴を見ます。--oneline で 1 行表示、--graph で分岐を表示します。git show で 1 つのコミットの内容を見ます。"},
                {"ブランチ", "git switch -c でブランチを作って切り替えます。ブランチは作業を分けるための軽い仕組みです。git branch で一覧を見ます。"},
                {"マージと衝突", "git merge でブランチを取り込みます。同じ箇所を変更していると衝突し、手で直してから git add と git commit で解決します。"},
                {"リモート", "git remote add でリモートを登録し、git push で送り、git pull で取り込みます。pull は fetch と merge を合わせたものです。"},
        };
        for (String[] s : sections) {
            md.append("## ").append(s[0]).append("\n\n");
            for (int i = 0; i < 6; i++) md.append(s[1]).append(' ');
            md.append("\n\n");
        }
        Long userId = users.upsertOnLogin("unit-live-" + UUID.randomUUID(), "u@example.com", "u").getId();
        Material m = ingestion.ingest(userId, "git-intro.md", "text/markdown", md.toString().getBytes(StandardCharsets.UTF_8));
        System.out.println("chunks=" + m.getChunkCount());

        var units = unitService.generate(m.getId(), userId);
        units.forEach(u -> System.out.printf("%d. %s [%d-%d] %s%n   %s%n", u.position(), u.title(), u.chunkFrom(),
                u.chunkTo(), u.model(), String.join(" / ", u.objectives())));
        assertThat(units).isNotEmpty();
        assertThat(units.getFirst().chunkFrom()).isZero();
        assertThat(units.getLast().chunkTo()).isEqualTo(m.getChunkCount() - 1);
        assertThat(units).allSatisfy(u -> assertThat(u.objectives()).isNotEmpty());
    }
}
