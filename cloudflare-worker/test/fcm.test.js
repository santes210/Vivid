/**
 * Tests del payload FCM multiplataforma (buildFcmMessage en index.js).
 *
 * Android recibe data-only (su VividMessagingService construye la
 * notificación); iOS necesita el bloque apns con aps.alert para mostrar
 * la notificación en segundo plano/cerrada; los tokens antiguos sin
 * plataforma registrada reciben ambos bloques.
 */
import { test, describe } from "node:test";
import assert from "node:assert/strict";

import { buildFcmMessage } from "../src/index.js";

const data = {
  type: "message",
  chatId: "chat1",
  fromUserId: "uidA",
  title: "Mensaje de @alice",
  body: "hola"
};

describe("buildFcmMessage", () => {
  test("android: solo bloque android, sin apns, conserva data", () => {
    const { message } = buildFcmMessage({ token: "tok-a", platform: "android" }, data);
    assert.equal(message.token, "tok-a");
    assert.equal(message.android.priority, "high");
    assert.equal(message.apns, undefined);
    assert.equal(message.data.title, data.title);
    assert.equal(message.data.chatId, "chat1");
  });

  test("ios: bloque apns con alerta visible, sin bloque android", () => {
    const { message } = buildFcmMessage({ token: "tok-i", platform: "ios" }, data);
    assert.equal(message.android, undefined);
    assert.equal(message.apns.headers["apns-push-type"], "alert");
    assert.equal(message.apns.headers["apns-priority"], "10");
    assert.deepEqual(message.apns.payload.aps.alert, {
      title: "Mensaje de @alice",
      body: "hola"
    });
    assert.equal(message.apns.payload.aps.sound, "default");
    assert.equal(message.data.type, "message");
  });

  test("plataforma desconocida (null): ambos bloques", () => {
    const { message } = buildFcmMessage({ token: "tok-x", platform: null }, data);
    assert.ok(message.android);
    assert.ok(message.apns);
  });

  test("acepta el token como string (compatibilidad)", () => {
    const { message } = buildFcmMessage("tok-s", data);
    assert.equal(message.token, "tok-s");
    assert.ok(message.android);
    assert.ok(message.apns);
  });

  test("sin title/body en data, aps usa valores por defecto", () => {
    const { message } = buildFcmMessage(
      { token: "tok-i", platform: "ios" },
      { type: "reel_like", reelId: "r1" }
    );
    assert.equal(message.apns.payload.aps.alert.title, "Vivid");
    assert.equal(message.apns.payload.aps.alert.body, "");
  });
});
