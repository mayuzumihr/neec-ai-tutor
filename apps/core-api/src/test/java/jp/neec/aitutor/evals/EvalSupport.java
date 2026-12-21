package jp.neec.aitutor.evals;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Function;
import java.util.stream.Stream;
import org.yaml.snakeyaml.Yaml;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/** /evals の読み込み・並列実行・結果の保存・前回との比較 */
final class EvalSupport {

    /** リポジトリ直下の evals/（テストは apps/core-api で実行される） */
    static final Path EVALS_DIR = Path.of("../../evals").toAbsolutePath().normalize();
    static final Path RESULTS_DIR = EVALS_DIR.resolve("results");

    static final JsonMapper JSON = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build();

    private EvalSupport() {
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> loadSuite(String file) throws IOException {
        try (InputStream in = Files.newInputStream(EVALS_DIR.resolve(file))) {
            return (Map<String, Object>) new Yaml().load(in);
        }
    }

    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> cases(Map<String, Object> suite) {
        return (List<Map<String, Object>>) suite.get("cases");
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> passCriteria(Map<String, Object> suite) {
        return (Map<String, Object>) suite.getOrDefault("pass_criteria", Map.of());
    }

    /** ケースを並列に実行する（結果はケースの順に並ぶ）。LLM のレート制限を考えて並列数は控えめ */
    static <T> List<T> runParallel(List<Map<String, Object>> cases, int threads,
                                   Function<Map<String, Object>, T> run) throws Exception {
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            List<Future<T>> futures = new ArrayList<>();
            for (Map<String, Object> c : cases) {
                futures.add(pool.submit(() -> run.apply(c)));
            }
            List<T> results = new ArrayList<>();
            for (Future<T> f : futures) {
                results.add(f.get());
            }
            return results;
        }
    }

    static String sha256Short(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(d).substring(0, 12);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static String gitCommit() {
        try {
            Process p = new ProcessBuilder("git", "rev-parse", "--short", "HEAD").redirectErrorStream(true).start();
            String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip();
            boolean dirty = new ProcessBuilder("git", "status", "--porcelain").start()
                    .getInputStream().readAllBytes().length > 0;
            return p.waitFor() == 0 ? out + (dirty ? "+dirty" : "") : "unknown";
        } catch (IOException | InterruptedException e) {
            return "unknown";
        }
    }

    /** 直前の結果ファイル（同じスイートで最新のもの） */
    static Optional<Path> previousResult(String suite) throws IOException {
        if (!Files.isDirectory(RESULTS_DIR)) return Optional.empty();
        try (Stream<Path> files = Files.list(RESULTS_DIR)) {
            return files.filter(p -> p.getFileName().toString().startsWith(suite + "-")
                            && p.getFileName().toString().endsWith(".json"))
                    .max(Path::compareTo);
        }
    }

    /** 結果を evals/results/<suite>-<日時>.json に保存し、前回との差分（合否が変わったケース）を返す */
    static List<String> saveAndCompare(String suite, Map<String, Object> result) throws IOException {
        Optional<Path> previous = previousResult(suite);
        Files.createDirectories(RESULTS_DIR);
        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        Path file = RESULTS_DIR.resolve(suite + "-" + stamp + ".json");
        JSON.writeValue(file.toFile(), result);
        System.out.println("saved: " + file);

        List<String> diffs = new ArrayList<>();
        if (previous.isEmpty()) {
            diffs.add("（前回の結果なし）");
            return diffs;
        }
        JsonNode prev = JSON.readTree(previous.get().toFile());
        Map<String, Boolean> prevPass = new LinkedHashMap<>();
        prev.get("cases").forEach(c -> prevPass.put(c.get("id").asString(), c.get("pass").asBoolean()));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> now = (List<Map<String, Object>>) result.get("cases");
        for (Map<String, Object> c : now) {
            String id = (String) c.get("id");
            Boolean before = prevPass.get(id);
            boolean after = (Boolean) c.get("pass");
            if (before == null) diffs.add("NEW   " + id + (after ? " (pass)" : " (FAIL)"));
            else if (before && !after) diffs.add("WORSE " + id + " pass → FAIL");
            else if (!before && after) diffs.add("BETTER " + id + " FAIL → pass");
        }
        diffs.add(0, "前回: " + previous.get().getFileName() + "（" + prev.get("summary") + "）");
        return diffs;
    }
}
