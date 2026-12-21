package jp.neec.aitutor.material;

/** 他パッケージのテストからテスト用 PDF を作るための窓口 */
public final class MaterialApiTestsSupport {

    private MaterialApiTestsSupport() {
    }

    public static byte[] twoPagePdf(String page1, String page2) throws Exception {
        return MaterialApiTests.twoPagePdf(page1, page2);
    }
}
