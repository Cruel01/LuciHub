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
  if (testEnv) await testEnv.cleanup();
});

beforeEach(async () => {
  if (testEnv) await testEnv.clearFirestore();
});

test("Unauthenticated users cannot access profiles, library, or leaderboard", async () => {
  const unauth = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauth.collection("leaderboard").get());
  await assertFails(unauth.collection("users").doc(ALICE_UID).get());
  await assertFails(unauth.collection("users").doc(ALICE_UID).collection("library").get());
});

test("Owner can create & update UserProfile and reject immutable field tampering", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 5000);
  const now = new Date(Date.now() - 1000);

  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Raka",
      totalReadingSeconds: 1200,
      chaptersRead: 5,
      booksCompleted: 1,
      streakDays: 3,
      xpPoints: 250,
      unlockedBadges: ["first_chapter"],
      lastReadDate: "2026-12-23",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).update({
      totalReadingSeconds: 1800,
      xpPoints: 320,
      updatedAt: now,
    })
  );

  // Reject createdAt modification
  await assertFails(
    alice.collection("users").doc(ALICE_UID).update({
      createdAt: now,
      updatedAt: now,
    })
  );

  // Reject shadow ghost field
  await assertFails(
    alice.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: now,
    })
  );

  // Cross-user read denied
  const bob = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(bob.collection("users").doc(ALICE_UID).get());
});

test("Manhwa library CRUD, source CRUD, bookmarks, progress, and leaderboard isolation", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bob = testEnv.authenticatedContext(BOB_UID).firestore();
  const ts = new Date(Date.now() - 5000);
  const tsNew = new Date(Date.now() - 1000);

  // Source create
  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).collection("sources").doc("src_lua").set({
      name: "Lua Comic",
      baseUrl: "https://luacomic.org",
      adapterType: "HEAN_CMS",
      enabled: true,
      lastSyncStatus: "Siap",
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Library create (NO @DocumentId id field, favorite/manualEntry without is-prefix)
  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).collection("library").doc("mh_1").set({
      title: "Pendekar Senja",
      normalizedKey: "pendekar senja",
      synopsis: "Kisah petualangan di dunia murim.",
      coverUrl: "https://example.com/cover.jpg",
      author: "Studio A",
      status: "ONGOING",
      rating: 4.8,
      totalChapters: 42,
      rawTags: ["Humour", "Martial Arts"],
      normalizedGenres: ["Comedy", "Murim", "Action"],
      sourceNames: ["Lua Comic"],
      sourceUrls: ["https://luacomic.org"],
      primarySourceId: "src_lua",
      externalId: "ext-1",
      favorite: true,
      manualEntry: false,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Reject extra `id` field
  await assertFails(
    alice.collection("users").doc(ALICE_UID).collection("library").doc("mh_bad").set({
      id: "mh_bad",
      title: "Bad",
      normalizedKey: "bad",
      synopsis: "",
      coverUrl: "",
      author: "",
      status: "ONGOING",
      rating: 4,
      totalChapters: 1,
      rawTags: [],
      normalizedGenres: [],
      sourceNames: [],
      sourceUrls: [],
      primarySourceId: "src_lua",
      externalId: "",
      favorite: false,
      manualEntry: true,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Reading progress
  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).collection("progress").doc("mh_1").set({
      manhwaId: "mh_1",
      manhwaTitle: "Pendekar Senja",
      coverUrl: "https://example.com/cover.jpg",
      chapterId: "ch_1",
      chapterNumber: 1,
      chapterTitle: "Awal Perjalanan",
      lastPageIndex: 3,
      totalPages: 12,
      scrollOffset: 240,
      percentComplete: 25.0,
      readingSeconds: 180,
      completed: false,
      genres: ["Comedy", "Action"],
      updatedAt: ts,
    })
  );

  // Bookmark page
  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).collection("bookmarks").doc("bm_1").set({
      manhwaId: "mh_1",
      manhwaTitle: "Pendekar Senja",
      coverUrl: "",
      bookmarkType: "PAGE",
      chapterId: "ch_1",
      chapterNumber: 1,
      pageNumber: 3,
      note: "Adegan penting!",
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Leaderboard write by owner, read by Bob, write by Bob denied
  await assertSucceeds(
    alice.collection("leaderboard").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Raka",
      xpPoints: 320,
      chaptersRead: 5,
      totalReadingSeconds: 1800,
      streakDays: 3,
      badgeCount: 2,
      updatedAt: tsNew,
    })
  );
  await assertSucceeds(bob.collection("leaderboard").orderBy("xpPoints", "desc").get());
  await assertFails(
    bob.collection("leaderboard").doc(ALICE_UID).update({ xpPoints: 999999, updatedAt: tsNew })
  );

  // Bob cannot list Alice's library
  await assertFails(bob.collection("users").doc(ALICE_UID).collection("library").get());
});
