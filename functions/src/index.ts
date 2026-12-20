import { initializeApp } from "firebase-admin/app";
import { getAuth, UserRecord } from "firebase-admin/auth";
import { getFirestore, FieldValue, Timestamp } from "firebase-admin/firestore";
import { onCall, HttpsError } from "firebase-functions/v2/https";
import { defineSecret, defineString } from "firebase-functions/params";
import { createHash } from "node:crypto";
import { logger } from "firebase-functions";

initializeApp();
const db = getFirestore();
const RESEND_API_KEY = defineSecret("RESEND_API_KEY");
const CASTDOO_FROM_EMAIL = defineString("CASTDOO_FROM_EMAIL");


export const publishAppRelease = onCall(
  { region: "asia-south1", maxInstances: 2 },
  async (request) => {
    if (!request.auth || request.auth.token.admin !== true) {
      throw new HttpsError("permission-denied", "Admin access required.");
    }
    const data = request.data ?? {};
    const track = data.track === "beta" || data.track === "stable" ? data.track : "";
    const versionCode = Number(data.versionCode);
    const minimumVersionCode = Number(data.minimumVersionCode);
    const versionName = typeof data.versionName === "string" ? data.versionName.trim() : "";
    const updateUrl = typeof data.updateUrl === "string" ? data.updateUrl.trim() : "";
    const releaseNotes = typeof data.releaseNotes === "string" ? data.releaseNotes.trim() : "";
    if (!track || !Number.isInteger(versionCode) || versionCode < 1 ||
        !Number.isInteger(minimumVersionCode) || minimumVersionCode < 1 ||
        minimumVersionCode > versionCode || !versionName || versionName.length > 60 ||
        !updateUrl.startsWith("https://") || updateUrl.length > 2048 ||
        releaseNotes.length > 4000) {
      throw new HttpsError("invalid-argument", "Invalid release metadata.");
    }
    await db.collection("appReleases").doc(track).set({
      track,
      versionCode,
      minimumVersionCode,
      versionName,
      updateUrl,
      releaseNotes,
      enabled: true,
      publishedAt: FieldValue.serverTimestamp(),
      publishedBy: request.auth.uid
    });
    return { track, versionCode, versionName };
  }
);

function escapeHtml(value: string): string {
  const entities: Record<string, string> = {
    "&": "&amp;", "<": "&lt;", ">": "&gt;", "\"": "&quot;", "'": "&#39;"
  };
  return value.replace(/[&<>"']/g, (character) => entities[character] || character);
}

function buildCastDooEmail(kind: "verify" | "reset", email: string, actionLink: string) {
  const isVerification = kind === "verify";
  const title = isVerification ? "Verify your email address" : "Reset your CastDoo password";
  const intro = isVerification
    ? "One quick step to activate your CastDoo account."
    : "We received a request to change the password for your CastDoo account.";
  const instruction = isVerification
    ? "Confirm that this email address belongs to you. Once verified, you can sign in and start creating."
    : "Choose a new password using the secure button below. Your current password will remain unchanged until you complete the reset.";
  const button = isVerification ? "Verify email" : "Reset password";
  const preview = isVerification
    ? "Confirm your email to finish setting up CastDoo."
    : "Use this secure link to reset your CastDoo password.";
  const safeEmail = escapeHtml(email);
  const safeLink = escapeHtml(actionLink);
  const html = [
    '<!doctype html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><meta name="color-scheme" content="light"></head>',
    '<body style="margin:0;padding:0;background:#f3f6fb;font-family:Arial,Helvetica,sans-serif;color:#172033;">',
    '<div style="display:none;max-height:0;overflow:hidden;opacity:0;">' + preview + '</div>',
    '<table role="presentation" width="100%" cellspacing="0" cellpadding="0" border="0" style="background:#f3f6fb;padding:34px 12px;"><tr><td align="center">',
    '<table role="presentation" width="100%" cellspacing="0" cellpadding="0" border="0" style="max-width:560px;background:#ffffff;border:1px solid #e5eaf2;border-radius:20px;overflow:hidden;">',
    '<tr><td style="padding:28px 30px 22px;border-bottom:1px solid #edf0f5;">',
    '<table role="presentation" cellspacing="0" cellpadding="0" border="0"><tr>',
    '<td width="44" height="44" align="center" valign="middle" style="width:44px;height:44px;background:#315efb;border-radius:10px;color:#ffffff;font-size:25px;font-weight:700;">C<span style="color:#ff4d67;font-size:18px;vertical-align:top;">•</span></td>',
    '<td style="padding-left:12px;color:#172033;font-size:22px;font-weight:700;letter-spacing:-.5px;">CastDoo</td>',
    '</tr></table></td></tr>',
    '<tr><td style="padding:34px 30px 12px;">',
    '<div style="display:inline-block;padding:7px 11px;background:#eef2ff;border-radius:20px;color:#315efb;font-size:11px;font-weight:700;letter-spacing:1px;text-transform:uppercase;">' + (isVerification ? "Account confirmation" : "Account security") + '</div>',
    '<h1 style="margin:18px 0 12px;color:#172033;font-size:28px;line-height:1.2;font-weight:700;letter-spacing:-.7px;">' + title + '</h1>',
    '<p style="margin:0 0 12px;color:#4b5568;font-size:15px;line-height:1.7;">' + intro + '</p>',
    '<p style="margin:0;color:#4b5568;font-size:15px;line-height:1.7;">' + instruction + '</p>',
    '<p style="margin:22px 0 0;color:#7b8495;font-size:13px;line-height:1.6;">This request was made for <strong style="color:#465064;">' + safeEmail + '</strong>.</p>',
    '</td></tr>',
    '<tr><td align="center" style="padding:28px 30px 12px;">',
    '<a href="' + safeLink + '" style="display:inline-block;min-width:190px;padding:15px 24px;background:#315efb;border-radius:10px;color:#ffffff;text-decoration:none;text-align:center;font-size:15px;font-weight:700;">' + button + '</a>',
    '</td></tr>',
    '<tr><td style="padding:18px 30px 28px;">',
    '<p style="margin:0 0 8px;color:#7b8495;font-size:12px;line-height:1.6;">If the button does not open, copy this link into your browser:</p>',
    '<p style="margin:0;word-break:break-all;color:#315efb;font-size:12px;line-height:1.6;"><a href="' + safeLink + '" style="color:#315efb;">' + safeLink + '</a></p>',
    '<div style="height:1px;background:#edf0f5;margin:24px 0 18px;"></div>',
    '<p style="margin:0 0 8px;color:#4b5568;font-size:13px;line-height:1.7;">Did not request this? You can safely ignore this email. CastDoo will never ask you to share your password.</p>',
    '<p style="margin:0;color:#8b94a4;font-size:12px;line-height:1.6;">For help, contact <a href="mailto:riderog27@gmail.com" style="color:#315efb;text-decoration:none;">CastDoo Support</a>.</p>',
    '</td></tr>',
    '<tr><td style="padding:20px 30px;background:#f8f9fc;border-top:1px solid #edf0f5;">',
    '<p style="margin:0 0 8px;color:#6f7889;font-size:11px;line-height:1.6;">CastDoo · Create, stream and connect.</p>',
    '<p style="margin:0;color:#8b94a4;font-size:11px;line-height:1.6;"><a href="https://playovia.xyz/castdoo-privacy.html" style="color:#6f7889;text-decoration:underline;">Privacy</a> &nbsp;·&nbsp; <a href="https://playovia.xyz/castdoo-terms.html" style="color:#6f7889;text-decoration:underline;">Terms</a></p>',
    '</td></tr></table>',
    '<p style="margin:18px 0 0;color:#a0a8b5;font-size:11px;line-height:1.5;">This is an automated account email. Please do not reply directly.</p>',
    '</td></tr></table></body></html>'
  ].join("");
  const text = [
    "CastDoo", title, "", intro, instruction, "",
    "Account: " + email, button + ": " + actionLink, "",
    "If you did not request this, you can safely ignore this email."
  ].join("\n");
  return {
    subject: isVerification ? "Verify your CastDoo email" : "Reset your CastDoo password",
    html,
    text
  };
}

async function deliverCastDooEmail(kind: "verify" | "reset", email: string, link: string) {
  const message = buildCastDooEmail(kind, email, link);
  const response = await fetch("https://api.resend.com/emails", {
    method: "POST",
    headers: {
      "Authorization": "Bearer " + RESEND_API_KEY.value(),
      "Content-Type": "application/json"
    },
    body: JSON.stringify({
      from: CASTDOO_FROM_EMAIL.value(),
      to: [email],
      subject: message.subject,
      html: message.html,
      text: message.text
    })
  });
  if (!response.ok) {
    const detail = (await response.text()).slice(0, 800);
    logger.error("CastDoo branded email delivery failed", { status: response.status, detail });
    throw new HttpsError("unavailable", "Email delivery is temporarily unavailable. Please try again later.");
  }
}

export const sendCastDooAuthEmail = onCall(
  { region: "asia-south1", maxInstances: 4, secrets: [RESEND_API_KEY] },
  async (request) => {
    const kind = request.data?.type === "verify" ? "verify" :
      request.data?.type === "reset" ? "reset" : null;
    const email = typeof request.data?.email === "string"
      ? request.data.email.trim().toLowerCase()
      : "";
    if (!kind || email.length > 254 || !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)) {
      throw new HttpsError("invalid-argument", "Enter a valid email address.");
    }

    const now = Date.now();
    const hash = (value: string) => createHash("sha256").update(value).digest("hex");
    const rateLimits = db.collection("castdooAuthEmailRateLimits");
    const emailRef = rateLimits.doc("email_" + hash(email));
    const ip = request.rawRequest.ip || "";
    const ipRef = ip ? rateLimits.doc("ip_" + hash(ip)) : null;
    await db.runTransaction(async (transaction) => {
      const emailSnapshot = await transaction.get(emailRef);
      const ipSnapshot = ipRef ? await transaction.get(ipRef) : null;
      const emailLast = Number(emailSnapshot.get("sentAtMs") || 0);
      const ipLast = Number(ipSnapshot?.get("sentAtMs") || 0);
      const ipCount = Number(ipSnapshot?.get("count") || 0);
      if (now - emailLast < 60_000) {
        throw new HttpsError("resource-exhausted", "Please wait before requesting another email.");
      }
      if (ipRef && now - ipLast < 60_000 && ipCount >= 5) {
        throw new HttpsError("resource-exhausted", "Too many email requests. Please try again later.");
      }
      transaction.set(emailRef, { sentAtMs: now, expireAt: Timestamp.fromMillis(now + 86_400_000) });
      if (ipRef) {
        transaction.set(ipRef, {
          sentAtMs: now,
          count: now - ipLast < 60_000 ? ipCount + 1 : 1,
          expireAt: Timestamp.fromMillis(now + 86_400_000)
        });
      }
    });

    // The response stays identical for unknown, disabled, and already verified accounts.
    let user: UserRecord;
    try {
      user = await getAuth().getUserByEmail(email);
    } catch (error) {
      if ((error as { code?: string }).code === "auth/user-not-found") return { accepted: true };
      logger.error("Could not look up CastDoo auth email", error);
      throw new HttpsError("internal", "Could not process this email request.");
    }
    if (user.disabled || (kind === "verify" && user.emailVerified)) return { accepted: true };
    if (kind === "reset" && !user.providerData.some((provider) => provider.providerId === "password")) {
      return { accepted: true };
    }

    const link = kind === "verify"
      ? await getAuth().generateEmailVerificationLink(email)
      : await getAuth().generatePasswordResetLink(email);
    await deliverCastDooEmail(kind, email, link);
    return { accepted: true };
  }
);
