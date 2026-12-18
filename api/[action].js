const admin = require("firebase-admin");

if (!admin.apps.length) {
  const sa = JSON.parse(process.env.FIREBASE_SERVICE_ACCOUNT);
  admin.initializeApp({ credential: admin.credential.cert(sa) });
}
const db = admin.firestore();

function requireFaculty(code) {
  if (!code || code !== process.env.FACULTY_CODE) {
    const err = new Error("Wrong faculty code");
    err.status = 403;
    throw err;
  }
}

const clean = (s, max) => String(s || "").trim().slice(0, max);

function normPhone(raw) {
  const digits = String(raw || "").replace(/\D/g, "");
  return digits.length > 10 ? digits.slice(-10) : digits;
}

module.exports = async (req, res) => {
  if (req.method !== "POST") return res.status(405).json({ error: "Method not allowed" });
  const action = req.query.action;
  const data = req.body || {};

  try {
    if (action === "registerStudent") {
      const token = clean(data.token, 400);
      const phone = normPhone(data.phone);
      if (!token || phone.length < 7) return res.status(400).json({ error: "Valid phone and token required" });
      await db.collection("students").doc(phone).set({
        phone, token, updatedAt: admin.firestore.FieldValue.serverTimestamp(),
      });
      return res.json({ ok: true, phone });
    }

    if (action === "checkUpdate") {
      return res.json({
        versionCode: Number(process.env.LATEST_VERSION_CODE || 2),
        apkUrl: process.env.APK_DOWNLOAD_URL || "",
      });
    }

    if (action === "verifyFaculty") {
      requireFaculty(data.code);
      return res.json({ ok: true });
    }

    if (action === "sendAlertToPhones") {
      requireFaculty(data.code);
      const message = clean(data.message, 1500);
      if (!message) return res.status(400).json({ error: "Message is empty" });
      const groupName = clean(data.groupName || "Custom", 40);
      const urgent = data.urgent === true;
      const from = clean(data.from, 60) || "Faculty";

      const rawPhones = Array.isArray(data.phones) ? data.phones : [];
      const phones = [...new Set(rawPhones.map(normPhone).filter((p) => p.length >= 7))].slice(0, 500);
      if (phones.length === 0) return res.status(400).json({ error: "No valid phone numbers" });

      const refs = phones.map((p) => db.collection("students").doc(p));
      const snaps = await db.getAll(...refs);
      const matched = snaps.filter((s) => s.exists && s.data().token).map((s) => s.data());

      const ref = db.collection("alerts").doc();
      const payload = {
        alertId: ref.id,
        title: urgent ? `URGENT: ${from}` : `Message from ${from}`,
        body: message,
        urgent: urgent ? "1" : "0",
      };

      let sent = 0, failed = 0;
      const dead = [];
      for (let i = 0; i < matched.length; i += 500) {
        const batch = matched.slice(i, i + 500);
        const result = await admin.messaging().sendEachForMulticast({
          tokens: batch.map((s) => s.token),
          data: payload,
          android: { priority: "high", ttl: 3600 * 1000 },
        });
        result.responses.forEach((r, idx) => {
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
      return res.json({ alertId: ref.id, total: phones.length, matched: matched.length, sent, failed });
    }

    if (action === "ackAlert") {
      const alertId = clean(data.alertId, 100);
      const phone = normPhone(data.phone);
      if (!alertId || phone.length < 7) return res.status(400).json({ error: "alertId and phone required" });
      await db.collection("alerts").doc(alertId).collection("acks").doc(phone).set({ phone, at: Date.now() });
      return res.json({ ok: true });
    }

    if (action === "getAlertStatus") {
      requireFaculty(data.code);
      const id = clean(data.alertId, 100);
      const doc = await db.collection("alerts").doc(id).get();
      if (!doc.exists) return res.status(404).json({ error: "Alert not found" });
      const a = doc.data();
      const acks = await doc.ref.collection("acks").get();
      const seenSet = new Set();
      const seen = [];
      acks.forEach((d) => { seenSet.add(d.id); seen.push(d.id); });
      const unseen = (a.phones || []).filter((p) => !seenSet.has(p));
      return res.json({
        id, message: a.message, total: a.total, matched: a.matched || a.total,
        sent: a.sent, failed: a.failed, seen: seen.sort(), unseen: unseen.sort(),
      });
    }

    if (action === "listAlerts") {
      requireFaculty(data.code);
      const snap = await db.collection("alerts").orderBy("createdAt", "desc").limit(20).get();
      const alerts = await Promise.all(snap.docs.map(async (d) => {
        const a = d.data();
        const c = await d.ref.collection("acks").count().get();
        return {
          id: d.id, message: a.message, group: a.group, createdAt: a.createdAt,
          total: a.total, matched: a.matched || a.total, sent: a.sent, failed: a.failed, seenCount: c.data().count,
        };
      }));
      return res.json({ alerts });
    }

    return res.status(404).json({ error: "Unknown action" });
  } catch (e) {
    return res.status(e.status || 500).json({ error: e.message || "Server error" });
  }
};
