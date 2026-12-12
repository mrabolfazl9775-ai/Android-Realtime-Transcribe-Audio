const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_123";
const BOB_UID = "bob_456";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validSettingsPayload(uid, now) {
  return {
    userId: uid,
    displayName: "Ali Rezaei",
    email: "ali@example.com",
    uiLanguage: "fa",
    themeMode: "DARK",
    accentId: "CYAN",
    sourceLang: "auto",
    targetLang: "fa",
    engineMode: "FAST_LIVE",
    voiceName: "Sulafat",
    speakingTone: "NATURAL",
    speechRate: 1.0,
    voicePitch: 1.0,
    duckingLevel: 0.75,
    captureSource: "SYSTEM_AUDIO",
    vadSensitivity: 0.55,
    floatingOverlayEnabled: true,
    overlayOpacity: 0.88,
    captionFontScale: 1.0,
    createdAt: now,
    updatedAt: now,
  };
}

function validPresetPayload(uid, now) {
  return {
    userId: uid,
    name: "YouTube Tech Persian",
    sourceLang: "en",
    targetLang: "fa",
    engineMode: "HIGH_ACCURACY",
    voiceName: "Charon",
    speakingTone: "DOCUMENTARY",
    speechRate: 1.1,
    voicePitch: 1.0,
    duckingLevel: 0.85,
    createdAt: now,
    updatedAt: now,
  };
}

function validSessionPayload(uid, now) {
  return {
    userId: uid,
    title: "English to Persian Session",
    sourceLang: "en",
    targetLang: "fa",
    engineMode: "FAST_LIVE",
    durationSeconds: 120,
    segmentCount: 1,
    previewOriginal: "Welcome back everyone",
    previewTranslated: "همه خوش آمدید",
    segments: [
      {
        original: "Welcome back everyone",
        translated: "همه خوش آمدید",
        latencyMs: 420,
        timestampMs: 1700000000000,
      },
    ],
    createdAt: now,
    updatedAt: now,
  };
}

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated users cannot read or write user settings, presets, or sessions", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const past = new Date(Date.now() - 2000);

  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).set(validSettingsPayload(ALICE_UID, past)));
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("presets").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("sessions").get());
});

test("Authenticated owner can create and partially update UserSettings; cross-user & ghost fields fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 10000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set(validSettingsPayload(ALICE_UID, created))
  );

  // Partial update of theme and speechRate succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      accentId: "EMERALD",
      speechRate: 1.25,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Ghost field injection rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Immutable createdAt mutation rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Future timestamp rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      speechRate: 1.1,
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  // Bob cannot read or write Alice's settings
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).update({ uiLanguage: "en", updatedAt: new Date(Date.now() - 1000) }));
});

test("Presets subcollection CRUD and cross-user isolation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 10000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("presets").doc("preset_1").set(validPresetPayload(ALICE_UID, created))
  );

  // List query works even on empty or populated subcollection
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("presets").get()
  );

  // Update mutable fields succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("presets").doc("preset_1").update({
      name: "Cinema Night",
      duckingLevel: 0.9,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Including @DocumentId `id` field fails
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("presets").doc("preset_2").set({
      id: "preset_2",
      ...validPresetPayload(ALICE_UID, created),
    })
  );

  // Bob cannot list, read, or delete Alice's presets
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("presets").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("presets").doc("preset_1").delete());

  // Alice can delete her own preset
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("presets").doc("preset_1").delete()
  );
});

test("Sessions subcollection create, list, rename, delete, and bounds validation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 10000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("sessions").doc("sess_1").set(validSessionPayload(ALICE_UID, created))
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("sessions").get()
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("sessions").doc("sess_1").update({
      title: "Podcast Summary",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Negative duration fails
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("sessions").doc("sess_bad").set({
      ...validSessionPayload(ALICE_UID, created),
      durationSeconds: -5,
    })
  );

  // Bob cannot read or delete Alice's session
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("sessions").doc("sess_1").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("sessions").doc("sess_1").delete());
});
