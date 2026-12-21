package jp.neec.aitutor.material;

import java.util.List;
import java.util.Locale;
import org.springframework.ai.document.Document;
import org.springframework.ai.reader.pdf.PagePdfDocumentReader;
import org.springframework.ai.reader.tika.TikaDocumentReader;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.stereotype.Component;

/**
 * 資料からテキストを取り出す。PDF はページごと（出典にページ番号を出すため）、それ以外は Tika で全体を 1 つに。
 * 返す Document の metadata の "page_number" にページ番号（PDF のみ）が入る。
 */
@Component
public class TextExtractor {

    public static final String PAGE_NUMBER = PagePdfDocumentReader.METADATA_START_PAGE_NUMBER;

    public record Extracted(List<Document> pages, Integer pageCount) {
    }

    public Extracted extract(String filename, String contentType, byte[] content) {
        ByteArrayResource resource = new ByteArrayResource(content) {
            @Override
            public String getFilename() {
                return filename;
            }
        };
        if (isPdf(filename, contentType)) {
            List<Document> pages = new PagePdfDocumentReader(resource).get();
            int pageCount = pages.stream()
                    .map(d -> d.getMetadata().get(PAGE_NUMBER))
                    .filter(Number.class::isInstance).mapToInt(n -> ((Number) n).intValue())
                    .max().orElse(pages.size());
            return new Extracted(nonBlank(pages), pageCount);
        }
        return new Extracted(nonBlank(new TikaDocumentReader(resource).get()), null);
    }

    private static boolean isPdf(String filename, String contentType) {
        return "application/pdf".equalsIgnoreCase(contentType)
                || (filename != null && filename.toLowerCase(Locale.ROOT).endsWith(".pdf"));
    }

    private static List<Document> nonBlank(List<Document> docs) {
        return docs.stream().filter(d -> d.getText() != null && !d.getText().isBlank()).toList();
    }
}
