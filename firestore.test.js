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

test("Unauthenticated user cannot read or write favorites", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("favorites").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("favorites").doc("fav_1").set({
      userId: ALICE_UID,
      text: "Привет! Отличный день для кофе.",
      category: "CAFE",
      tone: "WARM",
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Authenticated owner: valid Kotlin create, list, partial update, and delete succeed", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const favCol = aliceDb.collection("users").doc(ALICE_UID).collection("favorites");
  const created = new Date(Date.now() - 10000);

  // Empty collection list succeeds
  await assertSucceeds(favCol.get());

  // Mirror Kotlin FavoriteRepository.addFavorite payload (NO @DocumentId `id` field)
  await assertSucceeds(
    favCol.doc("fav_1").set({
      userId: ALICE_UID,
      text: "Извините, а вы случайно не знаете, где здесь самый вкусный кофе?",
      category: "CAFE",
      tone: "WARM",
      contextTip: "Улыбнитесь и говорите спокойно.",
      createdAt: created,
      updatedAt: created,
    })
  );

  // List & single doc read succeed
  await assertSucceeds(favCol.get());
  await assertSucceeds(favCol.doc("fav_1").get());

  // Mirror Kotlin FavoriteRepository.updateFavoriteNote partial update
  await assertSucceeds(
    favCol.doc("fav_1").update({
      note: "Сработало в кофейне на углу!",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Mirror editing text + note
  await assertSucceeds(
    favCol.doc("fav_1").update({
      text: "Добрый день! Какой кофе здесь посоветуете?",
      note: "Короткий вариант",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Delete succeeds
  await assertSucceeds(favCol.doc("fav_1").delete());
});

test("Rejects ghost fields, @DocumentId id field, immutable changes, future timestamps, and invalid enums", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const favCol = aliceDb.collection("users").doc(ALICE_UID).collection("favorites");
  const created = new Date(Date.now() - 10000);

  // Reject @DocumentId `id` inside payload
  await assertFails(
    favCol.doc("fav_bad_id").set({
      id: "fav_bad_id",
      userId: ALICE_UID,
      text: "Привет!",
      category: "CAFE",
      tone: "WARM",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Reject ghost field (Shadow Update Test)
  await assertFails(
    favCol.doc("fav_ghost").set({
      userId: ALICE_UID,
      text: "Привет!",
      category: "CAFE",
      tone: "WARM",
      isVerified: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Reject invalid category
  await assertFails(
    favCol.doc("fav_cat").set({
      userId: ALICE_UID,
      text: "Привет!",
      category: "INVALID_CAT",
      tone: "WARM",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Reject future timestamp
  await assertFails(
    favCol.doc("fav_future").set({
      userId: ALICE_UID,
      text: "Привет!",
      category: "CAFE",
      tone: "WARM",
      createdAt: new Date(Date.now() + 60000),
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  // Seed valid doc then test immutable field tampering & value poisoning
  await assertSucceeds(
    favCol.doc("fav_valid").set({
      userId: ALICE_UID,
      text: "Привет! Хорошего дня!",
      category: "CITY_WALK",
      tone: "PLAYFUL",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Reject changing createdAt
  await assertFails(
    favCol.doc("fav_valid").update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject changing category on update
  await assertFails(
    favCol.doc("fav_valid").update({
      category: "CAFE",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject oversized text (> 600 chars)
  await assertFails(
    favCol.doc("fav_valid").update({
      text: "А".repeat(605),
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("Cross-user access is denied", async () => {
  const created = new Date(Date.now() - 10000);
  await testEnv.withSecurityRulesDisabled(async (context) => {
    await context.firestore().collection("users").doc(BOB_UID).collection("favorites").doc("bob_fav").set({
      userId: BOB_UID,
      text: "Секретная фраза Боба",
      category: "EVENING",
      tone: "WITTY",
      createdAt: created,
      updatedAt: created,
    });
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobColAsAlice = aliceDb.collection("users").doc(BOB_UID).collection("favorites");

  await assertFails(bobColAsAlice.get());
  await assertFails(bobColAsAlice.doc("bob_fav").get());
  await assertFails(bobColAsAlice.doc("bob_fav").update({ note: "Hijacked", updatedAt: new Date(Date.now() - 1000) }));
  await assertFails(bobColAsAlice.doc("bob_fav").delete());
  await assertFails(
    bobColAsAlice.doc("spoof").set({
      userId: ALICE_UID,
      text: "Спооф",
      category: "CAFE",
      tone: "WARM",
      createdAt: created,
      updatedAt: created,
    })
  );
});
