const enc = new TextEncoder();
const json = (data, status = 200) => new Response(JSON.stringify(data), {
  status,
  headers: {
    "Content-Type": "application/json",
    "Cache-Control": "no-store",
    "Access-Control-Allow-Origin": "*",
    "Access-Control-Allow-Methods": "POST,GET,OPTIONS",
    "Access-Control-Allow-Headers": "Content-Type,Authorization"
  }
});
const b64 = bytes => btoa(String.fromCharCode(...new Uint8Array(bytes)))
  .replace(/\\+/g, "-").replace(/\\//g, "_").replace(/=+$/, "");
const rand = n => { const a = new Uint8Array(n); crypto.getRandomValues(a); return a; };
async function digest(value) {
  return b64(await crypto.subtle.digest("SHA-256", enc.encode(value)));
}
async function passwordHash(password, salt) {
  const key = await crypto.subtle.importKey("raw", enc.encode(password), "PBKDF2", false, ["deriveBits"]);
  return b64(await crypto.subtle.deriveBits({
    name: "PBKDF2", salt: enc.encode(salt), iterations: 210000, hash: "SHA-256"
  }, key, 256));
}
function validEmail(value) {
  return /^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$/.test(value) && value.length <= 254;
}
function normalizePhone(value) {
  let phone = String(value || "").replace(/[\\s()-]/g, "");
  if (phone.startsWith("+")) phone = phone.slice(1);
  if (/^[6-9]\\d{9}$/.test(phone)) phone = "91" + phone;
  return /^91[6-9]\\d{9}$/.test(phone) ? phone : "";
}
async function currentUser(request, env) {
  const token = (request.headers.get("Authorization") || "").replace(/^Bearer\\s+/i, "");
  if (!token) return null;
  return env.USERS_DB.prepare(
    "SELECT u.id,u.email,u.display_name,u.phone_number FROM sessions s JOIN users u ON u.id=s.user_id WHERE s.id_hash=? AND s.revoked_at IS NULL AND s.expires_at>? AND u.status='active'"
  ).bind(await digest(token), String(Date.now())).first();
}
async function createSession(request, env, user) {
  const token = b64(rand(32));
  const now = Date.now();
  const expires = now + 2592000000;
  await env.USERS_DB.prepare(
    "INSERT INTO sessions(id_hash,user_id,created_at,expires_at,last_seen_at,user_agent) VALUES(?,?,?,?,?,?)"
  ).bind(await digest(token), user.id, String(now), String(expires), String(now),
    (request.headers.get("User-Agent") || "").slice(0, 300)).run();
  return { token, expiresAt: expires, user: {
    id: user.id, email: user.email || "", name: user.display_name,
    phone: user.phone_number || ""
  }};
}
async function phoneRateLimit(env, phone) {
  const now = Date.now();
  const bucket = "phone-otp:" + phone;
  const row = await env.USERS_DB.prepare(
    "SELECT attempts,window_start,blocked_until FROM auth_rate_limits WHERE bucket=?"
  ).bind(bucket).first();
  if (row?.blocked_until && Number(row.blocked_until) > now) return false;
  if (!row || now - Number(row.window_start) > 10 * 60 * 1000) {
    await env.USERS_DB.prepare(
      "INSERT INTO auth_rate_limits(bucket,attempts,window_start,blocked_until) VALUES(?,1,?,NULL) ON CONFLICT(bucket) DO UPDATE SET attempts=1,window_start=excluded.window_start,blocked_until=NULL"
    ).bind(bucket, now).run();
    return true;
  }
  if (Number(row.attempts) >= 4) {
    await env.USERS_DB.prepare(
      "UPDATE auth_rate_limits SET blocked_until=? WHERE bucket=?"
    ).bind(now + 15 * 60 * 1000, bucket).run();
    return false;
  }
  await env.USERS_DB.prepare(
    "UPDATE auth_rate_limits SET attempts=attempts+1 WHERE bucket=?"
  ).bind(bucket).run();
  return true;
}
async function sendPhoneOtp(env, phone) {
  if (!env.MSG91_AUTHKEY || !env.MSG91_TEMPLATE_ID) {
    return { ok: false, status: 503, error: "SMS provider is not configured yet." };
  }
  const url = "https://control.msg91.com/api/v5/otp?template_id=" +
    encodeURIComponent(env.MSG91_TEMPLATE_ID) + "&mobile=" + encodeURIComponent(phone) +
    "&otp_length=6&otp_expiry=5";
  const response = await fetch(url, {
    method: "POST",
    headers: { authkey: env.MSG91_AUTHKEY, "content-type": "application/json" },
    body: JSON.stringify({})
  });
  const result = await response.json().catch(() => ({}));
  if (!response.ok || result.type !== "success") {
    return { ok: false, status: 502, error: "SMS provider could not send the OTP." };
  }
  return { ok: true };
}
export default {
  async fetch(request, env) {
    if (request.method === "OPTIONS") return new Response(null, {
      headers: {
        "Access-Control-Allow-Origin": "*",
        "Access-Control-Allow-Methods": "POST,GET,OPTIONS",
        "Access-Control-Allow-Headers": "Content-Type,Authorization"
      }
    });
    const path = new URL(request.url).pathname;
    try {
      if (path === "/health" && request.method === "GET") {
        return json({ ok: true, service: "JARVIS Auth API" });
      }

      // Existing email/password authentication remains available.
      if (path === "/auth/signup" && request.method === "POST") {
        const data = await request.json();
        const email = String(data.email || "").trim().toLowerCase();
        const name = String(data.name || "").trim();
        const password = String(data.password || "");
        if (!validEmail(email) || name.length < 2 || name.length > 60 ||
            password.length < 10 || password.length > 128) {
          return json({ success: false, error: "Valid email, name and password (10–128 characters) required." }, 400);
        }
        if (await env.USERS_DB.prepare("SELECT id FROM users WHERE email=?").bind(email).first()) {
          return json({ success: false, error: "An account with this email already exists." }, 409);
        }
        const id = crypto.randomUUID(), salt = b64(rand(16));
        const hash = await passwordHash(password, salt), now = String(Date.now());
        await env.USERS_DB.prepare(
          "INSERT INTO users(id,email,display_name,password_hash,password_salt,created_at,updated_at) VALUES(?,?,?,?,?,?,?)"
        ).bind(id, email, name, hash, salt, now, now).run();
        await env.USERS_DB.prepare("INSERT INTO user_profiles(user_id,updated_at) VALUES(?,?)").bind(id, now).run();
        return json({ success: true, message: "Account created. Please log in." }, 201);
      }
      if (path === "/auth/login" && request.method === "POST") {
        const data = await request.json();
        const email = String(data.email || "").trim().toLowerCase();
        const password = String(data.password || "");
        if (!validEmail(email) || !password) return json({ success: false, error: "Email and password required." }, 400);
        const user = await env.USERS_DB.prepare(
          "SELECT id,email,display_name,password_hash,password_salt,status FROM users WHERE email=?"
        ).bind(email).first();
        if (!user || user.status !== "active" || !user.password_hash ||
            await passwordHash(password, user.password_salt) !== user.password_hash) {
          return json({ success: false, error: "Email or password is incorrect." }, 401);
        }
        return json({ success: true, ...await createSession(request, env, user) });
      }

      // Phone login: name is needed only for a new account; returning users can leave it blank.
      if (path === "/auth/phone/send-otp" && request.method === "POST") {
        const data = await request.json();
        const phone = normalizePhone(data.phone);
        const name = String(data.name || "").trim();
        if (!phone) return json({ success: false, error: "Enter a valid Indian mobile number." }, 400);
        const existing = await env.USERS_DB.prepare(
          "SELECT id FROM users WHERE phone_number=?"
        ).bind(phone).first();
        if (!existing && (name.length < 2 || name.length > 60)) {
          return json({ success: false, error: "For a new account, enter your name (2–60 characters)." }, 400);
        }
        if (!await phoneRateLimit(env, phone)) {
          return json({ success: false, error: "Too many OTP requests. Please try again after 15 minutes." }, 429);
        }
        const sent = await sendPhoneOtp(env, phone);
        if (!sent.ok) return json({ success: false, error: sent.error }, sent.status);
        return json({ success: true, message: "OTP sent. It expires in 5 minutes." });
      }

      if (path === "/auth/phone/verify-otp" && request.method === "POST") {
        const data = await request.json();
        const phone = normalizePhone(data.phone);
        const otp = String(data.otp || "").trim();
        const name = String(data.name || "").trim();
        if (!phone || !/^\\d{6}$/.test(otp)) {
          return json({ success: false, error: "Enter the valid mobile number and 6-digit OTP." }, 400);
        }
        if (!env.MSG91_AUTHKEY) return json({ success: false, error: "SMS provider is not configured yet." }, 503);
        const verifyUrl = "https://control.msg91.com/api/v5/otp/verify?otp=" +
          encodeURIComponent(otp) + "&mobile=" + encodeURIComponent(phone);
        const verifyResponse = await fetch(verifyUrl, {
          headers: { authkey: env.MSG91_AUTHKEY }
        });
        const verified = await verifyResponse.json().catch(() => ({}));
        if (!verifyResponse.ok || verified.type !== "success") {
          return json({ success: false, error: "OTP is incorrect or expired. Please try again." }, 401);
        }
        let user = await env.USERS_DB.prepare(
          "SELECT id,email,display_name,phone_number,status FROM users WHERE phone_number=?"
        ).bind(phone).first();
        const now = String(Date.now());
        if (!user) {
          if (name.length < 2 || name.length > 60) {
            return json({ success: false, error: "Enter your name to create the account." }, 400);
          }
          const id = crypto.randomUUID();
          const syntheticEmail = phone + "@phone.jarvis.invalid";
          await env.USERS_DB.prepare(
            "INSERT INTO users(id,email,display_name,password_hash,password_salt,created_at,updated_at,phone_number,phone_verified_at) VALUES(?,?,?,?,?,?,?,?,?)"
          ).bind(id, syntheticEmail, name, "PHONE_ONLY", "PHONE_ONLY", now, now, phone, now).run();
          await env.USERS_DB.prepare(
            "INSERT INTO user_profiles(user_id,updated_at) VALUES(?,?)"
          ).bind(id, now).run();
          user = { id, email: "", display_name: name, phone_number: phone, status: "active" };
        } else if (user.status !== "active") {
          return json({ success: false, error: "This account is not active." }, 403);
        } else {
          await env.USERS_DB.prepare(
            "UPDATE users SET phone_verified_at=?,updated_at=? WHERE id=?"
          ).bind(now, now, user.id).run();
        }
        await env.USERS_DB.prepare(
          "UPDATE auth_rate_limits SET attempts=0,blocked_until=NULL WHERE bucket=?"
        ).bind("phone-otp:" + phone).run();
        return json({ success: true, ...await createSession(request, env, user) });
      }

      if (path === "/auth/me" && request.method === "GET") {
        const user = await currentUser(request, env);
        return user ? json({ success: true, user: {
          id: user.id, email: user.email || "", name: user.display_name,
          phone: user.phone_number || ""
        }}) : json({ success: false, error: "Unauthorized" }, 401);
      }
      if (path === "/auth/logout" && request.method === "POST") {
        const token = (request.headers.get("Authorization") || "").replace(/^Bearer\\s+/i, "");
        if (token) await env.USERS_DB.prepare(
          "UPDATE sessions SET revoked_at=? WHERE id_hash=?"
        ).bind(String(Date.now()), await digest(token)).run();
        return json({ success: true });
      }
      return json({ success: false, error: "Not found" }, 404);
    } catch (error) {
      return json({ success: false, error: "Authentication service error" }, 500);
    }
  }
};
