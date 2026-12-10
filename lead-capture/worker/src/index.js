const JSON_HEADERS = {
  "Content-Type": "application/json; charset=utf-8",
  "Cache-Control": "no-store"
};

function reply(data, status, origin = null, allowed = false) {
  const headers = new Headers(JSON_HEADERS);
  if (allowed && origin) {
    headers.set("Access-Control-Allow-Origin", origin);
    headers.set("Access-Control-Allow-Methods", "POST, OPTIONS");
    headers.set("Access-Control-Allow-Headers", "Content-Type");
    headers.set("Access-Control-Max-Age", "86400");
    headers.set("Vary", "Origin");
  }
  return new Response(data === null ? null : JSON.stringify(data), { status, headers });
}

function normalizeDigits(value) {
  return String(value || "")
    .replace(/[۰-۹]/g, d => String("۰۱۲۳۴۵۶۷۸۹".indexOf(d)))
    .replace(/[٠-٩]/g, d => String("٠١٢٣٤٥٦٧٨٩".indexOf(d)));
}

function text(value, maxLength) {
  return String(value ?? "").trim().replace(/[\u0000-\u001F\u007F]/g, " ").slice(0, maxLength);
}

function getAllowedOrigins(env) {
  return String(env.ALLOWED_ORIGINS || "")
    .split(",")
    .map(value => value.trim().replace(/\/+$/, ""))
    .filter(Boolean);
}

function formatCampaign(campaign) {
  if (!campaign || typeof campaign !== "object" || Array.isArray(campaign)) return "";
  const labels = {
    utm_source: "منبع کمپین",
    utm_medium: "نوع کمپین",
    utm_campaign: "نام کمپین",
    utm_content: "محتوای تبلیغ",
    utm_term: "کلیدواژه"
  };
  return Object.entries(labels)
    .filter(([key]) => campaign[key])
    .map(([key, label]) => label + ": " + text(campaign[key], 160))
    .join("\n");
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (url.pathname === "/health" && request.method === "GET") {
      return reply({ ok: true, service: "chaboksaz-lead-capture" }, 200);
    }

    if (url.pathname !== "/api/lead") {
      return reply({ ok: false, error: "Not found" }, 404);
    }

    const origin = (request.headers.get("Origin") || "").replace(/\/+$/, "");
    const allowed = getAllowedOrigins(env).includes(origin);
    if (!allowed) {
      return reply({ ok: false, error: "Origin is not allowed" }, 403);
    }

    if (request.method === "OPTIONS") {
      return reply(null, 204, origin, true);
    }
    if (request.method !== "POST") {
      return reply({ ok: false, error: "Method not allowed" }, 405, origin, true);
    }
    if (!request.headers.get("Content-Type")?.toLowerCase().includes("application/json")) {
      return reply({ ok: false, error: "Content-Type must be application/json" }, 415, origin, true);
    }

    const contentLength = Number(request.headers.get("Content-Length") || 0);
    if (contentLength > 12000) {
      return reply({ ok: false, error: "Request is too large" }, 413, origin, true);
    }

    let data;
    try {
      const raw = await request.text();
      if (raw.length > 12000) {
        return reply({ ok: false, error: "Request is too large" }, 413, origin, true);
      }
      data = JSON.parse(raw);
    } catch {
      return reply({ ok: false, error: "Invalid JSON" }, 400, origin, true);
    }

    // Honeypot: silently accept automated submissions without notifying Telegram.
    if (text(data.website, 200)) {
      return reply({ ok: true }, 200, origin, true);
    }

    const name = text(data.name, 80);
    const phone = normalizeDigits(data.phone).replace(/[\s()-]/g, "");
    const phoneDigits = phone.replace(/\D/g, "");
    const business = text(data.business, 120);
    const projectType = text(data.project_type, 120);
    const details = text(data.details, 1200);
    const sourceId = text(data.source_id, 80);
    const sourceName = text(data.source_name, 120);
    const landingUrl = text(data.landing_url, 500);
    const pageTitle = text(data.page_title, 180);
    const referrer = text(data.referrer, 500);

    if (!name || !projectType || !sourceId || !sourceName || !/^[a-z0-9][a-z0-9_-]{1,79}$/i.test(sourceId)) {
      return reply({ ok: false, error: "Required fields are missing" }, 400, origin, true);
    }
    if (!/^\+?[0-9]{8,15}$/.test(phone) || phoneDigits.length < 8 || phoneDigits.length > 15) {
      return reply({ ok: false, error: "Invalid phone number" }, 400, origin, true);
    }
    if (!/^https?:\/\//i.test(landingUrl)) {
      return reply({ ok: false, error: "Invalid landing page URL" }, 400, origin, true);
    }
    if (!env.TELEGRAM_BOT_TOKEN || !env.TELEGRAM_CHAT_ID) {
      return reply({ ok: false, error: "Service is not configured" }, 503, origin, true);
    }

    const lines = [
      "🔔 درخواست جدید چابک‌ساز",
      "",
      "نام: " + name,
      "موبایل: " + phone,
      "کسب‌وکار: " + (business || "ثبت نشده"),
      "نوع پروژه: " + projectType,
      "",
      "منبع ورود: " + sourceName,
      "شناسه صفحه: " + sourceId,
      "آدرس صفحه: " + landingUrl,
      pageTitle ? "عنوان صفحه: " + pageTitle : "",
      referrer ? "صفحه ارجاع‌دهنده: " + referrer : "",
      formatCampaign(data.campaign),
      "",
      "توضیحات: " + (details || "ارائه نشده"),
      "",
      "زمان ثبت (UTC): " + new Date().toISOString()
    ].filter(Boolean);

    const message = lines.join("\n").slice(0, 3900);

    try {
      const telegramResponse = await fetch(
        "https://api.telegram.org/bot" + env.TELEGRAM_BOT_TOKEN + "/sendMessage",
        {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({
            chat_id: env.TELEGRAM_CHAT_ID,
            text: message,
            disable_web_page_preview: true
          })
        }
      );

      const telegramResult = await telegramResponse.json().catch(() => ({}));
      if (!telegramResponse.ok || telegramResult.ok !== true) {
        return reply({ ok: false, error: "Telegram delivery failed" }, 502, origin, true);
      }
      return reply({ ok: true }, 200, origin, true);
    } catch {
      return reply({ ok: false, error: "Telegram is temporarily unavailable" }, 502, origin, true);
    }
  }
};