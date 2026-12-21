package jp.neec.aitutor.conversation;

/** 単元の学習の段階。提示 → 座学 → 演習 → 確認 →（評価後）完了 */
public enum Stage {
    PRESENT("提示"), LECTURE("座学"), EXERCISE("演習"), CHECK("確認"), DONE("振り返り");

    private final String label;

    Stage(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** 学習者がボタンで進める次の段階。CHECK の次（DONE）は評価で進むので null */
    public Stage next() {
        return switch (this) {
            case PRESENT -> LECTURE;
            case LECTURE -> EXERCISE;
            case EXERCISE -> CHECK;
            case CHECK, DONE -> null;
        };
    }
}
