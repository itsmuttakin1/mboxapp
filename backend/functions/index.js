const { onCall, HttpsError } = require("firebase-functions/v2/https");
const { onValueWritten } = require("firebase-functions/v2/database");
const admin = require("firebase-admin");

admin.initializeApp();

const db = admin.database();
const messaging = admin.messaging();

const REGION = "asia-southeast1";
const RTDB_INSTANCE = "mrghost-53f84-default-rtdb";
const ENFORCE_APP_CHECK = process.env.ENFORCE_APP_CHECK === "true";

const USERNAME_REGEX = /^[a-z0-9_]{3,20}$/;
const RESERVED_USERNAMES = new Set([
  "admin", "administrator", "root", "system", "support", "mbox", "moderator",
  "mod", "staff", "official", "security", "api", "firebase", "null", "undefined"
]);
const MAX_BASE64_LENGTH = 165000;

function normalizeUsername(raw) {
  return String(raw || "").trim().toLowerCase();
}

function validateUsername(raw) {
  const normalized = normalizeUsername(raw);
  if (!normalized) {
    return { valid: false, normalized, message: "Username is required" };
  }
  if (!USERNAME_REGEX.test(normalized)) {
    return {
      valid: false,
      normalized,
      message: "Use 3–20 lowercase letters, numbers, or underscores"
    };
  }
  if (RESERVED_USERNAMES.has(normalized)) {
    return { valid: false, normalized, message: "This username is reserved" };
  }
  return { valid: true, normalized, message: "" };
}

function validateFullName(raw) {
  const name = String(raw || "").trim();
  if (name.length < 2 || name.length > 50 || name.includes("<") || name.includes(">")) {
    throw new HttpsError("invalid-argument", "Full name must be 2–50 valid characters.");
  }
  return name;
}

function validateImageBase64(encoded) {
  if (!encoded) return "";
  const str = String(encoded).trim();
  if (str.length > MAX_BASE64_LENGTH) {
    throw new HttpsError("invalid-argument", "Profile image exceeds maximum allowed size.");
  }
  const clean = str.includes("base64,") ? str.split("base64,")[1] : str;
  const buf = Buffer.from(clean, "base64");
  if (buf.length < 12) {
    throw new HttpsError("invalid-argument", "Invalid image payload.");
  }
  const isJpeg = buf[0] === 0xff && buf[1] === 0xd8 && buf[2] === 0xff;
  const isPng = buf[0] === 0x89 && buf[1] === 0x50 && buf[2] === 0x4e && buf[3] === 0x47;
  const isWebp =
    buf[0] === 0x52 && buf[1] === 0x49 && buf[2] === 0x46 && buf[3] === 0x46 &&
    buf[8] === 0x57 && buf[9] === 0x45 && buf[10] === 0x42 && buf[11] === 0x50;

  if (!isJpeg && !isPng && !isWebp) {
    throw new HttpsError("invalid-argument", "Only JPEG, PNG, or WebP images are permitted.");
  }
  return str;
}

function requireAuth(request) {
  if (!request.auth || !request.auth.uid) {
    throw new HttpsError("unauthenticated", "Authentication is required.");
  }
  return request.auth;
}

const PRIMARY_ADMIN_UID = "7zyAeVKzPOaYlOo3Q1jAHhyjcpu2";

function requireAdmin(request) {
  const auth = requireAuth(request);
  if (auth.token?.admin !== true && auth.uid !== PRIMARY_ADMIN_UID) {
    throw new HttpsError("permission-denied", "Admin privileges required.");
  }
  return auth;
}

async function assertNotBanned(uid) {
  const [banSnap, statusSnap] = await Promise.all([
    db.ref(`banned_users/${uid}`).once("value"),
    db.ref(`users/${uid}/accountStatus`).once("value")
  ]);
  if (banSnap.exists() || statusSnap.val() === "banned") {
    throw new HttpsError("permission-denied", "Account is restricted.");
  }
}

async function reserveUsernameAtomically(username, uid) {
  const ref = db.ref(`usernames/${username}`);
  const txResult = await ref.transaction((current) => {
    if (current === null || current === uid) {
      return uid;
    }
    return undefined; // Abort transaction if taken by another UID
  });
  if (!txResult.committed || txResult.snapshot.val() !== uid) {
    throw new HttpsError("already-exists", "Username Already Taken");
  }
}

async function writeAdminLog({ actorUid, targetUid = "", action, reason = "", metadata = {} }) {
  const logRef = db.ref("adminLogs").push();
  await logRef.set({
    id: logRef.key,
    actorUid,
    targetUid,
    action,
    reason,
    metadata,
    timestamp: admin.database.ServerValue.TIMESTAMP
  });
}

exports.checkUsernameAvailability = onCall(
  { region: REGION, enforceAppCheck: ENFORCE_APP_CHECK },
  async (request) => {
    const auth = requireAuth(request);
    const check = validateUsername(request.data?.username);
    if (!check.valid) {
      return { valid: false, available: false, message: check.message };
    }
    const existing = await db.ref(`usernames/${check.normalized}`).once("value");
    const ownerUid = existing.val();
    const available = !ownerUid || ownerUid === auth.uid;
    return {
      valid: true,
      available,
      message: available ? "Username Available" : "Username Already Taken"
    };
  }
);

exports.completeUserProfile = onCall(
  { region: REGION, enforceAppCheck: ENFORCE_APP_CHECK },
  async (request) => {
    const auth = requireAuth(request);
    await assertNotBanned(auth.uid);

    const name = validateFullName(request.data?.name);
    const uCheck = validateUsername(request.data?.username);
    if (!uCheck.valid) {
      throw new HttpsError("invalid-argument", uCheck.message);
    }
    const photoBase64 = validateImageBase64(request.data?.photoBase64 || "");
    const email = auth.token?.email || "";

    await reserveUsernameAtomically(uCheck.normalized, auth.uid);

    const userRef = db.ref(`users/${auth.uid}`);
    const existingSnap = await userRef.once("value");
    const existing = existingSnap.val() || {};

    // Release previous username if re-completing
    if (existing.username && existing.username !== uCheck.normalized) {
      const oldRef = db.ref(`usernames/${existing.username}`);
      const oldOwner = (await oldRef.once("value")).val();
      if (oldOwner === auth.uid) {
        await oldRef.remove();
      }
    }

    const now = Date.now();
    await userRef.update({
      uid: auth.uid,
      name,
      username: uCheck.normalized,
      email,
      photoBase64,
      profileCompleted: true,
      accountStatus: existing.accountStatus || "active",
      warningCount: existing.warningCount || 0,
      createdAt: existing.createdAt || now,
      lastSeen: now,
      presence: existing.presence || { state: "online", lastChanged: now }
    });

    return { ok: true, username: uCheck.normalized };
  }
);

exports.updateUserProfile = onCall(
  { region: REGION, enforceAppCheck: ENFORCE_APP_CHECK },
  async (request) => {
    const auth = requireAuth(request);
    await assertNotBanned(auth.uid);

    const userRef = db.ref(`users/${auth.uid}`);
    const existingSnap = await userRef.once("value");
    if (!existingSnap.exists()) {
      throw new HttpsError("not-found", "User profile does not exist.");
    }
    const existing = existingSnap.val();
    const name = validateFullName(request.data?.name);
    const uCheck = validateUsername(request.data?.username);
    if (!uCheck.valid) {
      throw new HttpsError("invalid-argument", uCheck.message);
    }

    const updates = { name, username: uCheck.normalized };
    if (request.data?.removePhoto === true) {
      updates.photoBase64 = "";
    } else if (typeof request.data?.photoBase64 === "string") {
      updates.photoBase64 = validateImageBase64(request.data.photoBase64);
    }

    const oldUsername = existing.username;
    if (oldUsername !== uCheck.normalized) {
      await reserveUsernameAtomically(uCheck.normalized, auth.uid);
    }

    await userRef.update(updates);

    if (oldUsername && oldUsername !== uCheck.normalized) {
      const oldRef = db.ref(`usernames/${oldUsername}`);
      const oldOwner = (await oldRef.once("value")).val();
      if (oldOwner === auth.uid) {
        await oldRef.remove();
      }
    }

    return { ok: true, username: uCheck.normalized };
  }
);

exports.onPresenceSessionWrite = onValueWritten(
  {
    ref: "/presence/{uid}/sessions/{sessionId}",
    region: REGION,
    instance: RTDB_INSTANCE
  },
  async (event) => {
    const uid = event.params.uid;
    const sessionsSnap = await db.ref(`presence/${uid}/sessions`).once("value");
    const activeCount = sessionsSnap.numChildren();
    const now = Date.now();
    const state = activeCount > 0 ? "online" : "offline";

    const updates = {
      "presence/state": state,
      "presence/lastChanged": now,
      lastSeen: now
    };
    await db.ref(`users/${uid}`).update(updates);
  }
);

exports.adminBanUser = onCall(
  { region: REGION, enforceAppCheck: ENFORCE_APP_CHECK },
  async (request) => {
    const adminAuth = requireAdmin(request);
    const targetUid = String(request.data?.targetUid || "").trim();
    const reason = String(request.data?.reason || "").trim();

    if (!targetUid) throw new HttpsError("invalid-argument", "Target UID is required.");
    if (targetUid === adminAuth.uid) {
      throw new HttpsError("failed-precondition", "You cannot ban your own admin account.");
    }
    if (reason.length < 3) {
      throw new HttpsError("invalid-argument", "A ban reason (minimum 3 characters) is required.");
    }

    const now = Date.now();
    await Promise.all([
      db.ref(`users/${targetUid}`).update({
        accountStatus: "banned",
        banReason: reason,
        bannedAt: now,
        bannedBy: adminAuth.uid,
        "presence/state": "offline",
        "presence/lastChanged": now
      }),
      db.ref(`banned_users/${targetUid}`).set({
        uid: targetUid,
        reason,
        bannedAt: now,
        bannedBy: adminAuth.uid
      }),
      db.ref(`presence/${targetUid}/sessions`).remove(),
      writeAdminLog({
        actorUid: adminAuth.uid,
        targetUid,
        action: "BAN_USER",
        reason
      })
    ]);

    return { ok: true };
  }
);

exports.adminUnbanUser = onCall(
  { region: REGION, enforceAppCheck: ENFORCE_APP_CHECK },
  async (request) => {
    const adminAuth = requireAdmin(request);
    const targetUid = String(request.data?.targetUid || "").trim();
    const reason = String(request.data?.reason || "Account reinstated by admin").trim();
    if (!targetUid) throw new HttpsError("invalid-argument", "Target UID is required.");

    await Promise.all([
      db.ref(`users/${targetUid}`).update({
        accountStatus: "active",
        banReason: "",
        bannedAt: 0,
        bannedBy: ""
      }),
      db.ref(`banned_users/${targetUid}`).remove(),
      writeAdminLog({
        actorUid: adminAuth.uid,
        targetUid,
        action: "UNBAN_USER",
        reason
      })
    ]);

    return { ok: true };
  }
);

exports.adminSendWarning = onCall(
  { region: REGION, enforceAppCheck: ENFORCE_APP_CHECK },
  async (request) => {
    const adminAuth = requireAdmin(request);
    const targetUid = String(request.data?.targetUid || "").trim();
    const reason = String(request.data?.reason || "").trim();
    const adminNote = String(request.data?.adminNote || "").trim();

    if (!targetUid) throw new HttpsError("invalid-argument", "Target UID is required.");
    if (reason.length < 3) {
      throw new HttpsError("invalid-argument", "Warning reason is required.");
    }

    const now = Date.now();
    const warnRef = db.ref(`warnings/${targetUid}`).push();
    await warnRef.set({
      id: warnRef.key,
      reason,
      adminNote,
      issuedBy: adminAuth.uid,
      status: "active",
      createdAt: now,
      resolvedAt: 0
    });

    await db.ref(`users/${targetUid}/warningCount`).transaction((count) => (count || 0) + 1);

    // Notify user via FCM if token exists
    const tokenSnap = await db.ref(`users/${targetUid}/fcmToken`).once("value");
    const fcmToken = tokenSnap.val();
    if (fcmToken) {
      try {
        await messaging.send({
          token: fcmToken,
          notification: {
            title: "M BOX Account Notice",
            body: reason
          },
          data: {
            type: "warning",
            title: "M BOX Account Notice",
            message: reason
          }
        });
      } catch (_) {
        // Invalid or stale token should not block warning record creation
      }
    }

    await writeAdminLog({
      actorUid: adminAuth.uid,
      targetUid,
      action: "SEND_WARNING",
      reason,
      metadata: { warningId: warnRef.key, adminNote }
    });

    return { ok: true, warningId: warnRef.key };
  }
);

exports.adminResolveWarning = onCall(
  { region: REGION, enforceAppCheck: ENFORCE_APP_CHECK },
  async (request) => {
    const adminAuth = requireAdmin(request);
    const targetUid = String(request.data?.targetUid || "").trim();
    const warningId = String(request.data?.warningId || "").trim();
    if (!targetUid || !warningId) {
      throw new HttpsError("invalid-argument", "targetUid and warningId are required.");
    }

    const warnRef = db.ref(`warnings/${targetUid}/${warningId}`);
    const snap = await warnRef.once("value");
    if (!snap.exists()) {
      throw new HttpsError("not-found", "Warning not found.");
    }

    await warnRef.update({
      status: "resolved",
      resolvedAt: Date.now()
    });

    await writeAdminLog({
      actorUid: adminAuth.uid,
      targetUid,
      action: "RESOLVE_WARNING",
      reason: snap.val().reason || "",
      metadata: { warningId }
    });

    return { ok: true };
  }
);

exports.adminSendBroadcastNotification = onCall(
  { region: REGION, enforceAppCheck: ENFORCE_APP_CHECK },
  async (request) => {
    const adminAuth = requireAdmin(request);
    const title = String(request.data?.title || "").trim();
    const message = String(request.data?.message || "").trim();
    const imageUrl = String(request.data?.imageUrl || "").trim();
    const actionType = String(request.data?.actionType || "none").trim();
    const actionTarget = String(request.data?.actionTarget || "").trim();

    if (!title || !message) {
      throw new HttpsError("invalid-argument", "Notification title and message are required.");
    }

    const payload = {
      topic: "mbox_all",
      notification: {
        title,
        body: message,
        ...(imageUrl.startsWith("https://") ? { imageUrl } : {})
      },
      data: {
        type: "general",
        title,
        message,
        imageUrl,
        actionType,
        actionTarget
      }
    };

    const fcmMessageId = await messaging.send(payload);
    const notifRef = db.ref("notifications").push();
    await notifRef.set({
      id: notifRef.key,
      title,
      message,
      imageUrl,
      actionType,
      actionTarget,
      sentBy: adminAuth.uid,
      fcmMessageId,
      sentAt: Date.now()
    });

    await writeAdminLog({
      actorUid: adminAuth.uid,
      action: "SEND_BROADCAST_NOTIFICATION",
      reason: title,
      metadata: { notificationId: notifRef.key }
    });

    return { ok: true, notificationId: notifRef.key, fcmMessageId };
  }
);
