package jp.neec.aitutor.material;

/** 資料の原本の保存先。Cloud Run では GCS、ローカルではファイル（tutor.storage.gcs-bucket の有無で切り替え） */
public interface MaterialStorage {

    /** 保存して、後で読み出すための URI（gs://... / file:...）を返す */
    String save(String key, byte[] content, String contentType);

    void delete(String uri);
}
