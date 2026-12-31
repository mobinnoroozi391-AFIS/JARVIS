const enc = new TextEncoder();
const json = (data, status = 200) => new Response(JSON.stringify(data), { status, headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" } });
const b64u = bytes => btoa(String.fromCharCode(...new Uint8Array(bytes))).replaceAll("+", "-").replaceAll("/", "_").replaceAll("=", "");
const unb64u = value => Uint8Array.from(atob(value.replace(/-/g, "+").replace(/_/g, "/") + "=".repeat((4 - value.length % 4) % 4)), c => c.charCodeAt(0));
async function mac(value, secret) {
  const key = await crypto.subtle.importKey("raw", enc.encode(secret), { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
  const body = b64u(enc.encode(JSON.stringify(value)));
  return body + "." + b64u(await crypto.subtle.sign("HMAC", key, enc.encode(body)));
}
async function auth(token, secret) {
  try {
    const [body, signature] = token.split(".");
    if (!body || !signature) return null;
    const key = await crypto.subtle.importKey("raw", enc.encode(secret), { name: "HMAC", hash: "SHA-256" }, false, ["verify"]);
    if (!await crypto.subtle.verify("HMAC", key, unb64u(signature), enc.encode(body))) return null;
    const value = JSON.parse(new TextDecoder().decode(unb64u(body)));
    return value.exp > Date.now() && value.sub && value.aid ? value : null;
  } catch { return null; }
}
async function hash(value) { return b64u(await crypto.subtle.digest("SHA-256", enc.encode(value))); }
function cursorEncode(t, id) { return b64u(enc.encode(JSON.stringify({ t, id }))); }
function cursorDecode(value) {
  if (!value) return { t: 0, id: "" };
  try { const x = JSON.parse(new TextDecoder().decode(unb64u(value))); return { t: Math.max(0, Number(x.t) || 0), id: String(x.id || "") }; }
  catch { return { t: 0, id: "" }; }
}
export default {
 async fetch(request, env) {
  const url = new URL(request.url), path = url.pathname, now = Date.now();
  try {
   if (request.method === "GET" && path === "/health") {
    const row = await env.DB.prepare("SELECT COUNT(*) AS n FROM sqlite_master WHERE type='table' AND name IN ('devices','memories','accounts','rate_limits')").first();
    return json({ ok: row?.n === 4, service: "jarvis-memory-api", version: "2.1.0" });
   }
   if (request.method === "POST" && path === "/v1/pair") {
    if (!env.PAIRING_CODE || !env.AUTH_SECRET || !env.ACCOUNT_ID) return json({ error: "server_not_configured" }, 503);
    const ip = request.headers.get("CF-Connecting-IP") || "unknown";
    const bucket = "pair:" + ip;
    const limit = await env.DB.prepare("INSERT INTO rate_limits(bucket,window_started_at,hits) VALUES(?,?,1) ON CONFLICT(bucket) DO UPDATE SET hits=CASE WHEN ?-window_started_at>600000 THEN 1 ELSE hits+1 END,window_started_at=CASE WHEN ?-window_started_at>600000 THEN ? ELSE window_started_at END RETURNING hits").bind(bucket, now, now, now, now).first();
    if ((limit?.hits || 0) > 8) return json({ error: "rate_limited" }, 429);
    const body = await request.json();
    if (typeof body.pairingCode !== "string" || body.pairingCode.length < 16 || body.pairingCode.length > 256) return json({ error: "invalid_pairing_code" }, 401);
    if (await hash(body.pairingCode) !== await hash(env.PAIRING_CODE)) return json({ error: "invalid_pairing_code" }, 401);
    const deviceId = typeof body.deviceId === "string" && /^[a-zA-Z0-9._:-]{8,100}$/.test(body.deviceId) ? body.deviceId : crypto.randomUUID();
    const label = typeof body.label === "string" ? body.label.trim().slice(0, 80) || "Android device" : "Android device";
    await env.DB.prepare("INSERT INTO accounts(account_id,created_at) VALUES(?,?) ON CONFLICT(account_id) DO NOTHING").bind(env.ACCOUNT_ID, now).run();
    await env.DB.prepare("INSERT INTO devices(device_id,account_id,label,created_at,last_seen_at,revoked_at) VALUES(?,?,?,?,?,NULL) ON CONFLICT(device_id) DO UPDATE SET account_id=excluded.account_id,label=excluded.label,last_seen_at=excluded.last_seen_at,revoked_at=NULL").bind(deviceId, env.ACCOUNT_ID, label, now, now).run();
    return json({ deviceId, token: await mac({ sub: deviceId, aid: env.ACCOUNT_ID, exp: now + 2592000000 }, env.AUTH_SECRET), expiresAt: now + 2592000000 });
   }
   const header = request.headers.get("authorization") || "";
   const claims = header.startsWith("Bearer ") && env.AUTH_SECRET ? await auth(header.slice(7), env.AUTH_SECRET) : null;
   if (!claims) return json({ error: "unauthorized" }, 401);
   const device = await env.DB.prepare("SELECT device_id,label FROM devices WHERE device_id=? AND account_id=? AND revoked_at IS NULL").bind(claims.sub, claims.aid).first();
   if (!device) return json({ error: "device_revoked" }, 401);
   await env.DB.prepare("UPDATE devices SET last_seen_at=? WHERE device_id=? AND account_id=?").bind(now, claims.sub, claims.aid).run();

   if (request.method === "POST" && path === "/v1/memories") {
    const body = await request.json();
    if (!Array.isArray(body.items) || body.items.length > 100) return json({ error: "items_must_be_array_max_100" }, 400);
    const accepted = [];
    for (const item of body.items) {
     if (!item || typeof item.id !== "string" || item.id.length > 100 || typeof item.text !== "string" || !item.text.trim() || item.text.length > 20000) continue;
     const kind = ["SHORT_TERM", "LONG_TERM", "OPERATIONAL"].includes(item.kind) ? item.kind : "LONG_TERM";
     const created = Number.isSafeInteger(item.createdAt) && item.createdAt > 0 ? item.createdAt : now;
     const updated = Number.isSafeInteger(item.updatedAt) && item.updatedAt > 0 ? item.updatedAt : now;
     const deletedAt = Number.isSafeInteger(item.deletedAt) && item.deletedAt > 0 ? item.deletedAt : null;
     const eventAt = Number.isSafeInteger(item.eventAt) && item.eventAt > 0 ? item.eventAt : null;
     const label = typeof item.sourceDeviceLabel === "string" ? item.sourceDeviceLabel.slice(0,80) : device.label;
     const location = typeof item.locationLabel === "string" ? item.locationLabel.slice(0,160) : null;
     const importance = Math.max(0, Math.min(5, Number(item.importance) || 0));
     await env.DB.prepare("INSERT INTO memories(memory_id,account_id,kind,text,created_at,updated_at,version,deleted_at,source_device_id,source_device_label,event_at,location_label,importance) VALUES(?,?,?,?,?,?,1,?,?,?,?,?,?) ON CONFLICT(memory_id) DO UPDATE SET kind=excluded.kind,text=excluded.text,updated_at=excluded.updated_at,version=memories.version+1,deleted_at=excluded.deleted_at,source_device_id=excluded.source_device_id,source_device_label=excluded.source_device_label,event_at=excluded.event_at,location_label=excluded.location_label,importance=excluded.importance WHERE memories.account_id=excluded.account_id AND excluded.updated_at>memories.updated_at").bind(item.id, claims.aid, kind, item.text.trim(), created, updated, deletedAt, claims.sub, label, eventAt, location, importance).run();
     accepted.push(item.id);
    }
    return json({ accepted: accepted.length, ids: accepted });
   }
   if (request.method === "GET" && path === "/v1/memories") {
    const cursor = cursorDecode(url.searchParams.get("cursor"));
    const limit = Math.min(100, Math.max(1, Number(url.searchParams.get("limit")) || 50));
    const result = await env.DB.prepare("SELECT memory_id AS id,kind,text,created_at AS createdAt,updated_at AS updatedAt,deleted_at AS deletedAt,source_device_id AS sourceDeviceId,source_device_label AS sourceDeviceLabel,event_at AS eventAt,location_label AS locationLabel,importance FROM memories WHERE account_id=? AND (updated_at>? OR (updated_at=? AND memory_id>?)) ORDER BY updated_at,memory_id LIMIT ?").bind(claims.aid, cursor.t, cursor.t, cursor.id, limit).all();
    const items = result.results || [], last = items.at(-1);
    return json({ items, nextCursor: last ? cursorEncode(last.updatedAt, last.id) : url.searchParams.get("cursor") || "" });
   }
   if (request.method === "GET" && path === "/v1/devices") {
    const result = await env.DB.prepare("SELECT device_id AS deviceId,label,created_at AS createdAt,last_seen_at AS lastSeenAt,revoked_at AS revokedAt FROM devices WHERE account_id=? ORDER BY created_at").bind(claims.aid).all();
    return json({ devices: result.results || [] });
   }
   if (request.method === "DELETE" && path.startsWith("/v1/memories/")) {
    const id = decodeURIComponent(path.slice("/v1/memories/".length));
    if (!id || id.length > 100) return json({ error: "invalid_id" }, 400);
    await env.DB.prepare("UPDATE memories SET deleted_at=?,updated_at=?,version=version+1,source_device_id=? WHERE memory_id=? AND account_id=?").bind(now, now, claims.sub, id, claims.aid).run();
    return json({ deleted: true, id });
   }
   if (request.method === "POST" && path.startsWith("/v1/devices/") && path.endsWith("/revoke")) {
    const id = decodeURIComponent(path.slice("/v1/devices/".length, -"/revoke".length));
    if (!id || id === claims.sub) return json({ error: "cannot_revoke_current_device" }, 400);
    await env.DB.prepare("UPDATE devices SET revoked_at=? WHERE device_id=? AND account_id=? AND revoked_at IS NULL").bind(now, id, claims.aid).run();
    return json({ revoked: true, deviceId: id });
   }
   return json({ error: "not_found" }, 404);
  } catch (error) { return json({ error: "internal_error", detail: String(error).slice(0, 160) }, 500); }
 }
};
