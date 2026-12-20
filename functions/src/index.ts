import { initializeApp } from "firebase-admin/app";
import { getFirestore, FieldValue } from "firebase-admin/firestore";
import { onCall, HttpsError } from "firebase-functions/v2/https";
import { GoogleAuth } from "google-auth-library";
import { createHash } from "node:crypto";
import { defineSecret } from "firebase-functions/params";
import * as logger from "firebase-functions/logger";

initializeApp();
const db = getFirestore();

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


// Google Play subscription verification. The service-account JSON is stored only
// in Firebase Secret Manager; it is never shipped in the Android application.
const CASTDOO_PLAY_SERVICE_ACCOUNT = defineSecret("CASTDOO_PLAY_SERVICE_ACCOUNT");
const CASTDOO_ANDROID_PACKAGE = "com.castdoo.app";
const CASTDOO_PLUS_PRODUCT = "castdoo_plus";
const CASTDOO_PLUS_BASE_PLANS = new Set(["monthly", "quarterly", "half-yearly", "yearly"]);
const ANDROID_PUBLISHER_SCOPE = "https://www.googleapis.com/auth/androidpublisher";

export const verifyCastDooSubscription = onCall(
  {
    region: "asia-south1",
    maxInstances: 5,
    secrets: [CASTDOO_PLAY_SERVICE_ACCOUNT],
  },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError("unauthenticated", "Sign in to verify this CastDoo purchase.");
    }

    const purchaseToken = typeof request.data?.purchaseToken === "string"
      ? request.data.purchaseToken.trim()
      : "";
    const productId = typeof request.data?.productId === "string"
      ? request.data.productId.trim()
      : "";

    if (productId !== CASTDOO_PLUS_PRODUCT || purchaseToken.length < 20 || purchaseToken.length > 4096) {
      throw new HttpsError("invalid-argument", "Invalid CastDoo subscription purchase.");
    }

    try {
      const googleAuth = new GoogleAuth({
        credentials: JSON.parse(CASTDOO_PLAY_SERVICE_ACCOUNT.value()) as {
          client_email: string;
          private_key: string;
        },
        scopes: [ANDROID_PUBLISHER_SCOPE],
      });
      const authClient = await googleAuth.getClient();
      const accessToken = await authClient.getAccessToken();
      if (!accessToken.token) throw new Error("Google Play API access token unavailable.");

      const encodedToken = encodeURIComponent(purchaseToken);
      const baseUrl = "https://androidpublisher.googleapis.com/androidpublisher/v3";
      const lookupUrl = `${baseUrl}/applications/${CASTDOO_ANDROID_PACKAGE}/purchases/subscriptionsv2/tokens/${encodedToken}`;
      const lookup = await fetch(lookupUrl, {
        headers: { Authorization: `Bearer ${accessToken.token}` },
      });
      if (!lookup.ok) {
        const detail = await lookup.text();
        logger.warn("Google Play subscription lookup failed", { status: lookup.status, detail: detail.slice(0, 500) });
        throw new HttpsError("failed-precondition", "Google Play could not verify this purchase.");
      }

      const subscription = await lookup.json() as {
        subscriptionState?: string;
        acknowledgementState?: string;
        lineItems?: Array<{
          productId?: string;
          expiryTime?: string;
          offerDetails?: { basePlanId?: string; offerId?: string };
        }>;
      };
      const lineItem = subscription.lineItems?.find((item) =>
        item.productId === CASTDOO_PLUS_PRODUCT &&
        CASTDOO_PLUS_BASE_PLANS.has(item.offerDetails?.basePlanId ?? "")
      );
      if (!lineItem) {
        throw new HttpsError("failed-precondition", "This purchase does not match a CastDoo Plus plan.");
      }

      const basePlanId = lineItem.offerDetails?.basePlanId ?? "";
      const expiryMillis = lineItem.expiryTime ? Date.parse(lineItem.expiryTime) : 0;
      if (!Number.isFinite(expiryMillis) || expiryMillis <= 0) {
        throw new HttpsError("failed-precondition", "Google Play returned an invalid subscription expiry.");
      }

      const state = subscription.subscriptionState ?? "SUBSCRIPTION_STATE_UNSPECIFIED";
      const withinPaidPeriod = expiryMillis > Date.now();
      const entitled = withinPaidPeriod && [
        "SUBSCRIPTION_STATE_ACTIVE",
        "SUBSCRIPTION_STATE_IN_GRACE_PERIOD",
        "SUBSCRIPTION_STATE_CANCELED",
      ].includes(state);

      const tokenHash = createHash("sha256").update(purchaseToken).digest("hex");
      const tokenRef = db.collection("playSubscriptionPurchases").doc(tokenHash);
      const entitlementRef = db.collection("userSubscriptions").doc(request.auth.uid);
      const expectedObfuscatedAccountId = createHash("sha256").update(request.auth.uid).digest("hex");
      const observedObfuscatedAccountId = (subscription as { externalAccountIdentifiers?: { obfuscatedExternalAccountId?: string } })
        .externalAccountIdentifiers?.obfuscatedExternalAccountId;
      if (observedObfuscatedAccountId && observedObfuscatedAccountId !== expectedObfuscatedAccountId) {
        throw new HttpsError("permission-denied", "This Google Play purchase belongs to a different CastDoo account.");
      }

      await db.runTransaction(async (transaction) => {
        const [existing, currentEntitlement] = await Promise.all([
          transaction.get(tokenRef),
          transaction.get(entitlementRef),
        ]);
        const existingUid = existing.get("uid");
        if (existing.exists && existingUid !== request.auth!.uid) {
          throw new HttpsError("permission-denied", "This purchase is already linked to another CastDoo account.");
        }
        transaction.set(tokenRef, {
          uid: request.auth!.uid,
          productId: CASTDOO_PLUS_PRODUCT,
          basePlanId,
          purchaseToken,
          subscriptionState: state,
          expiryTime: new Date(expiryMillis),
          updatedAt: FieldValue.serverTimestamp(),
        }, { merge: true });

        const currentExpiryMillis = currentEntitlement.get("expiryTime")?.toMillis?.() ?? 0;
        const samePurchase = currentEntitlement.get("purchaseTokenHash") === tokenHash;
        if (currentExpiryMillis <= expiryMillis || samePurchase) {
          transaction.set(entitlementRef, {
            tier: entitled ? "plus" : "free",
            active: entitled,
            productId: CASTDOO_PLUS_PRODUCT,
            basePlanId,
            subscriptionState: state,
            expiryTime: new Date(expiryMillis),
            purchaseTokenHash: tokenHash,
            verifiedAt: FieldValue.serverTimestamp(),
          }, { merge: true });
        }
      });

      // Acknowledge only after Google has confirmed the subscription.
      // A retry/restore can safely complete acknowledgement if this call fails.
      let acknowledgementPending = subscription.acknowledgementState === "ACKNOWLEDGEMENT_STATE_PENDING";
      if (acknowledgementPending) {
        const ackUrl = `${baseUrl}/applications/${CASTDOO_ANDROID_PACKAGE}/purchases/subscriptions/${CASTDOO_PLUS_PRODUCT}/tokens/${encodedToken}:acknowledge`;
        const ack = await fetch(ackUrl, {
          method: "POST",
          headers: {
            Authorization: `Bearer ${accessToken.token}`,
            "Content-Type": "application/json",
          },
          body: "{}",
        });
        if (ack.ok) acknowledgementPending = false;
        else logger.warn("Google Play subscription acknowledgement is pending", { status: ack.status, tokenHash });
      }

      return {
        verified: true,
        active: entitled,
        tier: entitled ? "plus" : "free",
        basePlanId,
        expiryTime: new Date(expiryMillis).toISOString(),
        subscriptionState: state,
        acknowledgementPending,
      };
    } catch (error) {
      if (error instanceof HttpsError) throw error;
      logger.error("CastDoo subscription verification failed", error);
      throw new HttpsError("internal", "Could not verify the Google Play purchase. Please try again.");
    }
  }
);
