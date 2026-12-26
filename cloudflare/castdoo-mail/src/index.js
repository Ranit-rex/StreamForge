/**
 * CastDoo Mail — isolated Cloudflare Worker entrypoint.
 * No public mailbox endpoints are enabled until Firebase ID-token verification,
 * Neon credentials, provider webhook signatures and R2 bindings are configured.
 * This intentionally does not modify castdoo-data-api.
 */
export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (request.method === "GET" && url.pathname === "/health") {
      return Response.json({
        service: "castdoo-mail",
        status: "setup",
        domain: "castdoo.com",
        storageConfigured: Boolean(env.MAIL_BUCKET),
        databaseConfigured: Boolean(env.DATABASE_URL),
        firebaseConfigured: Boolean(env.FIREBASE_PROJECT_ID),
      }, { headers: { "Cache-Control": "no-store" } });
    }
    return Response.json({ error: "Mail API not enabled" }, { status: 503, headers: { "Cache-Control": "no-store" } });
  },
  async scheduled(controller, env, ctx) {
    // Intentionally disabled until authenticated Neon + R2 deletion
    // is implemented and verified; do not delete mail on a partial setup.
  },
};
