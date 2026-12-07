import { cronJobs } from "convex/server";
import { internal } from "./_generated/api";

const crons = cronJobs();

// DM queue expires after 24 hours. Run hourly; each batch is bounded.
crons.interval("purge expired DM queue", { hours: 1 }, internal.retention.purgeExpiredDirectMessages, {});

// Group ciphertext and encrypted attachments are purged at 00:00 UTC on day 1.
crons.monthly("monthly group-message purge", { day: 1, hourUTC: 0, minuteUTC: 0 }, internal.groups.purgeGroupMessages, {});

export default crons;
