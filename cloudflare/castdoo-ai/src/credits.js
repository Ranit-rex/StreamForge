import { neon } from "@neondatabase/serverless";

// A single HTTP SQL statement per balance read or deduction. Never trust client-supplied prices.
export const CREDIT_PLANS = Object.freeze({free:150,plus:1500,max:6000});
export const CREDIT_COSTS = Object.freeze({chat:1,reasoning:4,vision:5,image:20,agent:10});
const weekSql = "(timezone('Asia/Kolkata', now())::date - ((extract(isodow from timezone('Asia/Kolkata', now()))::int - 1) * interval '1 day'))::date";
function sqlFor(env) {
  if (!env.NEON_DATABASE_URL) throw new Error("credits_not_configured");
  return neon(env.NEON_DATABASE_URL);
}
export function creditLimit(tier) { return CREDIT_PLANS[tier] ?? CREDIT_PLANS.free; }
export function creditCost(action) { return CREDIT_COSTS[action] ?? null; }

// A single upsert also applies the fixed Monday 00:00 IST weekly rollover.
// Never accept tier or UID from the client; derive from verified Firebase/subscription state.
export async function getCredits(env, uid, verifiedTier="free") {
  const sql=sqlFor(env), tier=verifiedTier in CREDIT_PLANS?verifiedTier:"free";
  const rows=await sql.query(`
    INSERT INTO public.castdoo_ai_credit_balances(uid,tier,weekly_remaining,week_start)
    VALUES ($1,$2,$3,${weekSql})
    ON CONFLICT (uid) DO UPDATE SET
      tier=EXCLUDED.tier,
      weekly_remaining=CASE WHEN castdoo_ai_credit_balances.week_start < ${weekSql}
        THEN EXCLUDED.weekly_remaining ELSE castdoo_ai_credit_balances.weekly_remaining END,
      weekly_used=CASE WHEN castdoo_ai_credit_balances.week_start < ${weekSql}
        THEN 0 ELSE castdoo_ai_credit_balances.weekly_used END,
      week_start=${weekSql}
    RETURNING weekly_remaining,purchased_remaining,weekly_used,lifetime_used,week_start,tier
  `,[uid,tier,creditLimit(tier)]);
  return rows[0];
}

// One atomic statement: never overdraft; use weekly balance first, purchased second.
// No per-message audit rows. Return new balance from the same write.
export async function debitCredits(env,uid,action) {
  const cost=creditCost(action);
  if(!cost) throw new Error("invalid_credit_action");
  const sql=sqlFor(env);
  const rows=await sql.query(`
    UPDATE public.castdoo_ai_credit_balances SET
      weekly_remaining=GREATEST(0,weekly_remaining-$2),
      purchased_remaining=purchased_remaining-GREATEST(0,$2-weekly_remaining),
      weekly_used=weekly_used+LEAST(weekly_remaining,$2),
      lifetime_used=lifetime_used+$2,
      updated_at=now()
    WHERE uid=$1 AND weekly_remaining+purchased_remaining >= $2
    RETURNING weekly_remaining,purchased_remaining,weekly_used,lifetime_used,tier,week_start
  `,[uid,cost]);
  return rows[0]??null;
}

// Compensation on provider failure; reserve and refund must use a unique request ID
// before production activation to prevent duplicate retries from creating credits.
export async function refundCredits(env,uid,weeklyAmount,purchasedAmount) {
  if(!Number.isSafeInteger(weeklyAmount)||!Number.isSafeInteger(purchasedAmount)||weeklyAmount<0||purchasedAmount<0)throw new Error("invalid_refund");
  const sql=sqlFor(env);
  return (await sql.query(`
    UPDATE public.castdoo_ai_credit_balances SET
      weekly_remaining=weekly_remaining+$2,
      purchased_remaining=purchased_remaining+$3,
      weekly_used=GREATEST(0,weekly_used-$2),
      lifetime_used=GREATEST(0,lifetime_used-$2-$3),
      updated_at=now()
    WHERE uid=$1 RETURNING weekly_remaining,purchased_remaining
  `,[uid,weeklyAmount,purchasedAmount]))[0]??null;
}
