package jp.neec.aitutor.material;

import com.google.cloud.storage.BlobId;
import com.google.cloud.storage.BlobInfo;
import com.google.cloud.storage.Storage;

/** Cloud Run 用: GCS バケットに保存する（認証は core-api SA / ADC） */
public class GcsMaterialStorage implements MaterialStorage {

    private final Storage storage;
    private final String bucket;

    public GcsMaterialStorage(Storage storage, String bucket) {
        this.storage = storage;
        this.bucket = bucket;
    }

    @Override
    public String save(String key, byte[] content, String contentType) {
        BlobInfo info = BlobInfo.newBuilder(BlobId.of(bucket, key)).setContentType(contentType).build();
        storage.create(info, content);
        return "gs://" + bucket + "/" + key;
    }

    @Override
    public void delete(String uri) {
        String prefix = "gs://" + bucket + "/";
        if (uri.startsWith(prefix)) storage.delete(BlobId.of(bucket, uri.substring(prefix.length())));
    }
}
