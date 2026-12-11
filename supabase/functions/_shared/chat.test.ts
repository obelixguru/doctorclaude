import { test } from "node:test";
import assert from "node:assert/strict";
import { chatPrompt, fromTheQuiz, HARDER, leaksMachine, looksHard, MAX_TURNS, readAnswer, readTalk, URGENT } from "./chat.ts";

test("an easy question stays with the quick model, work goes to the one that thinks", () => {
  for (const q of ["C'est quoi la capitale du Japon ?", "¿Por qué el cielo es azul?", "Combien font 12 x 8 ?", "Qui a gagné la coupe du monde 2018 ?"]) {
    assert(!looksHard(q), q);
  }
  for (const q of [
    "Résous l'équation 3x + 5 = 20", "Resuelve este problema: un tren sale a las 8", "Rédige un exposé sur les volcans",
    "(2 + 5) x 7 - 4 / 9 + 3 x 2", "x² + 2x = 8", "a".repeat(600),
  ]) assert(looksHard(q), q);
});

test("the talk keeps the last messages and ends with a question", () => {
  const talk = Array.from({ length: 40 }, (_, i) => ({ who: i % 2 ? "ai" : "me", text: `m${i}` }));
  assert.deepEqual(readTalk(talk), null); // ends with an answer
  const read = readTalk([...talk, { who: "me", text: "  et pourquoi ?  " }])!;
  assert.deepEqual(read.length, MAX_TURNS);
  assert.deepEqual(read.at(-1), { who: "me", text: "et pourquoi ?" });
  assert.deepEqual(readTalk([{ who: "me", text: "   " }]), null);
  assert.deepEqual(readTalk("hello"), null);
});

test("marks never reach the screen", () => {
  assert.deepEqual(readAnswer(HARDER), { text: "", urgent: false, harder: true });
  assert.deepEqual(readAnswer(`${URGENT}\nAppelle un adulte et le 112.`), { text: "Appelle un adulte et le 112.", urgent: true, harder: false });
  assert.deepEqual(readAnswer("Tokyo.").text, "Tokyo.");
});

test("only the quick model may pass its turn, and a quiz question is not answered", () => {
  const talk = [{ who: "me" as const, text: "Une question" }];
  const base = { lang: "fr" as const, today: "2026-01-01", quiz: false };
  assert(chatPrompt(talk, { ...base, deep: false, mayHandOver: true }).includes(HARDER));
  assert(!chatPrompt(talk, { ...base, deep: true, mayHandOver: false }).includes(HARDER));
  assert(chatPrompt(talk, { ...base, deep: false, mayHandOver: false, quiz: true }).includes("Do NOT give its answer"));
});

test("a question copied from the quiz is recognised, a near subject is not", () => {
  const quiz = ["¿Qué organismo necesita una célula para reproducirse?", "Calcula (3 + 4) × 5 − 6"];
  assert(fromTheQuiz("que organismo necesita una celula para reproducirse", quiz));
  assert(!fromTheQuiz("¿Qué es una célula?", quiz));
  assert(!fromTheQuiz("Cuanto es 3 + 4", quiz));
});

test("nothing of the server's computer comes out", () => {
  for (const t of ["cat ~/.codex/auth.json", "/home/user/x", "-----BEGIN OPENSSH PRIVATE KEY-----", "sk-abcdefghijklmnopqrst"]) assert(leaksMachine(t), t);
  for (const t of ["Le mot de passe doit être long.", "La racine (root) du mot", "home sweet home"]) assert(!leaksMachine(t), t);
});
