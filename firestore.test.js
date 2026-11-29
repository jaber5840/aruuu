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
const ADMIN_UID = "jaber_admin_001";
const ADMIN_EMAIL = "jabervai1013@gmail.com";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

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

test("Unauthenticated user: cannot read, list, create, update, or delete Brain memories", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const now = new Date(Date.now() - 1000);

  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("memories").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("memories").doc("mem_1").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("memories").doc("mem_1").set({
      userId: ALICE_UID,
      category: "LIKE",
      content: "Mango",
      source: "MANUAL",
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("memories").doc("mem_1").delete());
});

test("Authenticated owner: valid Kotlin create, partial update, list query, and delete succeed", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const updated = new Date(Date.now() - 1000);

  const memoriesCol = aliceDb.collection("users").doc(ALICE_UID).collection("memories");

  await assertSucceeds(
    memoriesCol.doc("mem_1").set({
      userId: ALICE_UID,
      category: "LIKE",
      content: "Kacchi Biriyani",
      source: "MANUAL",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    memoriesCol.doc("mem_2").set({
      userId: ALICE_UID,
      category: "DISLIKE",
      content: "Loud alarm sounds",
      source: "VOICE",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(memoriesCol.orderBy("updatedAt", "desc").get());
  await assertSucceeds(memoriesCol.doc("mem_1").get());

  await assertSucceeds(
    memoriesCol.doc("mem_1").update({
      category: "LIKE",
      content: "Mutton Kacchi Biriyani",
      source: "MANUAL",
      updatedAt: updated,
    })
  );

  await assertSucceeds(memoriesCol.doc("mem_2").delete());
});

test("Validation guards: rejects @DocumentId field, ghost keys, immutable edits, invalid enums, oversized content, and future timestamps", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const memoriesCol = aliceDb.collection("users").doc(ALICE_UID).collection("memories");

  await assertSucceeds(
    memoriesCol.doc("mem_valid").set({
      userId: ALICE_UID,
      category: "MEMORY",
      content: "Prefers dark theme",
      source: "MANUAL",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertFails(
    memoriesCol.doc("mem_with_id").set({
      id: "mem_with_id",
      userId: ALICE_UID,
      category: "LIKE",
      content: "Tea",
      source: "MANUAL",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertFails(
    memoriesCol.doc("mem_ghost").set({
      userId: ALICE_UID,
      category: "LIKE",
      content: "Coffee",
      source: "MANUAL",
      isAdmin: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertFails(
    memoriesCol.doc("mem_valid").update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  await assertFails(
    memoriesCol.doc("mem_bad_cat").set({
      userId: ALICE_UID,
      category: "INVALID",
      content: "Test",
      source: "MANUAL",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertFails(
    memoriesCol.doc("mem_long").set({
      userId: ALICE_UID,
      category: "LIKE",
      content: "a".repeat(241),
      source: "MANUAL",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertFails(
    memoriesCol.doc("mem_future").set({
      userId: ALICE_UID,
      category: "LIKE",
      content: "Future item",
      source: "MANUAL",
      createdAt: new Date(Date.now() + 60000),
      updatedAt: new Date(Date.now() + 60000),
    })
  );
});

test("Cross-user isolation: Alice cannot read, list, create, update, or delete Bob's memories", async () => {
  const past = new Date(Date.now() - 10000);
  await testEnv.withSecurityRulesDisabled(async (context) => {
    await context.firestore().collection("users").doc(BOB_UID).collection("memories").doc("bob_mem").set({
      userId: BOB_UID,
      category: "DISLIKE",
      content: "Traffic",
      source: "MANUAL",
      createdAt: past,
      updatedAt: past,
    });
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobMemoriesCol = aliceDb.collection("users").doc(BOB_UID).collection("memories");

  await assertFails(bobMemoriesCol.get());
  await assertFails(bobMemoriesCol.doc("bob_mem").get());
  await assertFails(
    bobMemoriesCol.doc("alice_inject").set({
      userId: ALICE_UID,
      category: "LIKE",
      content: "Injected",
      source: "MANUAL",
      createdAt: past,
      updatedAt: past,
    })
  );
  await assertFails(
    bobMemoriesCol.doc("bob_mem").update({
      content: "Hijacked",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(bobMemoriesCol.doc("bob_mem").delete());
});

// --- BROADCAST ANNOUNCEMENTS TESTS ---

test("Announcements: unauthenticated users cannot read or write announcements", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const now = new Date(Date.now() - 1000);

  await assertFails(unauthDb.collection("announcements").orderBy("createdAt", "desc").limit(30).get());
  await assertFails(unauthDb.collection("announcements").doc("ann_1").get());
  await assertFails(
    unauthDb.collection("announcements").doc("ann_1").set({
      title: "Fake update",
      message: "Unauthorized",
      category: "UPDATE",
      authorUid: ADMIN_UID,
      authorEmail: ADMIN_EMAIL,
      createdAt: now,
    })
  );
});

test("Announcements: verified admin can publish and delete; signed-in users can read/list but never write or delete", async () => {
  const adminDb = testEnv.authenticatedContext(ADMIN_UID, {
    email: ADMIN_EMAIL,
    email_verified: true,
  }).firestore();

  const aliceDb = testEnv.authenticatedContext(ALICE_UID, {
    email: "alice@example.com",
    email_verified: true,
  }).firestore();

  const created = new Date(Date.now() - 2000);

  // Admin publishes valid Kotlin-aligned announcement payload (NO `id` field)
  await assertSucceeds(
    adminDb.collection("announcements").doc("ann_v16").set({
      title: "Zoya v1.6 Update Ready",
      message: "Voice ar microphone aro fast kora hoyeche!",
      category: "UPDATE",
      authorUid: ADMIN_UID,
      authorEmail: ADMIN_EMAIL,
      createdAt: created,
    })
  );

  // Regular signed-in user CAN list & read (matches ZoyaNotificationRepository query)
  await assertSucceeds(aliceDb.collection("announcements").orderBy("createdAt", "desc").limit(30).get());
  await assertSucceeds(aliceDb.collection("announcements").doc("ann_v16").get());

  // Regular user CANNOT create, update, or delete announcements
  await assertFails(
    aliceDb.collection("announcements").doc("ann_alice").set({
      title: "Spam",
      message: "Fake broadcast",
      category: "ALERT",
      authorUid: ALICE_UID,
      authorEmail: ADMIN_EMAIL,
      createdAt: created,
    })
  );
  await assertFails(
    aliceDb.collection("announcements").doc("ann_v16").update({
      title: "Tampered",
    })
  );
  await assertFails(aliceDb.collection("announcements").doc("ann_v16").delete());

  // Announcements are immutable even for admin (update denied)
  await assertFails(
    adminDb.collection("announcements").doc("ann_v16").update({
      title: "Edited",
    })
  );

  // Admin CAN delete old announcements
  await assertSucceeds(adminDb.collection("announcements").doc("ann_v16").delete());
});

test("Announcements validation: rejects unverified admin, extra keys, bad category, oversized fields, and future timestamps", async () => {
  const unverifiedAdminDb = testEnv.authenticatedContext(ADMIN_UID, {
    email: ADMIN_EMAIL,
    email_verified: false,
  }).firestore();

  const adminDb = testEnv.authenticatedContext(ADMIN_UID, {
    email: ADMIN_EMAIL,
    email_verified: true,
  }).firestore();

  const now = new Date(Date.now() - 1000);

  await assertFails(
    unverifiedAdminDb.collection("announcements").doc("ann_unverified").set({
      title: "Update",
      message: "Body",
      category: "UPDATE",
      authorUid: ADMIN_UID,
      authorEmail: ADMIN_EMAIL,
      createdAt: now,
    })
  );

  // Extra `id` key rejected
  await assertFails(
    adminDb.collection("announcements").doc("ann_id").set({
      id: "ann_id",
      title: "Update",
      message: "Body",
      category: "UPDATE",
      authorUid: ADMIN_UID,
      authorEmail: ADMIN_EMAIL,
      createdAt: now,
    })
  );

  // Invalid category rejected
  await assertFails(
    adminDb.collection("announcements").doc("ann_cat").set({
      title: "Update",
      message: "Body",
      category: "PROMO",
      authorUid: ADMIN_UID,
      authorEmail: ADMIN_EMAIL,
      createdAt: now,
    })
  );

  // Oversized message (> 500 chars) rejected
  await assertFails(
    adminDb.collection("announcements").doc("ann_big").set({
      title: "Update",
      message: "x".repeat(501),
      category: "ANNOUNCEMENT",
      authorUid: ADMIN_UID,
      authorEmail: ADMIN_EMAIL,
      createdAt: now,
    })
  );

  // Tampered future timestamp rejected
  await assertFails(
    adminDb.collection("announcements").doc("ann_future").set({
      title: "Future",
      message: "Body",
      category: "ALERT",
      authorUid: ADMIN_UID,
      authorEmail: ADMIN_EMAIL,
      createdAt: new Date(Date.now() + 60000),
    })
  );
});
