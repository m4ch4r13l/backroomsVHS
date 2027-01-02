import type { Env, SessionPayload } from "./types";

// --- HMAC-SHA256 JWT minimal ---

export const encoder = new TextEncoder();
export const decoder = new TextDecoder();

export function base64UrlEncode(bytes: Uint8Array): string {
  let s = "";
  for (const b of bytes) s += String.fromCharCode(b);
  return btoa(s).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
}

export function base64UrlDecode(input: string): Uint8Array {
  const pad = input.length % 4 === 0 ? "" : "=".repeat(4 - (input.length % 4));
  const raw = atob(input.replace(/-/g, "+").replace(/_/g, "/") + pad);
  const bytes = new Uint8Array(raw.length);
  for (let i = 0; i < raw.length; i++) bytes[i] = raw.charCodeAt(i);
  return bytes;
}

export async function importHmacKey(secret: string): Promise<CryptoKey> {
  return crypto.subtle.importKey(
    "raw",
    encoder.encode(secret),
    { name: "HMAC", hash: "SHA-256" },
    false,
    ["sign", "verify"]
  );
}

export async function signSessionToken(
  payload: Omit<SessionPayload, "iat" | "exp">,
  secret: string
): Promise<string> {
  const now = Math.floor(Date.now() / 1000);
  const full: SessionPayload = { ...payload, iat: now, exp: now + 60 * 60 * 24 * 30 };
  const header = base64UrlEncode(encoder.encode(JSON.stringify({ alg: "HS256", typ: "JWT" })));
  const body = base64UrlEncode(encoder.encode(JSON.stringify(full)));
  const key = await importHmacKey(secret);
  const sig = await crypto.subtle.sign("HMAC", key, encoder.encode(`${header}.${body}`));
  return `${header}.${body}.${base64UrlEncode(new Uint8Array(sig))}`;
}

export async function verifySessionToken(
  token: string,
  secret: string
): Promise<SessionPayload | null> {
  const parts = token.split(".");
  if (parts.length !== 3) return null;
  const key = await importHmacKey(secret);
  const valid = await crypto.subtle.verify(
    "HMAC",
    key,
    base64UrlDecode(parts[2]),
    encoder.encode(`${parts[0]}.${parts[1]}`)
  );
  if (!valid) return null;
  try {
    const payload = JSON.parse(decoder.decode(base64UrlDecode(parts[1]))) as SessionPayload;
    if (payload.exp < Math.floor(Date.now() / 1000)) return null;
    return payload;
  } catch {
    return null;
  }
}

export async function requireAuth(request: Request, env: Env): Promise<SessionPayload | null> {
  const header = request.headers.get("Authorization") ?? "";
  if (!header.startsWith("Bearer ")) return null;
  const token = header.slice(7).trim();
  if (!token || !env.JWT_SECRET) return null;
  return verifySessionToken(token, env.JWT_SECRET);
}

// --- Verificación de Google ID Token ---

export async function verifyGoogleIdToken(
  idToken: string,
  expectedClientIdRaw: string
): Promise<{ profile?: { sub: string; name: string; email?: string }; error?: string }> {
  const expectedClientId = (expectedClientIdRaw ?? "").trim();
  if (!idToken) return { error: "Falta idToken de Google" };
  if (!expectedClientId) return { error: "GOOGLE_WEB_CLIENT_ID no está configurado en el servidor" };
  const resp = await fetch(
    `https://oauth2.googleapis.com/tokeninfo?id_token=${encodeURIComponent(idToken)}`
  );
  if (!resp.ok) return { error: "Google rechazó el token (expirado o inválido)" };
  const data = (await resp.json()) as Record<string, unknown>;
  const aud = String(data.aud ?? "").trim();
  if (aud !== expectedClientId) {
    return {
      error: "GOOGLE_WEB_CLIENT_ID no coincide con la configuración del servidor",
    };
  }
  const emailVerified = data.email_verified === true || String(data.email_verified) === "true";
  if (!emailVerified) return { error: "El correo de Google no está verificado" };
  const sub = String(data.sub ?? "");
  if (!sub) return { error: "El token de Google no incluye identificador de usuario" };
  const email = typeof data.email === "string" ? data.email : undefined;
  const rawName = String(data.name || data.given_name || email?.split("@")[0] || "Explorador");
  return { profile: { sub, name: rawName.slice(0, 32), email } };
}

