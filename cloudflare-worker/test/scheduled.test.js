/**
 * Tests del constructor puro de posts programados (buildScheduledPostFields).
 * La publicación real (Firestore REST + commit) se prueba en emulador/CI;
 * aquí se fija el contrato de campos que el Worker escribirá.
 */
import { test, describe } from "node:test";
import assert from "node:assert/strict";

import { buildScheduledPostFields } from "../src/index.js";

describe("buildScheduledPostFields", () => {
  test("texto: campos listos para posts con contadores en cero", () => {
    const fields = buildScheduledPostFields({
      authorUid: "u1", kind: "text", caption: "hola #vivid",
      username: "ana", isPrivate: false, textStyleId: "sunset",
      visibility: "public", hashtags: ["vivid"]
    }, 1000);
    assert.equal(fields.userId, "u1");
    assert.equal(fields.postType, "text");
    assert.equal(fields.provider, "text");
    assert.equal(fields.likesCount, 0);
    assert.equal(fields.commentsCount, 0);
    assert.equal(fields.timestamp, 1000);
    assert.deepEqual(fields.hashtags, ["vivid"]);
    assert.equal(fields.captionFold, "hola #vivid");
  });

  test("foto: exige imageUrl y conserva storageKey", () => {
    assert.equal(buildScheduledPostFields({ authorUid: "u1", kind: "photo" }, 1), null);
    const fields = buildScheduledPostFields({
      authorUid: "u1", kind: "photo", caption: "foto",
      imageUrl: "https://b2.example/x.jpg", storageKey: "posts/u1/x.jpg"
    }, 2);
    assert.equal(fields.imageUrl, "https://b2.example/x.jpg");
    assert.equal(fields.storageKey, "posts/u1/x.jpg");
    assert.equal(fields.provider, "backblaze-direct");
  });

  test("descarta campos ajenos del borrador (imagePath local, etc.)", () => {
    const fields = buildScheduledPostFields({
      authorUid: "u1", kind: "text", caption: "x",
      imagePath: "/data/local/secret.jpg", publishAt: 5, serverSynced: true
    }, 3);
    assert.equal("imagePath" in fields, false);
    assert.equal("publishAt" in fields, false);
    assert.equal("serverSynced" in fields, false);
  });

  test("encuesta solo si hay pregunta; sin autor no publica", () => {
    assert.equal(buildScheduledPostFields({ kind: "text", caption: "x" }, 1), null);
    const withPoll = buildScheduledPostFields({
      authorUid: "u1", kind: "text", caption: "x",
      pollQuestion: "¿Sí?", pollOptionA: "Sí", pollOptionB: "No"
    }, 4);
    assert.equal(withPoll.pollQuestion, "¿Sí?");
    const noPoll = buildScheduledPostFields({ authorUid: "u1", kind: "text", caption: "x" }, 4);
    assert.equal("pollQuestion" in noPoll, false);
  });
});
