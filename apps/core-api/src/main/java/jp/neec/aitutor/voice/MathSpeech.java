package jp.neec.aitutor.voice;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 文の中の LaTeX の式（$x^2$ など）を、読み上げ用の言葉に直す。独立した式（$$…$$）は読まない（画面に大きく出るため） */
final class MathSpeech {

    private MathSpeech() {
    }

    private static final Pattern DISPLAY = Pattern.compile("\\$\\$[\\s\\S]*?(\\$\\$|$)|\\\\\\[[\\s\\S]*?(\\\\\\]|$)");
    // web の lib/math.ts と同じ見分け方（「$5 と $10」や「$HOME/$USER」は式とみなさない）
    private static final Pattern INLINE = Pattern.compile(
            "\\\\\\((.+?)\\\\\\)|(?<![\\\\$A-Za-z0-9_])\\$(?![\\s$])((?:\\\\.|[^$\\n\\\\])+?)(?<!\\s)\\$(?![A-Za-z0-9_$])");
    private static final Pattern TEXT = Pattern.compile("\\\\(?:text|mathrm|mathbf|textbf|mathit|operatorname|boldsymbol|vec|hat|bar|overline)\\{([^{}]*)\\}");
    private static final Pattern JAPANESE = Pattern.compile("[\\p{IsHiragana}\\p{IsKatakana}\\p{IsHan}]");
    private static final Pattern SYMBOL = Pattern.compile("[\\\\^_=+*/<>(){}!-]");
    private static final Pattern SHORT = Pattern.compile("\\d+(\\.\\d+)?|\\d*[A-Za-z]{1,2}'?");

    private static final String GROUP = "\\{([^{}]*)\\}";
    private static final Pattern FRAC = Pattern.compile("\\\\[dt]?frac\\s*" + GROUP + "\\s*" + GROUP);
    private static final Pattern ROOT = Pattern.compile("\\\\sqrt\\s*" + GROUP);
    private static final Pattern POWER = Pattern.compile("\\^\\s*(?:" + GROUP + "|(\\\\?[A-Za-z]+|\\d))");
    private static final Pattern INDEX = Pattern.compile("_\\s*(?:" + GROUP + "|(\\\\?[A-Za-z]+|\\d))");
    private static final Pattern RANGE = Pattern.compile(
            "\\\\(sum|prod|int)\\s*(?:\\\\limits)?_\\s*(?:" + GROUP + "|(\\w))\\s*\\^\\s*(?:" + GROUP + "|(\\\\?\\w+))");

    private static final Map<String, String> WORDS = new LinkedHashMap<>();
    static {
        String[] w = {"\\times", "かける", "\\cdot", "かける", "\\div", "わる", "\\pm", "プラスマイナス", "\\leq", "小なりイコール",
                "\\geq", "大なりイコール", "\\neq", "ノットイコール", "\\approx", "ニアリーイコール", "\\equiv", "合同", "\\infty", "無限大",
                "\\sum", "シグマ", "\\prod", "総乗", "\\int", "インテグラル", "\\partial", "ラウンド", "\\nabla", "ナブラ",
                "\\rightarrow", "から", "\\Rightarrow", "ならば", "\\in", "属する", "\\cup", "または", "\\cap", "かつ",
                "\\land", "かつ", "\\lor", "または", "\\lnot", "ノット", "\\neg", "ノット", "\\ldots", "、", "\\cdots", "、", "\\dots", "、",
                "\\alpha", "アルファ", "\\beta", "ベータ", "\\gamma", "ガンマ", "\\delta", "デルタ", "\\Delta", "デルタ",
                "\\epsilon", "イプシロン", "\\varepsilon", "イプシロン", "\\eta", "イータ", "\\theta", "シータ", "\\lambda", "ラムダ",
                "\\mu", "ミュー", "\\pi", "パイ", "\\rho", "ロー", "\\sigma", "シグマ", "\\Sigma", "シグマ", "\\tau", "タウ",
                "\\phi", "ファイ", "\\varphi", "ファイ", "\\omega", "オメガ", "\\Omega", "オメガ",
                "\\sin", "サイン", "\\cos", "コサイン", "\\tan", "タンジェント", "\\log", "ログ", "\\ln", "ログ", "\\exp", "エクスポネンシャル",
                "\\lim", "リミット", "\\max", "マックス", "\\min", "ミニマム", "\\to", "から", "\\le", "小なりイコール", "\\ge", "大なりイコール",
                "\\ne", "ノットイコール", "\\bmod", "モッド", "\\mod", "モッド"};
        for (int i = 0; i < w.length; i += 2) WORDS.put(w[i], w[i + 1]);
    }

    static String replace(String text) {
        String s = DISPLAY.matcher(text).replaceAll("");
        return INLINE.matcher(s).replaceAll(m -> {
            boolean paren = m.group(1) != null;
            String tex = paren ? m.group(1) : m.group(2);
            return Matcher.quoteReplacement(paren || looksLikeMath(tex) ? speak(tex) : m.group());
        });
    }

    private static boolean looksLikeMath(String tex) {
        String bare = TEXT.matcher(tex).replaceAll("");
        if (JAPANESE.matcher(bare).find()) return false;
        return SYMBOL.matcher(bare).find() ? !bare.matches("^[A-Z_]{2,}[/=].*") : SHORT.matcher(bare).matches();
    }

    static String speak(String tex) {
        String s = tex.replaceAll("\\\\(left|right|big|Big|displaystyle|,|;|:|!|quad|qquad)(?![A-Za-z])", " ");
        s = TEXT.matcher(s).replaceAll("$1");
        // 内側から順に直す（分数の中の累乗など）
        for (int i = 0; i < 6; i++) {
            String before = s;
            s = RANGE.matcher(s).replaceAll(m -> Matcher.quoteReplacement(" " + WORDS.get("\\" + m.group(1)) + " "
                    + first(m.group(2), m.group(3)) + " から " + first(m.group(4), m.group(5)) + " まで、 "));
            s = POWER.matcher(s).replaceAll(m -> Matcher.quoteReplacement("の" + first(m.group(1), m.group(2)) + "乗 "));
            s = INDEX.matcher(s).replaceAll(m -> Matcher.quoteReplacement(" " + first(m.group(1), m.group(2)) + " "));
            s = ROOT.matcher(s).replaceAll(m -> Matcher.quoteReplacement(" ルート " + m.group(1) + " "));
            s = FRAC.matcher(s).replaceAll(m -> Matcher.quoteReplacement(" " + m.group(2) + " 分の " + m.group(1) + " "));
            if (s.equals(before)) break;
        }
        for (var w : WORDS.entrySet()) {
            s = s.replaceAll(Pattern.quote(w.getKey()) + "(?![A-Za-z])", Matcher.quoteReplacement(" " + w.getValue() + " "));
        }
        s = s.replaceAll("\\\\([%#&_{}])", "$1").replaceAll("\\\\[A-Za-z]+", " ").replaceAll("[{}\\\\]", " ");
        s = s.replace("!", "の階乗").replace("=", " イコール ").replace("+", " プラス ").replace("-", " マイナス ")
                .replace("<", " 小なり ").replace(">", " 大なり ").replace("*", " かける ").replace("/", " わる ");
        return s.replaceAll("\\s+", " ").strip();
    }

    private static String first(String a, String b) {
        return (a != null ? a : b).strip();
    }
}
