/**
 * Local-only CLI script to assign the `admin: true` custom claim to an authorized Firebase Auth user.
 * NEVER bundle this script or service account JSON inside the Android APK or HTML Admin Panel!
 *
 * Usage:
 *   set GOOGLE_APPLICATION_CREDENTIALS=C:\path\to\service-account.json
 *   node set-admin.js admin@example.com true
 */
const admin = require("firebase-admin");

if (!process.env.GOOGLE_APPLICATION_CREDENTIALS) {
  console.error("ERROR: Set GOOGLE_APPLICATION_CREDENTIALS to your local service account JSON file path.");
  process.exit(1);
}

const identifier = process.argv[2];
const grantArg = process.argv[3] !== "false";

if (!identifier) {
  console.error("Usage: node set-admin.js <email-or-uid> [true|false]");
  process.exit(1);
}

admin.initializeApp({
  databaseURL: "https://mrghost-53f84-default-rtdb.asia-southeast1.firebasedatabase.app"
});

async function run() {
  const userRecord = identifier.includes("@")
    ? await admin.auth().getUserByEmail(identifier)
    : await admin.auth().getUser(identifier);

  await admin.auth().setCustomUserClaims(userRecord.uid, {
    ...(userRecord.customClaims || {}),
    admin: grantArg
  });

  console.log(`Updated custom claims for ${userRecord.email} (${userRecord.uid}): admin=${grantArg}`);
  console.log("User must sign out and sign back in (or refresh ID token) for the claim to take effect.");
  process.exit(0);
}

run().catch((err) => {
  console.error(err);
  process.exit(1);
});
