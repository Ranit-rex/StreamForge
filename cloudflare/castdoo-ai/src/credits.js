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
    WITH changed AS (
    INSERT INTO public.castdoo_ai_credit_balances(uid,tier,weekly_remaining,week_start)
    VALUES ($1,$2,$3,${weekSql})
    ON CONFLICT (uid) DO UPDATE SET
      tier=EXCLUDED.tier,
      weekly_remaining=CASE
        WHEN castdoo_ai_credit_balances.week_start < ${weekSql} THEN EXCLUDED.weekly_remaining
        WHEN castdoo_ai_credit_balances.tier IS DISTINCT FROM EXCLUDED.tier
          THEN LEAST(EXCLUDED.weekly_remaining, GREATEST(0,
            castdoo_ai_credit_balances.weekly_remaining
            + EXCLUDED.weekly_remaining
            - CASE castdoo_ai_credit_balances.tier
                WHEN 'plus' THEN 1500 WHEN 'max' THEN 6000 ELSE 150 END))
        ELSE castdoo_ai_credit_balances.weekly_remaining END,
      weekly_used=CASE WHEN castdoo_ai_credit_balances.week_start < ${weekSql}
        THEN 0 ELSE castdoo_ai_credit_balances.weekly_used END,
      week_start=${weekSql}
    WHERE castdoo_ai_credit_balances.week_start < ${weekSql}
       OR castdoo_ai_credit_balances.tier IS DISTINCT FROM EXCLUDED.tier
    RETURNING weekly_remaining,purchased_remaining,weekly_used,lifetime_used,week_start,tier
    ) SELECT * FROM changed
    UNION ALL
    SELECT weekly_remaining,purchased_remaining,weekly_used,lifetime_used,week_start,tier
    FROM public.castdoo_ai_credit_balances WHERE uid=$1 AND NOT EXISTS (SELECT 1 FROM changed)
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

// Resolve the next globally fixed weekly reset without a second database query.
// For the UI, always use the server-calculated date, never device-local assumptions.
export function nextResetFromWeekStart(weekStart) {
  const day=weekStart instanceof Date ? weekStart.toISOString().slice(0,10) : String(weekStart).slice(0,10);
  const date=new Date(day+"T00:00:00+05:30");
  return new Date(date.getTime()+7*86400000).toISOString();
}
export function presentCredits(row) {
  if(!row)return null;
  const limit=creditLimit(row.tier);
  const remaining=Number(row.weekly_remaining);
  const purchased=Number(row.purchased_remaining);
  return {
    tier:row.tier,
    weekly_limit:limit,
    weekly_remaining:remaining,
    purchased_remaining:purchased,
    total_remaining:remaining+purchased,
    weekly_used:Number(row.weekly_used),
    lifetime_used:Number(row.lifetime_used),
    weekly_percent:Math.max(0,Math.min(100,Math.round(remaining/limit*100))),
    reset_at:nextResetFromWeekStart(row.week_start)
  };
}

// One SQL request, one idempotency key: grant only once for each verified event.
// Caller MUST validate admin role, the 6-digit ID -> UID mapping and the amount.
export async function grantPurchasedCredits(env,uid,amount,grantId) {
  if(!uid || !Number.isSafeInteger(amount) || amount<1 || amount>100000 || !/^[a-zA-Z0-9:_-]{8,180}$/.test(grantId))
    throw new Error("invalid_grant");
  const sql=sqlFor(env);
  // Rare grant path: initialize without overwriting an existing verified tier.
  await sql.query(`INSERT INTO public.castdoo_ai_credit_balances(uid,tier,weekly_remaining,week_start)
    VALUES ($1,'free',150,${weekSql}) ON CONFLICT(uid) DO NOTHING`,[uid]);
  const rows=await sql.query(`
    WITH accepted AS (
      INSERT INTO public.castdoo_ai_credit_grants(grant_id,uid,credits)
      VALUES ($1,$2,$3)
      ON CONFLICT (grant_id) DO NOTHING
      RETURNING uid,credits
    ), applied AS (
      UPDATE public.castdoo_ai_credit_balances b
      SET purchased_remaining=b.purchased_remaining+a.credits,updated_at=now()
      FROM accepted a WHERE b.uid=a.uid
      RETURNING b.weekly_remaining,b.purchased_remaining,b.weekly_used,b.lifetime_used,b.week_start,b.tier
    )
    SELECT * FROM applied
  `,[grantId,uid,amount]);
  return rows[0]??null;
}

// Idempotent reservation: one SQL round-trip, atomic row lock and request marker.
// Duplicate request IDs cannot charge twice, including concurrent retries.
export async function reserveCredits(env, uid, action, requestId, tier, retry=true) {
  const cost=creditCost(action);
  if(!cost || !/^[0-9a-f]{8}-[0-9a-f-]{27,36}$/i.test(requestId))throw new Error("invalid_reservation");
  const sql=sqlFor(env);
  const rows=await sql.query(`
    WITH locked AS MATERIALIZED (
      SELECT uid,weekly_remaining,purchased_remaining,week_start
      FROM public.castdoo_ai_credit_balances
      WHERE uid=$1 AND tier=$5 AND week_start=${weekSql} AND weekly_remaining+purchased_remaining >= $3
      FOR UPDATE
    ), reservation AS (
      INSERT INTO public.castdoo_ai_credit_requests(request_id,uid,action,weekly_charged,purchased_charged,week_start)
      SELECT $2::uuid,uid,$4,LEAST(weekly_remaining,$3),GREATEST(0,$3-weekly_remaining),week_start
      FROM locked ON CONFLICT (request_id) DO NOTHING
      RETURNING uid,weekly_charged,purchased_charged
    ), charged AS (
      UPDATE public.castdoo_ai_credit_balances b SET
        weekly_remaining=b.weekly_remaining-r.weekly_charged,
        purchased_remaining=b.purchased_remaining-r.purchased_charged,
        weekly_used=b.weekly_used+r.weekly_charged,
        lifetime_used=b.lifetime_used+r.weekly_charged+r.purchased_charged,
        updated_at=now()
      FROM reservation r WHERE b.uid=r.uid
      RETURNING b.weekly_remaining,b.purchased_remaining,b.weekly_used,b.lifetime_used,b.week_start,b.tier
    )
    SELECT * FROM charged
    UNION ALL
    SELECT NULL,NULL,NULL,NULL,NULL,NULL
    WHERE NOT EXISTS (SELECT 1 FROM public.castdoo_ai_credit_balances
                      WHERE uid=$1 AND tier=$5 AND week_start=${weekSql})
      AND NOT EXISTS (SELECT 1 FROM charged)
  `,[uid,requestId,cost,action,tier]);
  // Initialize or roll over only on a missing balance, plan change or new week.
  if(rows.length && rows[0].tier==null){
    if(!retry)throw new Error("credit_plan_changed");
    await getCredits(env,uid,tier);
    return reserveCredits(env,uid,action,requestId,tier,false);
  }
  return rows[0]??null;
}

// One-time refund; changing the request state is the idempotency gate.
export async function refundReservation(env,uid,requestId) {
  const sql=sqlFor(env);
  const rows=await sql.query(`
    WITH reversed AS (
      UPDATE public.castdoo_ai_credit_requests SET state='refunded'
      WHERE request_id=$2::uuid AND uid=$1 AND state='reserved'
      RETURNING uid,weekly_charged,purchased_charged,week_start
    ), restored AS (
      UPDATE public.castdoo_ai_credit_balances b SET
        weekly_remaining=b.weekly_remaining+CASE WHEN b.week_start=r.week_start THEN r.weekly_charged ELSE 0 END,
        purchased_remaining=b.purchased_remaining+r.purchased_charged,
        weekly_used=CASE WHEN b.week_start=r.week_start THEN GREATEST(0,b.weekly_used-r.weekly_charged) ELSE b.weekly_used END,
        lifetime_used=GREATEST(0,b.lifetime_used-r.weekly_charged-r.purchased_charged),
        updated_at=now()
      FROM reversed r WHERE b.uid=r.uid
      RETURNING b.weekly_remaining,b.purchased_remaining
    ) SELECT * FROM restored
  `,[uid,requestId]);
  return rows[0]??null;
}
export async function settleReservation(env,uid,requestId) {
  const sql=sqlFor(env);
  const rows=await sql.query(`
    UPDATE public.castdoo_ai_credit_requests SET state='settled'
    WHERE uid=$1 AND request_id=$2::uuid AND state='reserved'
    RETURNING request_id
  `,[uid,requestId]);
  return rows.length>0;
}

 
// Finalize a reserved request against provider-reported usage, not a fixed
// per-message fee. Keep all adjustments and state transition atomic.
export async function settleReservationWithUsage(env, uid, requestId, usage, level="medium") {
  const prompt=Number(usage?.prompt_tokens??usage?.input_tokens);
  const completion=Number(usage?.completion_tokens??usage?.output_tokens);
  const reasoning=Number(usage?.completion_tokens_details?.reasoning_tokens??usage?.output_tokens_details?.reasoning_tokens??0);
  if(!Number.isSafeInteger(prompt)||prompt<0||!Number.isSafeInteger(completion)||completion<0||
    !Number.isSafeInteger(reasoning)||reasoning<0||reasoning>completion)throw new Error("invalid_provider_usage");
  const cost=Math.max(1,Math.ceil((prompt+4*(completion-reasoning)+6*reasoning)/1000));
  const sql=sqlFor(env);
  const rows=await sql.query(`
    WITH reservation AS MATERIALIZED (
      SELECT request_id,uid,weekly_charged,purchased_charged,week_start
      FROM public.castdoo_ai_credit_requests
      WHERE request_id=$2::uuid AND uid=$1 AND state='reserved'
      FOR UPDATE
    ), balance AS MATERIALIZED (
      SELECT b.uid,b.weekly_remaining,b.purchased_remaining,b.week_start,
        r.weekly_charged,r.purchased_charged,r.week_start AS reserved_week,
        LEAST($3::integer,b.weekly_remaining+b.purchased_remaining+r.weekly_charged+r.purchased_charged) AS charge
      FROM public.castdoo_ai_credit_balances b JOIN reservation r ON b.uid=r.uid
      FOR UPDATE OF b
    ), adjustment AS (
      UPDATE public.castdoo_ai_credit_balances b SET
        weekly_remaining=GREATEST(0,b.weekly_remaining+
          CASE WHEN b.week_start=x.reserved_week THEN x.weekly_charged ELSE 0 END-
          LEAST(x.charge,b.weekly_remaining+CASE WHEN b.week_start=x.reserved_week THEN x.weekly_charged ELSE 0 END)),
        purchased_remaining=b.purchased_remaining+x.purchased_charged-
          GREATEST(0,x.charge-(b.weekly_remaining+CASE WHEN b.week_start=x.reserved_week THEN x.weekly_charged ELSE 0 END)),
        weekly_used=GREATEST(0,b.weekly_used-
          CASE WHEN b.week_start=x.reserved_week THEN x.weekly_charged ELSE 0 END)+
          LEAST(x.charge,b.weekly_remaining+CASE WHEN b.week_start=x.reserved_week THEN x.weekly_charged ELSE 0 END),
        lifetime_used=GREATEST(0,b.lifetime_used-x.weekly_charged-x.purchased_charged)+x.charge,
        updated_at=now()
      FROM balance x WHERE b.uid=x.uid
      RETURNING x.charge
    ), settled AS (
      UPDATE public.castdoo_ai_credit_requests r SET state='settled'
      WHERE r.request_id=$2::uuid AND r.uid=$1 AND r.state='reserved'
        AND EXISTS (SELECT 1 FROM adjustment)
      RETURNING request_id
    ) SELECT charge FROM adjustment WHERE EXISTS (SELECT 1 FROM settled)
  `,[uid,requestId,cost]);
  if(!rows.length)throw new Error("credit_settlement_failed");
  return {charged:Number(rows[0].charge),calculated:cost,insufficient:Number(rows[0].charge)<cost};
}
