/** 先生の表情。public/characters/<先生の id>/<表情>.webp と同じ名前 */
export const MOODS = ["neutral", "explain", "think", "praise", "encourage"] as const;
export type Mood = (typeof MOODS)[number];

// 「正解ではありません」のような打ち消しを、ほめる表情にしない
export const PRAISE =
  /すごい|すばらしい|素晴らしい|その(通|とお)り(です|だ|！|!|。)|正解(です|だよ|！|!|。)|よくでき(まし|た|て)|いいところに気(づ|付)|よく(気づ|気付|考え|理解)|ばっちり|さすが/;
export const ENCOURAGE =
  /惜しい|おしい|大丈夫|焦ら(なくて|ず)|もう(少し|一度|一歩)|無理(を)?しない|難しいですよね|つらい|不安/;

/** 返答の書き出しから表情を選ぶ（見た目だけに使う。評価には関係しない） */
export function moodOfReply(content: string): Mood | null {
  const head = content.replace(/[*_#>`]/g, "").trimStart().slice(0, 60);
  if (ENCOURAGE.test(head)) return "encourage";
  if (PRAISE.test(head)) return "praise";
  return null;
}
