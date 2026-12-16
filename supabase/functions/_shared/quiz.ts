// The weekly school quiz that comes with the 2-week challenge: multiple-choice questions by subject, in French
// and in Spanish, at the level of a real class test. It can only ADD points to the challenge, a few, never take
// any away: what it is for is the next test.
//
// Everything here is pure: what to ask the model, how its answer is read, and what is refused. The model is
// never trusted on its own word. A second, blind pass answers the questions without seeing the solutions,
// and a question is kept only when both agree. What is still missing when the week comes is taken from the
// hand-written bank (mechabetics_quiz_bank).
//
// Each question then gets its help, the same way (written, then checked blind): a hint, a short lesson for
// who missed it, and ONE second question on the same idea. Right the second time, the point is won all the same.
//
// This is school, not treatment: a question about insulin, a glucose value or a dose is refused in code.
//
// A challenge can also carry a COURSE, outside the school programme: short videos, each followed by its own
// questions, written by hand and kept in the database like the bank. The questions of a video are taken only
// once the phone has said that the video was watched.

/** The second language of a region, where its schools teach one. */
export type RegionalCat = "basque" | "catalan" | "galician" | "valencian";
export type QuizCat = "math" | "science" | "world" | "spanish" | RegionalCat | "english";
export interface Both { fr: string; es: string }
export interface Again { q: Both; choices: Both[]; ok: number; why: Both }
/** A hint before answering, a short lesson after a mistake, and the second question that goes with it. */
export interface Help { tip?: Both; lesson: Both; again: Again }
export interface QuizQuestion extends Again, Partial<Help> { id: string; cat: QuizCat }
export interface QuizPack { id: string; questions: QuizQuestion[] }

/** A question before it has its place, and its id, in a week. */
export type Draft = Omit<QuizQuestion, "id">;
export type QuizMix = Partial<Record<QuizCat, number>>;

/** What a week is made of, by subject. A regional language takes its places from Spanish. */
export function quizMix(regional?: RegionalCat | null): QuizMix {
  return regional
    ? { math: 10, science: 8, world: 8, spanish: 5, [regional]: 4, english: 5 }
    : { math: 10, science: 8, world: 8, spanish: 9, english: 5 };
}
/** A finished day that is green in the calendar opens this many extra questions the day after. The phone knows
 *  which days are green; the questions are written ahead for every day of the week. */
export const GREEN_PER_DAY = 5;
/** The extra questions of week n are kept, and answered, as week GREEN + n. */
export const GREEN = 1000;
/** The course of challenge k is kept, and answered, as week COURSE + k. Never a week of questions. */
export const COURSE = 2000;
export const isGreen = (week: number) => week >= GREEN && week < COURSE;
export const isCourse = (week: number) => week >= COURSE;
export const plainWeek = (week: number) => isGreen(week) ? week - GREEN : week;
/** One question of each subject a day; the two languages of the region share theirs. */
export function greenMix(regional?: RegionalCat | null): QuizMix {
  return regional
    ? { math: 7, science: 7, world: 7, spanish: 4, [regional]: 3, english: 7 }
    : { math: 7, science: 7, world: 7, spanish: 7, english: 7 };
}
/** Asked a few at a time, one subject at a time, so that each answer comes back well within a minute. */
export const QUIZ_BATCH = 6;
export const DAYS_PER_WEEK = 7;
export const WEEKS_PER_CHALLENGE = 2;

const MAX_Q = 170;
const MAX_CHOICE = 70;
const MAX_WHY = 180;
const MAX_TIP = 140;
const MAX_LESSON = 420;
const MAX_LESSON_LINES = 6;
/** The second question of "x" is answered as "x/2". */
export const secondId = (id: string) => `${id}/2`;

/** Week 0 starts on the first day of the challenge. Negative before it. */
export function quizWeek(startDate: string, nowMs: number, tzOffsetMin: number): number {
  const local = new Date(nowMs + tzOffsetMin * 60000);
  const today = Date.UTC(local.getUTCFullYear(), local.getUTCMonth(), local.getUTCDate());
  const start = Date.parse(`${startDate.slice(0, 10)}T00:00:00Z`);
  return Math.floor(Math.round((today - start) / 86400000) / DAYS_PER_WEEK);
}

/** The first week of the challenge that week belongs to. */
export const firstWeekOfChallenge = (week: number) => Math.floor(week / WEEKS_PER_CHALLENGE) * WEEKS_PER_CHALLENGE;

/** Two questions that read the same once case, accents and punctuation are gone. */
export function sameKey(text: string): string {
  return (text || "").toLowerCase().normalize("NFD").replace(/[̀-ͯ]/g, "").replace(/[^a-z0-9]+/g, "");
}

const NOT_SCHOOL =
  /insulin|glyc[eé]mi|gluc[eé]mi|glucose|glucosa|diab[eè]t|hypo(?!t)|hipo(?!t|p)|hyperg|hiperg|\bdoses?\b|\bd[oó]sis\b|piq[uû]re|pinchazo|mg\/?dl/i;

/** Anything close to a treatment has no place in a school quiz. */
export function aboutTreatment(q: Draft): boolean {
  const texts = [q.q, q.why, ...q.choices, q.tip, q.lesson, ...(q.again ? [q.again.q, q.again.why, ...q.again.choices] : [])];
  return texts.some((t) => t && NOT_SCHOOL.test(`${t.fr} ${t.es}`));
}

/** In the order they are shown. */
const WHAT: Record<QuizCat, string> = {
  math: "maths: calculation with priorities and brackets, properties, problems with one or two steps",
  science: "biology and natural science: vocabulary, functions, classification, reading a simple experiment",
  world: "history and geography: periods and dates, causes, vocabulary, people and places, reading a timeline or a map",
  spanish: "Spanish as a school subject: word classes, syllables and written accents, spelling, verb forms, analysing a sentence",
  basque: "Basque as a school subject: cases, plurals, verb forms, vocabulary",
  catalan: "Catalan as a school subject: spelling, accents, apostrophes, articles, plurals, verb forms, vocabulary",
  galician: "Galician as a school subject: spelling, accents, articles, plurals, verb forms, vocabulary",
  valencian: "Valencian as a school subject: spelling, accents, apostrophes, articles, plurals, verb forms, vocabulary",
  english: "English as a foreign language, A1 to A2: verb forms, questions and negatives, pronouns, prepositions, vocabulary",
};
const REGIONAL: readonly string[] = ["basque", "catalan", "galician", "valencian"];

/** Whether a subject is one we know. */
export const isCat = (v: unknown): v is QuizCat => Object.hasOwn(WHAT, String(v));

/** The regional language on record, or null when there is none or it is not one we know. */
export function regionalCat(v: unknown): RegionalCat | null {
  return REGIONAL.includes(String(v)) ? v as RegionalCat : null;
}

export interface QuizAsk {
  /** Year and country, in the words of the school. */
  level: string;
  /** The programme of the year, term by term, when it is on record. */
  topics?: string | null;
  /** First day of the week the questions are for, to stay close to the programme of the moment. */
  weekOf: string;
  cat: QuizCat;
  count: number;
  /** Questions of that subject already asked, in Spanish. */
  avoid: string[];
  /** How the last ones went in that subject, first answers only. */
  past?: Results | null;
}

export interface Results { right: number; of: number; missed: string[] }

/** The first answers given so far in a subject: what decides how hard the next questions are. */
export function resultsIn(cat: QuizCat, weeks: { pack: QuizPack | null; answers: Record<string, number> | null }[]): Results {
  const out: Results = { right: 0, of: 0, missed: [] };
  for (const w of weeks) {
    for (const q of w.pack?.questions ?? []) {
      const a = w.answers?.[q.id];
      if (q.cat !== cat || a === undefined) continue;
      out.of++;
      if (a === q.ok) out.right++;
      else out.missed.push(q.q.es);
    }
  }
  return out;
}

/** The level that keeps the pupil playing: most answers right, some to learn from. */
function difficulty(r: Results | null | undefined): string {
  const share = r && r.of >= 4 ? r.right / r.of : null;
  const back = r?.missed.length
    ? `\n- Two of them come back to ideas this pupil missed, in other words and with other numbers: ${r.missed.slice(-6).map((q) => `"${q}"`).join("; ")}.`
    : "";
  if (share !== null && share < 0.6) {
    return `- This pupil found the last ones too hard (${r!.right} right out of ${r!.of}). Go back to the basics of the programme: one idea per question, one step, short sentences, easy numbers. No trap, no exception to a rule.${back}`;
  }
  if (share !== null && share > 0.85) return `- One of them is the hard question that closes a test: two or three steps.${back}`;
  return `- From easy to normal: one step for most of them, two steps for one at most.${back}`;
}

export function writePrompt(a: QuizAsk): { system: string; user: string } {
  return {
    system: "You are a secondary school teacher who writes multiple-choice questions to get pupils ready for their class tests. You answer with ONE JSON object and nothing else.",
    user: `Write ${a.count} questions for pupils in: ${a.level}. Subject "${a.cat}": ${WHAT[a.cat]}.
They are for the week of ${a.weekOf}.
${a.topics ? `The programme of the year: ${a.topics.slice(0, 1600)}\n` : ""}
Goal: whoever practises with these gets a good mark in the next test of that subject.
Level: a class test of that school year, as an ordinary pupil meets it: who listened in class gets seven or eight out of ten right. Not general knowledge, nothing the class has not reached by that week.
- About one in three asks for a rule or a definition. The others make the pupil APPLY it: calculate, classify, find the mistake, choose the right form, explain a short case.
${difficulty(a.past)}
- Spread them over different points of the programme, most of them from the last weeks of class.
- The three wrong choices are the mistakes pupils really make (a forgotten bracket, a wrong sign, two notions mixed up).

Rules:
- Every question in French (fr) AND in Spanish (es), same meaning. What is being tested (a Spanish word, an English sentence) stays in its own language in both. A question about a regional language says which one.
- Exactly 4 choices, all different, only ONE right. Never "all of the above".
- Facts that are certain and do not change with time. No opinion, no brand, no politics, no religion as belief.
- Question 150 characters at most, choice 60. "why" teaches the rule or shows the working in 160 characters at most, so that the pupil gets the next one right.
- Plain text: no LaTeX, no markdown. Powers as 2³, roots as √49, times as ×.
- Nothing about illness, medicine, insulin or sugar in the blood.
- Not one of these, already asked: ${a.avoid.slice(0, 60).map((q) => `"${q}"`).join("; ") || "none"}

JSON: {"questions":[{"cat":"${a.cat}","q":{"fr":"…","es":"…"},"choices":[{"fr":"…","es":"…"},{"fr":"…","es":"…"},{"fr":"…","es":"…"},{"fr":"…","es":"…"}],"ok":0,"why":{"fr":"…","es":"…"}}]}
"ok" is the place (0 to 3) of the right choice.`,
  };
}

const clean = (v: unknown, max: number): string | null => {
  const t = typeof v === "string" || typeof v === "number" ? String(v).replace(/\s+/g, " ").trim() : "";
  return t && t.length <= max ? t : null;
};
const both = (v: unknown, max: number): Both | null => {
  if (typeof v === "string" || typeof v === "number") { const t = clean(v, max); return t ? { fr: t, es: t } : null; }
  const o = (v ?? {}) as { fr?: unknown; es?: unknown };
  const fr = clean(o.fr, max), es = clean(o.es, max);
  return fr && es ? { fr, es } : null;
};

/** A lesson keeps its lines. */
const lines = (v: unknown): string | null => {
  const list = (typeof v === "string" ? v : "").split("\n").map((l) => l.replace(/\s+/g, " ").trim()).filter(Boolean);
  const t = list.join("\n");
  return t && t.length <= MAX_LESSON && list.length <= MAX_LESSON_LINES ? t : null;
};

/** One question as a model wrote it, or null when anything about it is off. */
export function readQuestion(raw: unknown, known?: QuizCat): Draft | null {
  const o = (raw ?? {}) as Record<string, unknown>;
  const cat = (known ?? o.cat) as QuizCat;
  if (!isCat(cat)) return null;
  const q = both(o.q, MAX_Q), why = both(o.why, MAX_WHY);
  const list = Array.isArray(o.choices) ? o.choices.map((c) => both(c, MAX_CHOICE)) : [];
  if (!q || !why || list.length !== 4 || list.some((c) => !c)) return null;
  const choices = list as Both[];
  const ok = Number(o.ok);
  if (!Number.isInteger(ok) || ok < 0 || ok > 3) return null;
  // Compared with their accents: "camión" and "camion" are two different answers in a spelling question.
  for (const lang of ["fr", "es"] as const) {
    if (new Set(choices.map((c) => c[lang].toLowerCase())).size !== 4) return null;
  }
  const out = { cat, q, choices, ok, why };
  return aboutTreatment(out) ? null : out;
}

export function readQuestions(text: string): Draft[] {
  let v: unknown;
  try { v = JSON.parse(text); } catch { return []; }
  const list = (v as { questions?: unknown })?.questions;
  return Array.isArray(list) ? list.map((q) => readQuestion(q)).filter((q): q is Draft => !!q) : [];
}

// ── The help that goes with each question ───────────────────────────────────────────────────────────────

/** Asked a few at a time: a lesson and a second question are longer to write than a question. */
export const HELP_BATCH = 4;

/** The questions of a pack that still have no lesson or no second question, but for those already right. */
export const withoutHelp = (pack: QuizPack | null | undefined, answers?: Record<string, number> | null): QuizQuestion[] =>
  (pack?.questions ?? []).filter((q) => (!q.lesson || !q.again) && answers?.[q.id] !== q.ok);

export function helpPrompt(level: string, list: QuizQuestion[]): { system: string; user: string } {
  const body = list.map((q, i) => JSON.stringify({ n: i + 1, subject: q.cat, q: q.q, choices: q.choices, right: q.choices[q.ok], why: q.why })).join("\n");
  return {
    system: "You are a patient secondary school teacher who helps a pupil understand a mistake. You answer with ONE JSON object and nothing else.",
    user: `Pupils in: ${level}. For each question below, write three things.

1. "tip": a hint to read BEFORE answering, 110 characters at most. It points to the method or the rule, and never gives the answer away: neither the right choice nor its words.
2. "lesson": a very short lesson for a pupil who got it wrong. 3 or 4 short lines separated by \\n, 320 characters at most in all: the idea in plain words, a concrete example (not the one of the question), then what to remember or the trick to not fall for it again. Simple words, short sentences, no blame, no "you were wrong".
3. "again": a SECOND question to check that the idea is understood. Same idea, but not the same question: other numbers, another word, another case. A little EASIER than the first one, and whoever read the lesson can answer it. 150 characters at most, exactly 4 choices of 60 characters at most, all different, only ONE right, "ok" its place (0 to 3), and "why" in 160 characters at most.

Rules:
- Everything in French (fr) AND in Spanish (es), same meaning. What is being tested (a Spanish word, an English sentence) stays in its own language in both.
- Facts that are certain. Plain text: no LaTeX, no markdown. Powers as 2³, times as ×.
- Nothing about illness, medicine, insulin or sugar in the blood.

${body}

JSON: {"help":[{"n":1,"tip":{"fr":"…","es":"…"},"lesson":{"fr":"…","es":"…"},"again":{"q":{"fr":"…","es":"…"},"choices":[{"fr":"…","es":"…"},{"fr":"…","es":"…"},{"fr":"…","es":"…"},{"fr":"…","es":"…"}],"ok":0,"why":{"fr":"…","es":"…"}}}]}`,
  };
}

/** The same question as its help says it, or null when the lesson or the second question is off. */
export function readHelp(q: QuizQuestion, raw: unknown): QuizQuestion | null {
  const o = (raw ?? {}) as { tip?: unknown; lesson?: { fr?: unknown; es?: unknown }; again?: unknown };
  const fr = lines(o.lesson?.fr), es = lines(o.lesson?.es);
  const second = readQuestion(o.again, q.cat);
  if (!fr || !es || !second || sameKey(second.q.es) === sameKey(q.q.es)) return null;
  const again: Again = { q: second.q, choices: second.choices, ok: second.ok, why: second.why };
  const out: QuizQuestion = { ...q, lesson: { fr, es }, again };
  // A hint that says the answer is no hint: the question does without one.
  const tip = both(o.tip, MAX_TIP);
  const says = (l: "fr" | "es") => { const k = sameKey(q.choices[q.ok][l]); return k.length >= 3 && sameKey(tip![l]).includes(k); };
  if (tip && !says("fr") && !says("es")) out.tip = tip;
  return aboutTreatment(out) ? null : out;
}

export function readHelps(list: QuizQuestion[], text: string): QuizQuestion[] {
  let v: unknown;
  try { v = JSON.parse(text); } catch { return []; }
  const help = (v as { help?: unknown })?.help;
  if (!Array.isArray(help)) return [];
  return list.map((q, i) => readHelp(q, help.find((h) => Number((h as { n?: unknown })?.n) === i + 1))).filter((q): q is QuizQuestion => !!q);
}

/** The pack with the help just written. Nothing else in it moves: the answers on record stay true. */
export function withHelp(pack: QuizPack, helped: QuizQuestion[]): QuizPack {
  const by = new Map(helped.map((q) => [q.id, q]));
  return {
    ...pack,
    questions: pack.questions.map((q) => {
      const h = by.get(q.id);
      return h && (!q.lesson || !q.again) ? { ...q, ...(h.tip ? { tip: h.tip } : {}), lesson: h.lesson, again: h.again } : q;
    }),
  };
}

/** The right answer is not always in the place the model likes best. */
export function shuffled<T extends Again>(q: T, rnd: () => number = Math.random): T {
  const order = [0, 1, 2, 3];
  for (let i = 3; i > 0; i--) {
    const j = Math.floor(rnd() * (i + 1));
    [order[i], order[j]] = [order[j], order[i]];
  }
  return { ...q, choices: order.map((k) => q.choices[k]), ok: order.indexOf(q.ok) };
}

const LETTERS = ["A", "B", "C", "D"];

/** The blind pass: the same questions, without their answers. */
export function checkPrompt(list: Again[]): { system: string; user: string } {
  const body = list.map((q, i) => `${i + 1}. ${q.q.es}\n${q.choices.map((c, k) => `${LETTERS[k]}) ${c.es}`).join("  ")}`).join("\n\n");
  return {
    system: "You check a school quiz. You answer with ONE JSON object and nothing else.",
    user: `For each question, work out the answer yourself, step by step for a calculation, and give the letter of the only right choice.
If no choice is right, if more than one could be accepted, or if the question is unclear, answer "?".

${body}

JSON: {"answers":{"1":"A","2":"?"}}`,
  };
}

/** Which questions the blind pass answered the same way. */
export function agreed<T extends Again>(list: T[], text: string): T[] {
  let answers: Record<string, unknown> = {};
  try { answers = (JSON.parse(text)?.answers ?? {}) as Record<string, unknown>; } catch { return []; }
  return list.filter((q, i) => String(answers[String(i + 1)] ?? "").trim().toUpperCase().charAt(0) === LETTERS[q.ok]);
}

/** Those never asked, whatever their punctuation, and each one once. */
export function neverAsked(list: Draft[], asked: string[]): Draft[] {
  const seen = new Set(asked.map(sameKey));
  return list.filter((q) => {
    const k = sameKey(q.q.es);
    if (seen.has(k)) return false;
    seen.add(k);
    return true;
  });
}

/** What the models have written so far for a week, by subject. */
export type QuizParts = Partial<Record<QuizCat, Draft[]>>;

/** The subjects still short of questions and by how many, the furthest behind first. */
export function stillToWrite(parts: QuizParts, mix: QuizMix): { cat: QuizCat; missing: number }[] {
  return (Object.entries(mix) as [QuizCat, number][])
    .map(([cat, n]) => ({ cat, missing: n - (parts[cat]?.length ?? 0) }))
    .filter((x) => x.missing > 0)
    .sort((a, b) => b.missing - a.missing);
}

/** The week as it is shown: subject by subject, what the models wrote first, then the bank for what is missing. */
export function buildPack(id: string, parts: QuizParts, bank: Draft[], mix: QuizMix): QuizPack | null {
  const used: string[] = [];
  const list: Draft[] = [];
  for (const cat of Object.keys(WHAT) as QuizCat[]) {
    const take = neverAsked([...(parts[cat] ?? []), ...bank.filter((q) => q.cat === cat)], used).slice(0, mix[cat] ?? 0);
    used.push(...take.map((q) => q.q.es));
    list.push(...take);
  }
  if (!list.length) return null;
  return {
    id,
    questions: list.map(({ cat, q, choices, ok, why, tip, lesson, again }, i) => ({
      id: `${id}-${i + 1}`, cat, q, choices, ok, why, ...(tip ? { tip } : {}), ...(lesson ? { lesson } : {}), ...(again ? { again } : {}),
    })),
  };
}

/** The same questions, day after day: each day has one of every subject. */
export function byDay(pack: QuizPack): QuizPack {
  const of = (...cats: string[]) => pack.questions.filter((q) => cats.includes(q.cat));
  const spanish = of("spanish"), regional = of(...REGIONAL);
  const languages = Array.from({ length: Math.max(spanish.length, regional.length) }, (_, i) => [spanish[i], regional[i]]).flat().filter((q) => !!q);
  const lists = [of("math"), of("science"), of("world"), languages, of("english")];
  const days = Math.max(...lists.map((l) => l.length));
  return { ...pack, questions: Array.from({ length: days }, (_, d) => lists.map((l) => l[d])).flat().filter((q): q is QuizQuestion => !!q) };
}

/** The answers on record plus the new ones. THE FIRST ANSWER COUNTS: one already given never changes. The second
 *  question is only for who missed the first, and it is answered once too. */
export function mergeAnswers(pack: QuizPack, known: Record<string, number>, sent: unknown): Record<string, number> {
  const out = { ...known };
  const add = (sent && typeof sent === "object" ? sent : {}) as Record<string, unknown>;
  const take = (id: string) => {
    const c = add[id];
    if (!Object.hasOwn(out, id) && typeof c === "number" && Number.isInteger(c) && c >= 0 && c <= 3) out[id] = c;
  };
  for (const q of pack.questions) {
    take(q.id);
    if (q.again && Object.hasOwn(out, q.id) && out[q.id] !== q.ok) take(secondId(q.id));
  }
  return out;
}

// ── A course ──────────────────────────────────────────────────────────────────────────────────────

/** One video of a course, or its passage from `start`, `seconds` long (0: the whole video), in whole seconds.
 *  `from` and `to`, optional, are the same passage to the tenth of a second (cut between two sentences): the
 *  app plays from `from` to `to` when they are there, and goes by `start` and `seconds` otherwise. */
export interface CourseLesson {
  id: string; title: Both; video: string; seconds: number; start?: number; from?: number; to?: number; channel?: string; about?: Both;
}
/** A question of a course, tied to the video that opens it. */
export interface CourseQuestion extends Again, Partial<Help> { id: string; cat: "ai"; part: string }
/** What one row of mechabetics_quiz holds for a course. `points`: everything right, on top of the quiz's. */
export interface CoursePack { id: string; kind: "course"; title: Both; points: number; lessons: CourseLesson[]; questions: CourseQuestion[] }

/** A watched video is answered as this "question", with 1. */
export const seenId = (lesson: string) => `seen/${lesson}`;

/** The challenge a course belongs to. */
export const courseChallenge = (week: number) => week - COURSE;

/** A pack that reads as a course: at least one video with a YouTube id, questions tied to its videos only. */
export function isCoursePack(raw: unknown): raw is CoursePack {
  const p = raw as CoursePack | null;
  if (!p || p.kind !== "course" || !Array.isArray(p.lessons) || !Array.isArray(p.questions)) return false;
  const ids = new Set(p.lessons.map((l) => l?.id));
  const whole = (n: unknown) => n === undefined || (Number.isInteger(n) && (n as number) >= 0);
  return p.lessons.length > 0 &&
    p.lessons.every((l) => typeof l?.id === "string" && /^[A-Za-z0-9_-]{11}$/.test(l?.video ?? "") && whole(l.start) && whole(l.seconds)) &&
    p.questions.every((q) => typeof q?.id === "string" && ids.has(q.part) && Array.isArray(q.choices) && Number.isInteger(q.ok));
}

/** The answers on record plus the new ones: the videos watched first, then the questions of a watched video
 *  only, with the same rules as a week (the first answer counts, one second question for who missed). */
export function mergeCourse(pack: CoursePack, known: Record<string, number>, sent: unknown): Record<string, number> {
  const out = { ...known };
  const add = (sent && typeof sent === "object" ? sent : {}) as Record<string, unknown>;
  for (const l of pack.lessons) {
    const k = seenId(l.id);
    if (!Object.hasOwn(out, k) && add[k] === 1) out[k] = 1;
  }
  const open = pack.questions.filter((q) => out[seenId(q.part)] === 1) as unknown as QuizQuestion[];
  return mergeAnswers({ id: pack.id, questions: open }, out, sent);
}
