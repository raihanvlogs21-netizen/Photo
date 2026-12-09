const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_runner_1";
const BOB_UID = "bob_runner_2";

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

test("Unauthenticated user cannot read or write profiles, races, or markers", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const now = new Date(Date.now() - 1000);

  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("races").get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("races")
      .doc("race_1")
      .set({
        userId: ALICE_UID,
        localCaptureId: 1,
        eventName: "100m Final",
        recordedAtMillis: Date.now() - 1000,
        targetFps: 120,
        actualFps: 119.8,
        triggerMode: "MANUAL",
        totalDurationMs: 10500.0,
        columnCount: 1200,
        createdAt: now,
        updatedAt: now,
      })
  );
});

test("Authenticated owner can create and update their profile; cross-user access denied", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice Coach",
      email: "alice@track.org",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      displayName: "Coach Alice V.",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Cross-user read/write blocked
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).update({
      displayName: "Hijacked",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Shadow/ghost field blocked
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Owner can create, list, update, and delete races; rejects @DocumentId id and tampered immutables", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("races")
      .doc("race_1")
      .set({
        userId: ALICE_UID,
        localCaptureId: 1,
        eventName: "Men 100m Heat 1",
        recordedAtMillis: Date.now() - 5000,
        targetFps: 240,
        actualFps: 239.4,
        triggerMode: "AUDIO GUN",
        totalDurationMs: 11200.0,
        columnCount: 2680,
        windSpeed: "+1.1 m/s",
        notes: "Finals lane camera",
        winningTimeMs: 10428.0,
        athleteCount: 1,
        createdAt: created,
        updatedAt: created,
      })
  );

  // List races on user subcollection succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("races").get()
  );

  // Partial update on mutable metadata succeeds
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("races")
      .doc("race_1")
      .update({
        eventName: "Men 100m Final",
        windSpeed: "+0.8 m/s",
        notes: "Official photo",
        winningTimeMs: 10412.0,
        athleteCount: 2,
        updatedAt: new Date(Date.now() - 1000),
      })
  );

  // Reject immutable localCaptureId change
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("races")
      .doc("race_1")
      .update({
        localCaptureId: 99,
        updatedAt: new Date(Date.now() - 1000),
      })
  );

  // Reject @DocumentId `id` field in create payload
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("races")
      .doc("race_2")
      .set({
        id: "race_2",
        userId: ALICE_UID,
        localCaptureId: 2,
        eventName: "Invalid ID Field",
        recordedAtMillis: Date.now() - 5000,
        targetFps: 120,
        actualFps: 120.0,
        triggerMode: "MANUAL",
        totalDurationMs: 5000.0,
        columnCount: 600,
        createdAt: created,
        updatedAt: created,
      })
  );

  // Reject future client timestamp
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("races")
      .doc("race_future")
      .set({
        userId: ALICE_UID,
        localCaptureId: 3,
        eventName: "Future Stamp",
        recordedAtMillis: Date.now() - 5000,
        targetFps: 120,
        actualFps: 120.0,
        triggerMode: "MANUAL",
        totalDurationMs: 5000.0,
        columnCount: 600,
        createdAt: new Date(Date.now() + 60000),
        updatedAt: new Date(Date.now() + 60000),
      })
  );

  // Cross-user read/list/delete denied
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("races").get()
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("races")
      .doc("race_1")
      .delete()
  );
});

test("Owner can create, update, list, and delete athlete markers when parent race exists", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 5000);

  // Orphaned marker without parent race must fail
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("races")
      .doc("missing_race")
      .collection("markers")
      .doc("m_1")
      .set({
        userId: ALICE_UID,
        raceId: "missing_race",
        laneNumber: 4,
        athleteName: "Jordan K.",
        timeOffsetMs: 10428.0,
        columnIndex: 1250,
        colorArgb: 4294913350,
        createdAt: created,
        updatedAt: created,
      })
  );

  // Create parent race first
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("races")
      .doc("race_1")
      .set({
        userId: ALICE_UID,
        localCaptureId: 1,
        eventName: "Women 200m",
        recordedAtMillis: Date.now() - 5000,
        targetFps: 120,
        actualFps: 120.0,
        triggerMode: "SYNC",
        totalDurationMs: 23000.0,
        columnCount: 2760,
        createdAt: created,
        updatedAt: created,
      })
  );

  // Valid marker create succeeds
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("races")
      .doc("race_1")
      .collection("markers")
      .doc("m_1")
      .set({
        userId: ALICE_UID,
        raceId: "race_1",
        laneNumber: 4,
        athleteName: "Jordan K.",
        timeOffsetMs: 22415.0,
        columnIndex: 2689,
        colorArgb: 4294913350,
        notes: "Strong lean",
        createdAt: created,
        updatedAt: created,
      })
  );

  // Valid marker list & update
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("races")
      .doc("race_1")
      .collection("markers")
      .get()
  );
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("races")
      .doc("race_1")
      .collection("markers")
      .doc("m_1")
      .update({
        athleteName: "Jordan King",
        laneNumber: 5,
        updatedAt: new Date(Date.now() - 1000),
      })
  );

  // Invalid lane number rejected
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("races")
      .doc("race_1")
      .collection("markers")
      .doc("m_1")
      .update({
        laneNumber: 99,
        updatedAt: new Date(Date.now() - 1000),
      })
  );

  // Cross-user marker access denied
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("races")
      .doc("race_1")
      .collection("markers")
      .get()
  );

  // Owner delete succeeds
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("races")
      .doc("race_1")
      .collection("markers")
      .doc("m_1")
      .delete()
  );
});
