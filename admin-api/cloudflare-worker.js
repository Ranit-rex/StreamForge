import { DurableObject } from "cloudflare:workers";

const PORT = 8080;
const INACTIVITY_TIMEOUT_MS = 5 * 60 * 1000;

const CONTAINER_ENV_KEYS = [
  "MONGODB_URI", "MONGODB_DATABASE",
  "FIREBASE_SERVICE_ACCOUNT_CASTDOO", "FIREBASE_SERVICE_ACCOUNT_CASTDOO_S4",
  "ADMIN_API_KEY", "CASTDOO_ADMIN_PAIRING_CODE", "CASTDOO_ADMIN_CONTROL_TOKEN",
  "SUPABASE_URL", "SUPABASE_SERVICE_ROLE_KEY", "SUPABASE_SERVICE_KEY", "SUPABASE_SECRET_KEY",
  "NEON_DATABASE_URL", "WEB_PUSH_PUBLIC_KEY", "WEB_PUSH_PRIVATE_KEY", "WEB_PUSH_SUBJECT"
];

export class CastDooAdminContainer extends DurableObject {
  starting;

  constructor(ctx, env) {
    super(ctx, env);
    if (this.ctx.container?.running) {
      void this.ctx.blockConcurrencyWhile(() =>
        this.ctx.container.setInactivityTimeout(INACTIVITY_TIMEOUT_MS)
      );
    }
  }

  async fetch(request) {
    this.starting ??= this.startAndWaitForPort().finally(() => {
      this.starting = undefined;
    });
    await this.starting;
    const url = new URL(request.url);
    url.protocol = "http:";
    url.host = "container";
    const forwarded = new Request(url, request);
    forwarded.headers.delete("host");
    // Returning the port response directly preserves WebSocket upgrades.
    return this.ctx.container.getTcpPort(PORT).fetch(forwarded);
  }

  async startAndWaitForPort() {
    const container = this.ctx.container;
    if (!container.running) {
      const containerEnv = {};
      for (const key of CONTAINER_ENV_KEYS) {
        const value = this.env[key];
        if (typeof value === "string" && value.length) containerEnv[key] = value;
      }
      container.start({
        image: container.images.base,
        instance: "lite",
        enableInternet: true,
        env: containerEnv
      });
    }
    await container.setInactivityTimeout(INACTIVITY_TIMEOUT_MS);
    const port = container.getTcpPort(PORT);
    let lastError;
    for (let attempt = 0; attempt < 100; attempt++) {
      try {
        const response = await port.fetch("http://container/health", {
          signal: AbortSignal.timeout(1000)
        });
        await response.body?.cancel();
        if (response.ok) return;
        lastError = new Error("Admin API health check returned " + response.status);
      } catch (error) {
        lastError = error;
      }
      await scheduler.wait(200);
    }
    throw new Error("CastDoo Admin API container did not become ready on port " + PORT, {
      cause: lastError
    });
  }
}

export default {
  async fetch(request, env) {
    return env.CASTDOO_ADMIN_API.getByName("castdoo-admin-api").fetch(request);
  }
};
