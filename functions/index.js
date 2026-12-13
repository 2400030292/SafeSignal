const { onCall, HttpsError } = require("firebase-functions/v2/https");
const { defineSecret } = require("firebase-functions/params");
const admin = require("firebase-admin");

admin.initializeApp();
const db = admin.firestore();

const FACULTY_CODE = defineSecret("FACULTY_CODE");
const OPTS = { region: "asia-south1", secrets: [FACULTY_CODE] };

function requireFaculty(code) {
  if (!code || code !== FACULTY_CODE.value()) {
    throw new HttpsError("permission-denied", "Wrong faculty code");
  }
}
const clean = (s, max) => String(s || "").trim().slice(0, max);

// Normalize phone to last 10 digits for reliable matching (+919876543210 == 09876543210 == 9876543210)
function normPhone(raw) {
  const digits = String(raw || "").replace(/\D/g, "");
  return digits.length > 10 ? digits.slice(-10) : digits;
}

// Student phone registers its phone number + push token (no login required).
exports.registerStudent = onCall(OPTS, async (req) => {
  const token = clean(req.data.token, 400);
  const phone = normPhone(req.data.phone);
  if (!token || phone.length < 7) {
    throw new HttpsError("invalid-argument", "Valid phone and token required");
  }
  await db.collection("students").doc(phone).set({
    phone, token, updatedAt: admin.firestore.FieldValue.serverTimestamp(),
  });
  return { ok: true, phone };
});

// Faculty: push an alert to a list of phone numbers (from a saved group).
exports.sendAlertToPhones = onCall({ ...OPTS, timeoutSeconds: 120 }, async (req) => {
  requireFaculty(req.data.code);
  const message = clean(req.data.message, 1500);
  if (!message) throw new HttpsError("invalid-argument", "Message is empty");
  const groupName = clean(req.data.groupName || "Custom", 40);
  const urgent = req.data.urgent === true;
  const from = clean(req.data.from, 60) || "Faculty";

  const rawPhones = Array.isArray(req.data.phones) ? req.data.phones : [];
  const phones = [...new Set(rawPhones.map(normPhone).filter((p) => p.length >= 7))].slice(0, 500);
  if (phones.length === 0) throw new HttpsError("invalid-argument", "No valid phone numbers");

  // Look up registered students by phone number
  const refs = phones.map((p) => db.collection("students").doc(p));
  const snaps = await db.getAll(...refs);
  const matched = snaps.filter((s) => s.exists && s.data().token).map((s) => s.data());

  const ref = db.collection("alerts").doc();
  const data = {
    alertId: ref.id,
    title: urgent ? `URGENT: ${from}` : `Message from ${from}`,
    body: message,
    urgent: urgent ? "1" : "0",
  };

  let sent = 0, failed = 0;
  const dead = [];
  for (let i = 0; i < matched.length; i += 500) {
    const batch = matched.slice(i, i + 500);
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
          dead.push(batch[idx].phone);
        }
      }
    });
  }
  await Promise.all(dead.map((p) => db.collection("students").doc(p).delete()));

  await ref.set({
    message, group: groupName, phones, urgent, from,
    total: phones.length, matched: matched.length, sent, failed, createdAt: Date.now(),
  });
  return { alertId: ref.id, total: phones.length, matched: matched.length, sent, failed };
});

// Student phone confirms "seen".
exports.ackAlert = onCall(OPTS, async (req) => {
  const alertId = clean(req.data.alertId, 100);
  const phone = normPhone(req.data.phone);
  if (!alertId || phone.length < 7) throw new HttpsError("invalid-argument", "alertId and phone required");
  await db.collection("alerts").doc(alertId).collection("acks").doc(phone).set({ phone, at: Date.now() });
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
  const seenSet = new Set();
  const seen = [];
  acks.forEach((d) => { seenSet.add(d.id); seen.push(d.id); });
  const unseen = (a.phones || []).filter((p) => !seenSet.has(p));
  return {
    id, message: a.message, total: a.total, matched: a.matched || a.total,
    sent: a.sent, failed: a.failed, seen: seen.sort(), unseen: unseen.sort(),
  };
});

// Faculty: recent alerts.
exports.listAlerts = onCall(OPTS, async (req) => {
  requireFaculty(req.data.code);
  const snap = await db.collection("alerts").orderBy("createdAt", "desc").limit(20).get();
  const alerts = await Promise.all(snap.docs.map(async (d) => {
    const a = d.data();
    const c = await d.ref.collection("acks").count().get();
    return {
      id: d.id, message: a.message, group: a.group, createdAt: a.createdAt,
      total: a.total, matched: a.matched || a.total, sent: a.sent, failed: a.failed, seenCount: c.data().count,
    };
  }));
  return { alerts };
});

// Faculty: verify login code.
exports.verifyFaculty = onCall(OPTS, async (req) => {
  requireFaculty(req.data.code);
  return { ok: true };
});
