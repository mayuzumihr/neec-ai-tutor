package jp.neec.aitutor.material;

import com.google.cloud.storage.StorageOptions;
import java.nio.file.Path;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class StorageConfig {

    @Bean
    MaterialStorage materialStorage(@Value("${tutor.storage.gcs-bucket:}") String bucket,
                                    @Value("${tutor.storage.local-dir:.data/materials}") String localDir) {
        if (!bucket.isBlank()) {
            return new GcsMaterialStorage(StorageOptions.getDefaultInstance().getService(), bucket);
        }
        return new LocalMaterialStorage(Path.of(localDir));
    }
}
