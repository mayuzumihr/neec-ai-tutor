package jp.neec.aitutor.material;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** ローカル開発用: ディレクトリに保存する */
public class LocalMaterialStorage implements MaterialStorage {

    private final Path root;

    public LocalMaterialStorage(Path root) {
        this.root = root.toAbsolutePath().normalize();
    }

    @Override
    public String save(String key, byte[] content, String contentType) {
        Path file = root.resolve(key).normalize();
        if (!file.startsWith(root)) throw new IllegalArgumentException("invalid key: " + key);
        try {
            Files.createDirectories(file.getParent());
            Files.write(file, content);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return file.toUri().toString();
    }

    @Override
    public void delete(String uri) {
        try {
            Path file = Path.of(java.net.URI.create(uri)).normalize();
            if (file.startsWith(root)) Files.deleteIfExists(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
