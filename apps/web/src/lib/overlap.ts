// 同時に話すモードで、先生の読み上げ中にマイクが拾った言葉を見分ける。
// 先生の声の拾い（スピーカーの音がマイクに入ったもの）→ 捨てる / 相づち → 先生は話し続ける / それ以外 → 先生を止めて答える

/** echo: 先生の声だけだった / backchannel: 「うん」などの相づち / speech: 学習者の発言（text は先生の声を除いたもの） */
export type Heard = { kind: "echo" } | { kind: "backchannel" } | { kind: "speech"; text: string };

const ECHO_RATE = 0.7; // 2 文字ずつの並びが、これだけ先生の言葉と重なれば拾った声とみなす
// 先生の言葉にない並びがこれだけ続けば、学習者の言葉とみなす（「（先生の言った用語）って何ですか」を拾い声にしない）
const OWN_RUN = 4;
const OWN_RATE = 0.2;
const BACKCHANNEL =
  /^(?:うん|ううん|うーん|んー?|はい|はーい|ええ|えー|へえ?ー?|ほう|ほお|ふむ|ふんふん|ふーん|あー?|ああ|おー?|おお|なるほど(?:ね|です|ですね)?|そうなんだ|そうなんですね|そうですか|そうですね|そっか|そうか|たしかに|確かに|了解(?:です)?|わかりました|分かりました|オッケー|OK)+$/i;

export function classifyHeard(heard: string, tutorText: string): Heard {
  // 先生の声と学習者の声が続けて入ることがあるので、文ごとに見て、先生の言葉だけの文を除く。
  // 除かないと、先生の言葉が学習者の発言（採点の根拠）として残ってしまう
  const sentences = heard.match(/[^。！？!?\n]+[。！？!?]*/g) ?? [];
  const tutor = bigrams(normalize(tutorText));
  const own = sentences.filter((s) => normalize(s) && !isEcho(normalize(s), tutor));
  if (own.length === 0) return { kind: "echo" };
  if (own.every((s) => BACKCHANNEL.test(normalize(s)))) return { kind: "backchannel" };
  return { kind: "speech", text: own.join("").trim() };
}

/**
 * 話している途中の書き起こしの見分け。短くて聞き違いが多いので、先生の言葉とほとんど重ならないときだけ発言とみなす。
 * unsure は、話し終わってから classifyHeard で決める
 */
export function classifyPartial(heard: string, tutorText: string): "echo" | "speech" | "unsure" {
  const s = normalize(heard);
  const kind = classifyHeard(heard, tutorText).kind;
  if (kind === "echo" && s) return "echo";
  if (kind !== "speech" || s.length < 4) return "unsure";
  const tutor = bigrams(normalize(tutorText));
  const grams = [...bigrams(s)];
  return grams.filter((g) => tutor.has(g)).length / grams.length <= OWN_RATE ? "speech" : "unsure";
}

function isEcho(s: string, tutor: Set<string>): boolean {
  // 「はい」のような短い言葉は、先生の言葉に偶然含まれるので見分けられない。相づちか発言として扱う
  if (s.length < 4) return false;
  let matched = 0;
  let run = 0;
  for (let i = 0; i + 1 < s.length; i++) {
    if (tutor.has(s.slice(i, i + 2))) {
      matched++;
      run = 0;
    } else if (++run >= OWN_RUN) return false;
  }
  return matched / (s.length - 1) >= ECHO_RATE;
}

function normalize(text: string): string {
  return text
    .normalize("NFKC")
    .toLowerCase()
    .replace(/[\s\p{P}\p{S}]/gu, "");
}

function bigrams(s: string): Set<string> {
  const out = new Set<string>();
  for (let i = 0; i + 1 < s.length; i++) out.add(s.slice(i, i + 2));
  return out;
}
