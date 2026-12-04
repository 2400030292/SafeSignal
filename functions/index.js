const { onCall, HttpsError } = require("firebase-functions/v2/https");
const { defineSecret } = require("firebase-functions/params");
const admin = require("firebase-admin");

admin.initializeApp();
const db = admin.firestore();

// Secret password only your faculty know. Set with:  firebase functions:secrets:set FACULTY_CODE
const FACULTY_CODE = defineSecret("FACULTY_CODE");
const OPTS = { region: "asia-south1", secrets: [FACULTY_CODE] }; // keep in sync with REGION in Data.kt

function requireFaculty(code) {
  if (!code || code !== FACULTY_CODE.value()) {
    throw new HttpsError("permission-denied", "Wrong faculty code");
  }
}
const clean = (s, max) => String(s || "").trim().slice(0, max);

// Student phone registers its push token + class group.
exports.registerStudent = onCall(OPTS, async (req) => {
  const token = clean(req.data.token, 400);
  const name = clean(req.data.name, 60);
  const group = clean(req.data.group, 30).toUpperCase();
  if (!token || !name || !group) throw new HttpsError("invalid-argument", "name, group, token required");
  await db.collection("students").doc(token).set({
    name, group, token, updatedAt: admin.firestore.FieldValue.serverTimestamp(),
  });
  return { ok: true };
});

// Faculty: list groups and counts.
exports.listGroups = onCall(OPTS, async (req) => {
  requireFaculty(req.data.code);
  const snap = await db.collection("students").get();
  const counts = {};
  snap.forEach((d) => { const g = d.data().group; counts[g] = (counts[g] || 0) + 1; });
  return {
    total: snap.size,
    groups: Object.keys(counts).sort().map((name) => ({ name, count: counts[name] })),
  };
});

// Faculty: push an alert to a group (or ALL).
exports.sendAlert = onCall({ ...OPTS, timeoutSeconds: 120 }, async (req) => {
  requireFaculty(req.data.code);
  const message = clean(req.data.message, 1500);
  if (!message) throw new HttpsError("invalid-argument", "Message is empty");
  const group = clean(req.data.group || "ALL", 30).toUpperCase();
  const urgent = req.data.urgent === true;
  const from = clean(req.data.from, 60) || "Faculty";

  let q = db.collection("students");
  if (group !== "ALL") q = q.where("group", "==", group);
  const students = (await q.get()).docs.map((d) => d.data());

  const ref = db.collection("alerts").doc();
  const data = {
    alertId: ref.id, title: urgent ? `URGENT: ${from}` : `Message from ${from}`,
    body: message, urgent: urgent ? "1" : "0",
  };

  let sent = 0, failed = 0;
  const dead = [];
  for (let i = 0; i < students.length; i += 500) {
    const batch = students.slice(i, i + 500);
    const res = await admin.messaging().sendEachForMulticast({
      tokens: batch.map((s) => s.token),
      data,
      android: { priority: "high", ttl: 3600 * 1000 },
    });
    res.responses.forEach((r, idx) => {
      if (r.success) sent++;
      else {
        failed++;
        const c = r.error && r.error.code;
        if (c === "messaging/registration-token-not-registered" || c === "messaging/invalid-registration-token") {
          dead.push(batch[idx].token);
        }
      }
    });
  }
  await Promise.all(dead.map((t) => db.collection("students").doc(t).delete()));

  await ref.set({
    message, group, urgent, from, total: students.length, sent, failed,
    createdAt: Date.now(),
  });
  return { alertId: ref.id, total: students.length, sent, failed };
});

// Student phone confirms "seen".
exports.ackAlert = onCall(OPTS, async (req) => {
  const alertId = clean(req.data.alertId, 100);
  const token = clean(req.data.token, 400);
  if (!alertId || !token) throw new HttpsError("invalid-argument", "alertId and token required");
  const s = await db.collection("students").doc(token).get();
  const name = s.exists ? s.data().name : "Unknown";
  await db.collection("alerts").doc(alertId).collection("acks").doc(token).set({ name, at: Date.now() });
  return { ok: true };
});

// Faculty: who has seen / not seen one alert.
exports.getAlertStatus = onCall(OPTS, async (req) => {
  requireFaculty(req.data.code);
  const id = clean(req.data.alertId, 100);
  const doc = await db.collection("alerts").doc(id).get();
  if (!doc.exists) throw new HttpsError("not-found", "Alert not found");
  const a = doc.data();
  const acks = await doc.ref.collection("acks").get();
  const seenTokens = new Set();
  const seen = [];
  acks.forEach((d) => { seenTokens.add(d.id); seen.push(d.data().name); });
  let q = db.collection("students");
  if (a.group !== "ALL") q = q.where("group", "==", a.group);
  const unseen = (await q.get()).docs.map((d) => d.data()).filter((s) => !seenTokens.has(s.token)).map((s) => s.name);
  return { id, message: a.message, total: a.total, sent: a.sent, failed: a.failed, seen: seen.sort(), unseen: unseen.sort() };
});

// Faculty: recent alerts.
exports.listAlerts = onCall(OPTS, async (req) => {
  requireFaculty(req.data.code);
  const snap = await db.collection("alerts").orderBy("createdAt", "desc").limit(20).get();
  const alerts = await Promise.all(snap.docs.map(async (d) => {
    const a = d.data();
    const c = await d.ref.collection("acks").count().get();
    return { id: d.id, message: a.message, group: a.group, createdAt: a.createdAt,
      total: a.total, sent: a.sent, failed: a.failed, seenCount: c.data().count };
  }));
  return { alerts };
});
