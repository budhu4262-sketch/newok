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

function validSettingsPayload(uid, ts) {
  return {
    userId: uid,
    primaryModel: "gemini-4-hydrogen",
    secondaryModel: "gemini-3.8-flash",
    backupModel: "gemini-3.5-flash-lite",
    naturalVoiceEnabled: true,
    earphonesOnlyEnabled: true,
    activeKeySlot: 1,
    waterEnabled: true,
    waterGlassesToday: 4,
    waterGoalGlasses: 7,
    waterScheduleLabel: "Every 2 hours • 9 AM - 10 PM",
    waterNextTime: "2:00 PM",
    mealsEnabled: true,
    breakfastTime: "8:30 AM",
    lunchTime: "1:30 PM",
    eveningSnackTime: "5:30 PM",
    dinnerTime: "8:30 PM",
    studyEnabled: true,
    studyFocusTime: "4:00 PM",
    studyDurationLabel: "90 min block • Auto-DND enabled",
    studyRecurrence: "Daily",
    createdAt: ts,
    updatedAt: ts,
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

test("Unauthenticated users cannot read or write any BM subcollection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const ts = new Date(Date.now() - 2000);

  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("settings").doc("vault").get()
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("reminders").get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("reminders")
      .doc("rem_1")
      .set({
        userId: ALICE_UID,
        title: "Eye Rest",
        scheduledTime: "7:00 PM",
        enabled: true,
        notes: "Silent",
        createdAt: ts,
        updatedAt: ts,
      })
  );
});

test("VaultSettings: owner create, partial updates, and security bounds", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const vaultRef = aliceDb.collection("users").doc(ALICE_UID).collection("settings").doc("vault");

  await assertSucceeds(vaultRef.set(validSettingsPayload(ALICE_UID, created)));
  await assertSucceeds(vaultRef.get());

  // Partial update on voice/model preferences
  await assertSucceeds(
    vaultRef.update({
      activeKeySlot: 2,
      earphonesOnlyEnabled: false,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Partial update on reminder schedule preferences
  await assertSucceeds(
    vaultRef.update({
      waterGlassesToday: 5,
      dinnerTime: "9:00 PM",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject immutable createdAt mutation
  await assertFails(
    vaultRef.update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject ghost/shadow field
  await assertFails(
    vaultRef.update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject out-of-range glasses
  await assertFails(
    vaultRef.update({
      waterGlassesToday: 99,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Cross-user read & write denied
  const bobRef = bobDb.collection("users").doc(ALICE_UID).collection("settings").doc("vault");
  await assertFails(bobRef.get());
  await assertFails(
    bobRef.update({ activeKeySlot: 3, updatedAt: new Date(Date.now() - 500) })
  );
});

test("ApiKeySlot: owner CRUD, maskedKey checks, and cross-user isolation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const ts = new Date(Date.now() - 5000);

  const keyRef = aliceDb.collection("users").doc(ALICE_UID).collection("api_keys").doc("key_1");
  await assertSucceeds(
    keyRef.set({
      userId: ALICE_UID,
      slotNumber: 1,
      label: "Key 1",
      maskedKey: "AIzaSyB9••••••••••••••4kQ2",
      latencyMs: 42,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("api_keys").orderBy("slotNumber").get()
  );

  // Reject future timestamp
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("api_keys").doc("key_future").set({
      userId: ALICE_UID,
      slotNumber: 2,
      label: "Key 2",
      maskedKey: "AIzaSyD4••••••••••••••9mL8",
      latencyMs: 55,
      createdAt: new Date(Date.now() + 60000),
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  // Reject cross-user list
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("api_keys").get());
});

test("SilentReminder: owner CRUD, toggle update, and @DocumentId parity", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const ts = new Date(Date.now() - 5000);
  const remRef = aliceDb.collection("users").doc(ALICE_UID).collection("reminders").doc("rem_1");

  await assertSucceeds(
    remRef.set({
      userId: ALICE_UID,
      title: "Eye Rest",
      scheduledTime: "7:00 PM",
      enabled: true,
      notes: "Silent • Notifications Only",
      createdAt: ts,
      updatedAt: ts,
    })
  );

  await assertSucceeds(
    remRef.update({
      enabled: false,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("reminders").get()
  );

  // Reject extra @DocumentId 'id' field in payload
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("reminders").doc("rem_2").set({
      id: "rem_2",
      userId: ALICE_UID,
      title: "Extra ID",
      scheduledTime: "8:00 PM",
      enabled: true,
      notes: "",
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Reject cross-user delete
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("reminders").doc("rem_1").delete()
  );
});

test("ConversationTurn: owner create, action status update, and cross-user denial", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const ts = new Date(Date.now() - 5000);
  const turnRef = aliceDb.collection("users").doc(ALICE_UID).collection("conversations").doc("turn_1");

  await assertSucceeds(
    turnRef.set({
      userId: ALICE_UID,
      userQuery: "BM, 4 baje study session set kar aur Rahul ko WhatsApp bhej",
      assistantReply: "Done. 4:00 PM silent study block scheduled, aur Rahul ke liye WhatsApp draft ready hai.",
      latencyMs: 48,
      modelUsed: "gemini-4-hydrogen",
      actions: [
        {
          type: "REMINDER",
          label: "Study Session • 4:00 PM",
          target: "4:00 PM",
          payload: "Study Session",
          status: "Scheduled",
        },
        {
          type: "WHATSAPP",
          label: "WhatsApp → Rahul",
          target: "Rahul",
          payload: "10 min mein aata hoon",
          status: "Send Now",
        },
      ],
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Action status update succeeds
  await assertSucceeds(
    turnRef.update({
      actions: [
        {
          type: "REMINDER",
          label: "Study Session • 4:00 PM",
          target: "4:00 PM",
          payload: "Study Session",
          status: "Scheduled",
        },
        {
          type: "WHATSAPP",
          label: "WhatsApp → Rahul",
          target: "Rahul",
          payload: "10 min mein aata hoon",
          status: "Sent",
        },
      ],
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject mutating userQuery after creation
  await assertFails(
    turnRef.update({
      userQuery: "Tampered",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Cross-user read denied
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("conversations").doc("turn_1").get()
  );
});
