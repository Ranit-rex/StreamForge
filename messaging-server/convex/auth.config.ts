import type { AuthConfig } from "convex/server";

// These issuer and audience values are derived from the existing CastDoo
// project configuration. Convex verifies signatures against each provider's
// public JWKS. No service-account or Supabase secret is stored here.
export default {
  providers: [
    {
      type: "customJwt",
      issuer: "https://securetoken.google.com/castdoo",
      jwks: "https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com",
      algorithm: "RS256",
      applicationID: "castdoo",
    },
    {
      type: "customJwt",
      issuer: "https://gpqvxqtqqsqfheecermk.supabase.co/auth/v1",
      jwks: "https://gpqvxqtqqsqfheecermk.supabase.co/auth/v1/.well-known/jwks.json",
      algorithm: "ES256",
      applicationID: "authenticated",
    },
  ],
} satisfies AuthConfig;
