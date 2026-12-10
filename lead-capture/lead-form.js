(() => {
  "use strict";
  // Set this once after deploying the shared Cloudflare Worker.
  const ENDPOINT = ""; // Set once to https://YOUR-WORKER.workers.dev/api/lead after deployment.

  const toEnglishDigits = (value) => String(value || "")
    .replace(/[۰-۹]/g, d => String("۰۱۲۳۴۵۶۷۸۹".indexOf(d)))
    .replace(/[٠-٩]/g, d => String("٠١٢٣٤٥٦٧٨٩".indexOf(d)));

  const clean = (value, max = 1000) => String(value || "").trim().slice(0, max);

  document.querySelectorAll("form[data-lead-form]").forEach((form) => {
    if (form.dataset.leadBound === "true") return;
    form.dataset.leadBound = "true";

    const status = form.querySelector("[data-lead-status]") || form.querySelector("#leadStatus");
    const submitButton = form.querySelector('button[type="submit"]');

    const showStatus = (message, success = false) => {
      if (!status) return;
      status.textContent = message;
      status.classList.add("show");
      status.style.color = success ? "#16803c" : "#b42318";
    };

    form.addEventListener("submit", async (event) => {
      event.preventDefault();

      if (!ENDPOINT || !/^https:\/\/[^/]+\/api\/lead$/i.test(ENDPOINT)) {
        showStatus("فرم هنوز به سرویس دریافت درخواست متصل نشده است. لطفاً از راه ارتباطی جایگزین سایت استفاده کنید.");
        return;
      }

      const get = (name) => form.elements.namedItem(name)?.value ?? "";
      const name = clean(get("name"), 80);
      const phone = toEnglishDigits(get("phone")).replace(/[\s()-]/g, "");
      const business = clean(get("business"), 120);
      const projectType = clean(get("type"), 120);
      const details = clean(get("details"), 1200);
      const honeypot = clean(get("website"), 200);

      if (!name) {
        showStatus("لطفاً نام خود را وارد کنید.");
        return;
      }

      const phoneDigits = phone.replace(/\D/g, "");
      if (!/^\+?[0-9]{8,15}$/.test(phone) || phoneDigits.length < 8 || phoneDigits.length > 15) {
        showStatus("شماره موبایل را با کد کشور یا به شکل ۰۹۱۲... وارد کنید.");
        return;
      }

      if (!projectType) {
        showStatus("لطفاً نوع پروژه را انتخاب کنید.");
        return;
      }

      const pageUrl = new URL(window.location.href);
      const campaign = {};
      ["utm_source", "utm_medium", "utm_campaign", "utm_content", "utm_term"].forEach((key) => {
        const value = clean(pageUrl.searchParams.get(key), 160);
        if (value) campaign[key] = value;
      });

      const payload = {
        name,
        phone,
        business,
        project_type: projectType,
        details,
        website: honeypot,
        source_id: clean(form.dataset.leadSource, 80),
        source_name: clean(form.dataset.leadName, 120),
        landing_url: clean(pageUrl.origin + pageUrl.pathname, 500),
        page_title: clean(document.title, 180),
        referrer: clean(document.referrer, 500),
        campaign
      };

      if (!payload.source_id || !payload.source_name) {
        showStatus("شناسهٔ این صفحه تنظیم نشده است. لطفاً با پشتیبانی تماس بگیرید.");
        return;
      }

      if (submitButton) {
        submitButton.disabled = true;
        submitButton.dataset.originalText ||= submitButton.textContent;
        submitButton.textContent = "در حال ارسال...";
      }
      showStatus("در حال ارسال درخواست...");

      const controller = new AbortController();
      const timeout = setTimeout(() => controller.abort(), 15000);

      try {
        const response = await fetch(ENDPOINT, {
          method: "POST",
          mode: "cors",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify(payload),
          signal: controller.signal
        });

        let result = {};
        try { result = await response.json(); } catch (_) {}

        if (!response.ok || result.ok !== true) {
          throw new Error(result.error || "ارسال درخواست ناموفق بود.");
        }

        form.reset();
        showStatus("درخواست شما با موفقیت ثبت شد. برای پیگیری با شما تماس می‌گیریم.", true);
      } catch (error) {
        const message = error.name === "AbortError"
          ? "پاسخ سرور دیر رسید. اتصال اینترنت را بررسی و دوباره تلاش کنید."
          : "ارسال درخواست انجام نشد. اطلاعات شما پاک نشده؛ دوباره تلاش کنید.";
        showStatus(message);
      } finally {
        clearTimeout(timeout);
        if (submitButton) {
          submitButton.disabled = false;
          submitButton.textContent = submitButton.dataset.originalText || "ارسال درخواست";
        }
      }
    });
  });
})();