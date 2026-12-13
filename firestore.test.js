const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_cadence_01";
const BOB_UID = "bob_cadence_02";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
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

function validProfile(uid) {
  const ts = new Date(Date.now() - 2000);
  return {
    userId: uid,
    displayName: "Alice Reader",
    themeMode: "LIGHT",
    defaultSpeed: 1.25,
    totalMinutesListened: 0,
    listeningStreakDays: 1,
    favoriteTopics: ["Literary Fiction", "Mindfulness"],
    createdAt: ts,
    updatedAt: ts,
  };
}

function validLibraryDoc(uid) {
  const ts = new Date(Date.now() - 2000);
  return {
    userId: uid,
    title: "Letters from the Midnight Atlas",
    author: "Clara Vance",
    sourceType: "BOOK",
    category: "Literary Fiction",
    accentKey: "BLUSH",
    coverKey: "midnight_atlas",
    chapters: [
      { title: "Chapter One", body: "They were the last people you would expect." },
    ],
    currentChapterIndex: 0,
    currentSentenceIndex: 0,
    progressFraction: 0.0,
    estimatedMinutes: 18,
    rating: 4.8,
    coverImageUrl: "https://www.gutenberg.org/cache/epub/1342/pg1342.cover.medium.jpg",
    summary: "Intimate late-night dispatches.",
    createdAt: ts,
    updatedAt: ts,
  };
}

function validBookmark(uid, itemId) {
  const ts = new Date(Date.now() - 2000);
  return {
    userId: uid,
    itemId,
    itemTitle: "Letters from the Midnight Atlas",
    chapterIndex: 0,
    chapterTitle: "Chapter One",
    sentenceIndex: 2,
    excerpt: "Attention is the rarest currency in a hurried century.",
    createdAt: ts,
    updatedAt: ts,
  };
}

function validRecommendation(uid) {
  const ts = new Date(Date.now() - 2000);
  return {
    userId: uid,
    title: "Listening to Starlight",
    author: "Cadence Editorial",
    category: "Science",
    reason: "Matches your fondness for nocturnal literary essays.",
    estimatedMinutes: 6,
    accentKey: "INDIGO",
    coverKey: "blue_horizon",
    sampleBody: "For centuries, astronomy was purely an art of seeing, until we learned to listen to radio waves across the dark.",
    createdAt: ts,
    updatedAt: ts,
  };
}

test("Unauthenticated users cannot read or write any collection", async () => {
  const unauth = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauth.collection("users").doc(ALICE_UID).get());
  await assertFails(unauth.collection("users").doc(ALICE_UID).set(validProfile(ALICE_UID)));
  await assertFails(unauth.collection("users").doc(ALICE_UID).collection("library").get());
  await assertFails(unauth.collection("users").doc(ALICE_UID).collection("bookmarks").get());
  await assertFails(unauth.collection("users").doc(ALICE_UID).collection("recommendations").get());
});

test("User profile: owner create, theme/speed/minutes partial updates succeed; shadow fields & cross-user fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).set(validProfile(ALICE_UID)));
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).get());

  // Partial update: themeMode & defaultSpeed
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      themeMode: "DARK",
      defaultSpeed: 1.5,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Partial update: listening minutes
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      totalMinutesListened: 12,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject ghost/shadow field
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject immutable createdAt mutation
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      createdAt: new Date(Date.now() - 100),
      updatedAt: new Date(Date.now() - 100),
    })
  );

  // Reject cross-user read/write
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).update({
      themeMode: "LIGHT",
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("Library collection: Kotlin create, ordered list query, progress update, and delete succeed; invalid payloads fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const libCol = aliceDb.collection("users").doc(ALICE_UID).collection("library");

  // Empty subcollection list query (mirrors Kotlin observeLibrary)
  await assertSucceeds(libCol.orderBy("updatedAt", "desc").get());

  // Create valid audio document (NO @DocumentId `id` field)
  await assertSucceeds(libCol.doc("cat_midnight_atlas").set(validLibraryDoc(ALICE_UID)));

  // Reject unexpected `id` field on create
  await assertFails(
    libCol.doc("bad_doc_with_id").set({
      ...validLibraryDoc(ALICE_UID),
      id: "bad_doc_with_id",
    })
  );

  // Reject tampered future timestamp
  await assertFails(
    libCol.doc("future_doc").set({
      ...validLibraryDoc(ALICE_UID),
      createdAt: new Date(Date.now() + 60000),
    })
  );

  // Partial progress update (mirrors Kotlin updatePlaybackProgress)
  await assertSucceeds(
    libCol.doc("cat_midnight_atlas").update({
      currentChapterIndex: 0,
      currentSentenceIndex: 4,
      progressFraction: 0.45,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject out-of-bounds progressFraction
  await assertFails(
    libCol.doc("cat_midnight_atlas").update({
      progressFraction: 1.5,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Cross-user isolation
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("library").get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("library").doc("cat_midnight_atlas").delete()
  );

  // Owner delete
  await assertSucceeds(libCol.doc("cat_midnight_atlas").delete());
});

test("Bookmarks & AI Recommendations: owner CRUD and isolation verified", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

  const bmCol = aliceDb.collection("users").doc(ALICE_UID).collection("bookmarks");
  await assertSucceeds(bmCol.orderBy("createdAt", "desc").get());
  await assertSucceeds(bmCol.doc("bm_1").set(validBookmark(ALICE_UID, "cat_midnight_atlas")));
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("bookmarks").get());
  await assertSucceeds(bmCol.doc("bm_1").delete());

  const recCol = aliceDb.collection("users").doc(ALICE_UID).collection("recommendations");
  await assertSucceeds(recCol.orderBy("createdAt", "desc").get());
  await assertSucceeds(recCol.doc("rec_1").set(validRecommendation(ALICE_UID)));
  await assertFails(
    recCol.doc("rec_bad").set({
      ...validRecommendation(ALICE_UID),
      sampleBody: "Too short",
    })
  );
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("recommendations").get());
  await assertSucceeds(recCol.doc("rec_1").delete());
});
