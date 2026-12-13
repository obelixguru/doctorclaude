import test from "node:test";
import assert from "node:assert/strict";
import {
  aboutTreatment, agreed, buildPack, byDay, checkPrompt, COURSE, courseChallenge, type CoursePack, type Draft, firstWeekOfChallenge, GREEN, GREEN_PER_DAY, greenMix,
  helpPrompt, isCourse, isCoursePack, isGreen, plainWeek, mergeAnswers, mergeCourse, neverAsked, QUIZ_BATCH, type QuizCat, seenId,
  quizMix, type QuizParts, quizWeek, readHelps, readQuestion, readQuestions, regionalCat, resultsIn, sameKey, shuffled, stillToWrite, withHelp,
  withoutHelp, writePrompt,
} from "./quiz.ts";

const question = (i: number, cat = "math", ok = 0) => ({
  cat, q: { fr: `Question ${i} ?`, es: `¿Pregunta ${i}?` },
  choices: ["a", "b", "c", "d"].map((c) => ({ fr: `${c}${i}`, es: `${c}${i}` })), ok, why: { fr: "Parce que.", es: "Porque sí." },
});
const draft = (i: number, cat = "math", ok = 0) => readQuestion(question(i, cat, ok))!;

test("weeks are counted from the first day of the challenge, on the phone's own calendar", () => {
  const at = (s: string) => Date.parse(s);
  assert.equal(quizWeek("2027-02-08", at("2027-02-08T00:30:00+01:00"), 60), 0);
  assert.equal(quizWeek("2027-02-08", at("2027-02-14T23:59:00+01:00"), 60), 0);
  assert.equal(quizWeek("2027-02-08", at("2027-02-15T00:01:00+01:00"), 60), 1);
  assert.equal(quizWeek("2027-02-08", at("2027-02-07T23:59:00+01:00"), 60), -1);
  // Summer time started in between (28 March 2027): still whole weeks.
  assert.equal(quizWeek("2027-03-22", at("2027-03-29T00:05:00+02:00"), 120), 1);
  assert.deepEqual([0, 1, 2, 3, 4].map(firstWeekOfChallenge), [0, 0, 2, 2, 4]);
});

test("what a model wrote is refused at the slightest doubt", () => {
  assert.ok(readQuestion(question(1)));
  assert.equal(readQuestion({ ...question(1), cat: "cooking" }), null);
  assert.equal(readQuestion({ ...question(1), ok: 4 }), null);
  assert.equal(readQuestion({ ...question(1), ok: "x" }), null);
  assert.equal(readQuestion({ ...question(1), choices: question(1).choices.slice(0, 3) }), null);
  assert.equal(readQuestion({ ...question(1), choices: [question(1).choices[1], ...question(1).choices.slice(1)] }), null, "two choices alike");
  assert.equal(readQuestion({ ...question(1), q: { fr: "Seulement en français ?" } }), null);
  assert.equal(readQuestion({ ...question(1), q: { fr: "x".repeat(171), es: "x" } }), null);
  assert.equal(readQuestion(null), null);
  // Accents are the answer in a spelling question, and a figure may come as a number.
  assert.ok(readQuestion({ ...question(1, "spanish"), choices: ["camión", "camion", "camíon", "camiòn"] }));
  assert.ok(readQuestion({ ...question(1), choices: [1, 2, 3, 4] }));
  assert.deepEqual(readQuestions("not json"), []);
  assert.equal(readQuestions(JSON.stringify({ questions: [question(1), { cat: "math" }] })).length, 1);
});

test("a green day has one question of each subject, every day of the week", () => {
  for (const regional of [null, "valencian" as const]) {
    const mix = greenMix(regional);
    const parts: QuizParts = {};
    let i = 0;
    for (const [cat, n] of Object.entries(mix)) parts[cat as QuizCat] = Array.from({ length: n! }, () => draft(i++, cat));
    const pack = byDay(buildPack(`w${GREEN}`, parts, [], mix)!);
    assert.equal(pack.questions.length, 7 * GREEN_PER_DAY);
    assert.equal(new Set(pack.questions.map((q) => q.id)).size, 35, "each one once, under its own id");
    for (let d = 0; d < 7; d++) {
      const cats = pack.questions.slice(d * GREEN_PER_DAY, (d + 1) * GREEN_PER_DAY).map((q) => q.cat);
      assert.equal(new Set(cats).size, 5, cats.join());
      for (const c of ["math", "science", "world", "english"]) assert.ok((cats as string[]).includes(c), cats.join());
    }
  }
  assert.deepEqual([0, 3, GREEN, GREEN + 3].map((w) => [isGreen(w), plainWeek(w)]), [[false, 0], [false, 3], [true, 0], [true, 3]]);
});

test("a quiz never comes near the treatment", () => {
  const with_ = (fr: string, es = fr) => ({ ...draft(1), q: { fr, es } });
  for (const t of ["Combien d'insuline ?", "Ta glycémie idéale ?", "Une hypo, c'est…", "¿Qué dosis?", "La diabetes es…", "180 mg/dL, c'est…", "¿Una hipoglucemia?"]) {
    assert.equal(aboutTreatment(with_(t)), true, t);
  }
  for (const t of ["L'hypoténuse ?", "¿Dónde vive el hipopótamo?", "Une hypothèse, c'est…", "¿Qué órgano bombea la sangre?"]) {
    assert.equal(aboutTreatment(with_(t)), false, t);
  }
});

test("the order is shuffled and the right answer follows", () => {
  for (let k = 0; k < 40; k++) {
    const q = draft(k, "math", k % 4);
    const s = shuffled(q);
    assert.deepEqual(s.choices[s.ok], q.choices[q.ok]);
    assert.equal(new Set(s.choices.map((c) => c.es)).size, 4);
  }
});

test("only what the blind pass answers the same way is kept, and it never sees the solution", () => {
  const list = [draft(1, "math", 0), draft(2, "math", 2), draft(3, "math", 1), draft(4, "math", 3)];
  const { user } = checkPrompt(list);
  assert.ok(!user.includes("Porque") && !/"ok"/.test(user));
  assert.deepEqual(agreed(list, '{"answers":{"1":"A","2":"c) c2","3":"?","4":"B"}}').map((q) => q.q.es), ["¿Pregunta 1?", "¿Pregunta 2?"]);
  assert.deepEqual(agreed(list, "sorry"), []);
});

/** [n] questions of each subject of [mix], numbered apart from one [tag] to the next. */
const full = (mix: Partial<Record<QuizCat, number>>, tag = 0): QuizParts =>
  Object.fromEntries(Object.entries(mix).map(([cat, n], c) => [cat, Array.from({ length: n! }, (_, i) => draft(tag * 1000 + c * 100 + i, cat))]));

test("a week is written subject by subject, the furthest behind first", () => {
  const mix = quizMix();
  assert.ok(Object.values(mix).reduce((a, b) => a + b, 0) >= 40, "enough for a week of work");
  assert.deepEqual(stillToWrite({}, mix)[0], { cat: "math", missing: mix.math });
  const parts = { ...full(mix), english: full(mix).english!.slice(1) };
  assert.deepEqual(stillToWrite(parts, mix), [{ cat: "english", missing: 1 }]);
  assert.deepEqual(stillToWrite(full(mix), mix), []);
});

test("what the models have not written comes from the bank, and nothing is asked twice", () => {
  const mix = quizMix();
  const size = Object.values(mix).reduce((a, b) => a + b, 0);
  const bank: Draft[] = Object.values(full(mix, 1)).flat() as Draft[];
  const whole = buildPack("w3", full(mix), bank, mix)!;
  assert.equal(whole.questions.length, size);
  assert.deepEqual([...new Set(whole.questions.map((q) => q.cat))], ["math", "science", "world", "spanish", "english"], "by subject, always in the same order");
  assert.equal(new Set(whole.questions.map((q) => q.id)).size, size);
  assert.ok(!whole.questions.some((q) => bank.some((b) => b.q.es === q.q.es)), "the bank is not needed");
  // Three maths questions written, one of them also in the bank: the rest of the subject is the bank's.
  const parts = { math: [bank[0], draft(901), draft(902)] };
  const mixed = buildPack("bank-1-w4", parts, bank, mix)!;
  assert.equal(mixed.questions.length, size - 0);
  assert.deepEqual(mixed.questions.slice(0, 3).map((q) => q.q.es), [bank[0].q.es, "¿Pregunta 901?", "¿Pregunta 902?"]);
  assert.equal(new Set(mixed.questions.map((q) => sameKey(q.q.es))).size, size);
  // A short bank makes a short week, never an empty one.
  assert.equal(buildPack("x", {}, bank.slice(0, 4), mix)!.questions.length, 4);
  assert.equal(buildPack("x", {}, [], mix), null);
});

test("a question already asked, whatever its punctuation, is not asked again", () => {
  assert.deepEqual(neverAsked([draft(0), draft(1), draft(1)], ["¡PREGUNTA 0!"]).map((q) => q.q.es), ["¿Pregunta 1?"]);
});

test("the first answer counts, and nonsense is ignored", () => {
  const pack = buildPack("w0", { math: Array.from({ length: 10 }, (_, i) => draft(i)) }, [], quizMix())!;
  const [a, b, c] = pack.questions.map((q) => q.id);
  assert.deepEqual(mergeAnswers(pack, { [a]: 1 }, { [a]: 0, [b]: 2, [c]: 7, other: 1 }), { [a]: 1, [b]: 2 });
  assert.deepEqual(mergeAnswers(pack, { [a]: 1 }, null), { [a]: 1 });
  assert.deepEqual(mergeAnswers(pack, {}, { [a]: 0 }), { [a]: 0 }, "the first choice is an answer too");
});

/** A help as a model writes it, for the question number [n] of the list. */
const help = (n: number, over: object = {}) => ({
  n, tip: { fr: "Pense à la règle.", es: "Piensa en la regla." },
  lesson: { fr: "L'idée.\n Un  exemple.\n\nÀ retenir.", es: "La idea.\nUn ejemplo.\nPara recordar." },
  again: { ...question(500 + n, "math", 2), cat: undefined }, ...over,
});
const pack3 = () => buildPack("w0", { math: [draft(1), draft(2), draft(3)] }, [], quizMix())!;

test("a help is read whole or not at all, and the lesson keeps its lines", () => {
  const list = pack3().questions;
  const read = (h: unknown[]) => readHelps(list, JSON.stringify({ help: h }));
  const [one] = read([help(1)]);
  assert.equal(one.id, "w0-1");
  assert.equal(one.lesson!.fr, "L'idée.\nUn exemple.\nÀ retenir.");
  assert.deepEqual([one.tip!.es, one.again!.q.es, one.again!.ok], ["Piensa en la regla.", "¿Pregunta 501?", 2]);
  assert.equal(read([help(1), help(3)]).map((q) => q.id).join(), "w0-1,w0-3");
  assert.equal(read([help(2, { lesson: { fr: "x".repeat(421), es: "x" } })]).length, 0, "too long");
  assert.equal(read([help(2, { lesson: { fr: "Seulement en français" } })]).length, 0);
  assert.equal(read([help(2, { again: question(2) })]).length, 0, "the same question again");
  assert.equal(read([help(2, { again: { ...question(9), ok: 4 } })]).length, 0);
  assert.equal(read([help(2, { lesson: { fr: "L'insuline.", es: "La insulina." } })]).length, 0, "nothing about the treatment");
  // A hint that gives the answer away is dropped, the rest stays.
  const told = buildPack("w0", { math: [{ ...draft(1), choices: ["mitosis", "b", "c", "d"].map((c) => ({ fr: c, es: c })) }] }, [], quizMix())!.questions;
  const spoiled = readHelps(told, JSON.stringify({ help: [help(1, { tip: { fr: "C'est la mitosis !", es: "¡Es la mitosis!" } })] }));
  assert.deepEqual([spoiled.length, spoiled[0].tip], [1, undefined]);
  assert.deepEqual(readHelps(list, "sorry"), []);
});

test("the help goes into the pack, and nothing else moves", () => {
  const pack = pack3();
  assert.equal(withoutHelp(pack).length, 3);
  const [h] = readHelps(pack.questions, JSON.stringify({ help: [help(2)] }));
  const next = withHelp(pack, [{ ...h, q: { fr: "autre", es: "otra" }, ok: 3 }]);
  assert.deepEqual(withoutHelp(next).map((q) => q.id), ["w0-1", "w0-3"]);
  const { tip, lesson, again, ...same } = next.questions[1];
  assert.deepEqual(same, pack.questions[1]);
  assert.ok(tip && lesson && again);
  // Written once: a second help does not replace what was already read by the pupil.
  assert.deepEqual(withHelp(next, [{ ...h, lesson: { fr: "n", es: "n" } }]), next);
  // A pack made from questions that have their help keeps it.
  assert.equal(withoutHelp(buildPack("b", { math: next.questions }, [], quizMix())).length, 2);
  assert.deepEqual(withoutHelp(null), []);
  // Who was right needs no lesson: the first ones are answered 0 (right) and 3 (missed).
  assert.deepEqual(withoutHelp(pack, { "w0-1": 0, "w0-2": 3 }).map((q) => q.id), ["w0-2", "w0-3"]);
});

test("the second question is for who missed the first, and it is answered once", () => {
  const pack = withHelp(pack3(), readHelps(pack3().questions, JSON.stringify({ help: [help(1), help(2)] })));
  const sent = (known: Record<string, number>, s: object) => mergeAnswers(pack, known, s);
  assert.deepEqual(sent({ "w0-1": 3 }, { "w0-1/2": 2 }), { "w0-1": 3, "w0-1/2": 2 });
  assert.deepEqual(sent({}, { "w0-1/2": 2, "w0-1": 3 }), { "w0-1": 3, "w0-1/2": 2 }, "both sent together");
  assert.deepEqual(sent({ "w0-1": 0 }, { "w0-1/2": 2 }), { "w0-1": 0 }, "the first was right");
  assert.deepEqual(sent({}, { "w0-1/2": 2 }), {}, "the first has no answer");
  assert.deepEqual(sent({ "w0-1": 3, "w0-1/2": 1 }, { "w0-1/2": 2 }), { "w0-1": 3, "w0-1/2": 1 }, "never a third time");
  assert.deepEqual(sent({ "w0-3": 3 }, { "w0-3/2": 2 }), { "w0-3": 3 }, "no second question, no second answer");
});

test("the next questions follow how the last ones went", () => {
  const pack = buildPack("w0", { math: Array.from({ length: 6 }, (_, i) => draft(i)), english: [draft(90, "english")] }, [], quizMix())!;
  const ids = pack.questions.map((q) => q.id);
  const weeks = (right: number, of: number) => [{ pack, answers: Object.fromEntries(ids.slice(0, of).map((id, i) => [id, i < right ? 0 : 1])) }, { pack: null, answers: null }];
  const r = resultsIn("math", weeks(2, 6));
  assert.deepEqual([r.right, r.of, r.missed.length], [2, 6, 4]);
  assert.deepEqual(resultsIn("english", weeks(2, 6)), { right: 0, of: 0, missed: [] });
  const ask = (right: number, of: number) =>
    writePrompt({ level: "x", weekOf: "2027-02-15", cat: "math", count: 6, avoid: [], past: resultsIn("math", weeks(right, of)) }).user;
  assert.match(ask(2, 6), /too hard \(2 right out of 6\).*basics/s);
  assert.match(ask(2, 6), /come back to ideas this pupil missed.*¿Pregunta 5\?/s);
  assert.doesNotMatch(ask(2, 6), /hard question that closes/);
  assert.match(ask(6, 6), /hard question that closes a test/);
  assert.match(ask(4, 6), /easy to normal/);
  assert.match(ask(0, 2), /easy to normal/, "two answers say nothing yet");
});

test("the help is asked for the questions alone", () => {
  const { system, user } = helpPrompt("5º de primaria, España", pack3().questions.slice(0, 2));
  assert.match(user, /"n":2/);
  assert.doesNotMatch(user, /"n":3|w0-/);
  assert.match(user, /never gives the answer away/);
  assert.doesNotMatch(system + user, /glyc|diab|\bname|nickname|weight/i);
});

test("what is sent to a model: the school year, its programme and one subject, nothing about the person", () => {
  const { system, user } = writePrompt({ level: "5º de primaria, España", topics: "TERM 1: fracciones", weekOf: "2027-02-15", cat: "math", count: QUIZ_BATCH, avoid: ["¿Pregunta 1?"] });
  assert.match(user, /5º de primaria, España/);
  assert.match(user, /TERM 1: fracciones/);
  assert.match(user, /Write 6 questions .* Subject "math"/);
  assert.match(user, /class test of that school year/);
  assert.match(user, /nothing the class has not reached/);
  assert.match(user, /¿Pregunta 1\?/);
  assert.doesNotMatch(system + user, /glyc|diab|\bname|nickname|weight/i);
});

test("a regional language has its own place only where the school teaches one", () => {
  const sum = (m: object) => Object.values(m).reduce((a, b) => a + b, 0);
  assert.equal(quizMix().galician, undefined);
  assert.ok(quizMix("galician").galician! > 0);
  assert.equal(sum(quizMix("galician")), sum(quizMix()));
  assert.deepEqual([regionalCat("basque"), regionalCat("latin"), regionalCat(null), regionalCat("math")], ["basque", null, null, null]);
  const mix = quizMix("galician");
  assert.deepEqual([...new Set(buildPack("w3", full(mix), [], mix)!.questions.map((q) => q.cat))], ["math", "science", "world", "spanish", "galician", "english"]);
});

// ── A course ──

const both = (t: string) => ({ fr: t, es: t });
const course = (): CoursePack => ({
  id: "course-test", kind: "course", title: both("Cours"), points: 1,
  lessons: [
    { id: "l1", title: both("Un"), video: "abcdefghijk", seconds: 120 },
    { id: "l2", title: both("Deux"), video: "ABCDEFGHIJ_", seconds: 300 },
  ],
  questions: [
    { id: "c1", cat: "ai", part: "l1", q: both("?"), choices: [both("a"), both("b")], ok: 1, why: both(""), lesson: both("x"), again: { q: both("?"), choices: [both("a"), both("b")], ok: 0, why: both("") } },
    { id: "c2", cat: "ai", part: "l2", q: both("?"), choices: [both("a"), both("b")], ok: 0, why: both("") },
  ],
});

test("a course is a row of its own: never a week, never extra questions", () => {
  assert.equal(isCourse(COURSE + 1), true);
  assert.equal(isGreen(COURSE + 1), false);
  assert.equal(isGreen(GREEN + 3), true);
  assert.equal(isCourse(GREEN + 3), false);
  assert.equal(courseChallenge(COURSE + 1), 1);
});

test("a course reads only with YouTube ids and questions tied to its videos", () => {
  assert.equal(isCoursePack(course()), true);
  assert.equal(isCoursePack({ ...course(), kind: undefined }), false);
  assert.equal(isCoursePack({ ...course(), lessons: [] }), false);
  assert.equal(isCoursePack({ ...course(), lessons: [{ ...course().lessons[0], video: "<script>x</script>" }] }), false);
  assert.equal(isCoursePack({ ...course(), questions: [{ ...course().questions[0], part: "l9" }] }), false);
  // A passage of a video: where it starts, in whole seconds.
  const passage = (start: unknown) => ({ ...course(), lessons: [{ ...course().lessons[0], start, seconds: 30 }, course().lessons[1]] });
  assert.equal(isCoursePack(passage(33)), true);
  assert.equal(isCoursePack(passage(-1)), false);
  assert.equal(isCoursePack(passage("33")), false);
  assert.equal(isCoursePack(passage(1.5)), false);
});

test("the questions of a video are taken only once the video was watched", () => {
  const p = course();
  // Answered before watching: refused.
  assert.deepEqual(mergeCourse(p, {}, { c1: 1 }), {});
  // Watched and answered in the same call: both kept.
  assert.deepEqual(mergeCourse(p, {}, { [seenId("l1")]: 1, c1: 0 }), { "seen/l1": 1, c1: 0 });
  // The second question of a missed one, then nothing more: the first answer counts.
  const known = { "seen/l1": 1, c1: 0 };
  assert.deepEqual(mergeCourse(p, known, { c1: 1, "c1/2": 0 }), { ...known, "c1/2": 0 });
  // Another video is still closed; a "seen" that is not 1 means nothing.
  assert.deepEqual(mergeCourse(p, known, { c2: 0, [seenId("l2")]: 2 }), known);
  assert.deepEqual(mergeCourse(p, known, { [seenId("l9")]: 1 }), known);
});
