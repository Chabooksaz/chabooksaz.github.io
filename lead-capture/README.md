# دریافت درخواست مشتری چابک‌ساز

این پوشه راهکار مشترک دریافت فرم برای همه لندینگ‌پیج‌های چابک‌ساز است.

- `lead-form.js`: اسکریپت مشترک فرم؛ در همه صفحات قابل استفاده است.
- `worker/src/index.js`: کد Cloudflare Worker که درخواست را دریافت و به تلگرام ارسال می‌کند.
- `worker/wrangler.toml`: تنظیمات Worker برای استقرار با Wrangler.

## معماری

مرورگر مشتری ← `lead-form.js` ← Cloudflare Worker ← Telegram Bot

هیچ توکن یا رمز محرمانه‌ای وارد HTML یا JavaScript مرورگر نمی‌شود. اطلاعات در دیتابیس ذخیره نمی‌شود؛ مقصد فعلی فقط گفت‌وگوی تلگرام است.

## اتصال یک لندینگ‌پیج جدید

در فرم HTML این ویژگی‌ها را قرار دهید:

```html
<form
  data-lead-form
  data-lead-source="campaign-summer-2027"
  data-lead-name="کمپین تابستان ۱۴۰۶"
>
  <input name="name" required>
  <input name="phone" type="tel" required>
  <input name="business">
  <select name="type" required>...</select>
  <textarea name="details"></textarea>
  <input name="website" tabindex="-1" autocomplete="off" aria-hidden="true">
  <button type="submit">ارسال درخواست</button>
  <div id="leadStatus" class="generated" role="status" aria-live="polite"></div>
</form>
<script src="https://chabooksaz.github.io/lead-capture/lead-form.js"></script>
```

برای هر صفحه، `data-lead-source` را یکتا بگذارید. این شناسه به همراه نام صفحه، URL، عنوان صفحه، referrer و پارامترهای UTM به تلگرام می‌رود. نمونه شناسه‌ها:
- `showcase-01-editorial`
- `showcase-06-blueprint`
- `campaign-wholesale-winter`

تمام صفحات از یک Worker و یک ربات استفاده می‌کنند. برای صفحه تازه فقط شناسه و نام منبع را تغییر دهید. اگر صفحه روی دامنه دیگری میزبانی می‌شود، همین اسکریپت مشترک را با نشانی کامل GitHub Pages بارگذاری کنید و مبدأ دامنه تازه را نیز به ALLOWED_ORIGINS اضافه کنید.

شناسه‌های تنظیم‌شده برای ۱۰ طرح فعلی:

| طرح | شناسه منبع |
|---|---|
| ۰۱ — Editorial | `showcase-01-editorial` |
| ۰۲ — Neon | `showcase-02-neon` |
| ۰۳ — Brutalist | `showcase-03-brutalist` |
| ۰۴ — Atelier | `showcase-04-atelier` |
| ۰۵ — Bento | `showcase-05-bento` |
| ۰۶ — Blueprint | `showcase-06-blueprint` |
| ۰۷ — Playful | `showcase-07-playful` |
| ۰۸ — Terminal | `showcase-08-terminal` |
| ۰۹ — Organic | `showcase-09-organic` |
| ۱۰ — Commerce | `showcase-10-commerce` |

## استقرار Worker از داشبورد Cloudflare

این کار یک بار انجام می‌شود:

1. در Cloudflare وارد **Workers & Pages** شوید و یک Worker جدید بسازید.
2. نام آن را `chaboksaz-lead-capture` بگذارید.
3. از بخش **Edit code** محتوای فایل `worker/src/index.js` را جایگزین کد پیش‌فرض کنید و Deploy بزنید.
4. در **Settings → Variables and Secrets** این متغیرها را تنظیم کنید:
   - متغیر متنی `ALLOWED_ORIGINS`: مبدأهای دقیق سایت، با کاما جداشده. مبدأ اولیه این پروژه `https://chabooksaz.github.io` است. فقط دامنه‌هایی را اضافه کنید که واقعاً لندینگ‌پیج روی آن‌ها میزبانی می‌شود.
   - Secret با نام `TELEGRAM_BOT_TOKEN`: توکن ربات.
   - Secret با نام `TELEGRAM_CHAT_ID`: شناسه گفت‌وگوی شخصی یا گروهی مقصد.
5. پس از Deploy، نشانی Worker شبیه `https://chaboksaz-lead-capture.<account-subdomain>.workers.dev` خواهد بود.

## ساخت ربات و پیدا کردن Chat ID

1. در تلگرام به `@BotFather` پیام دهید و با دستور `/newbot` ربات بسازید.
2. ربات را باز کنید و دکمه Start را بزنید یا دستور `/start` بفرستید.
3. برای به‌دست‌آوردن شناسه مقصد، پس از شروع گفت‌وگو این نشانی را در مرورگر باز کنید (به‌جای TOKEN توکن خودتان را قرار دهید):
   `https://api.telegram.org/botTOKEN/getUpdates`
4. مقدار `message.chat.id` را پیدا کنید. اگر ربات را به گروه اضافه کرده‌اید، در همان گروه یک پیام بفرستید و شناسه چت گروه را بردارید.
5. توکن را فقط در Cloudflare به‌صورت Secret وارد کنید؛ آن را در مخزن، پیام عمومی، یا کد صفحه قرار ندهید.

## اتصال Worker به فرم‌ها

در فایل مشترک `lead-form.js` مقدار خالی `ENDPOINT` در ابتدای فایل را فقط یک بار با نشانی واقعی Worker جایگزین کنید:

```js
const ENDPOINT = "https://chaboksaz-lead-capture.<account-subdomain>.workers.dev/api/lead";
```

همه ۱۰ طرح فعلی و هر صفحه بعدی که این اسکریپت مشترک را بارگذاری کند، به‌صورت خودکار از همین نشانی استفاده می‌کند.

پس از ثبت این یک تغییر، تمام فرم‌هایی که `lead-form.js` را بارگذاری می‌کنند فعال می‌شوند.

## تست

1. در مرورگر نشانی `https://WORKER-URL/health` را باز کنید؛ باید `{"ok":true,...}` برگردد.
2. یکی از لندینگ‌پیج‌ها را باز کنید و یک شماره آزمایشی ثبت کنید.
3. پیام تلگرام باید شناسه و نام صفحه، نشانی صفحه و اطلاعات فرم را نشان دهد.
4. فرم فقط پس از پاسخ موفق تلگرام پیام موفقیت نشان می‌دهد.

## محدودیت‌ها و امنیت

- این نسخه عمداً دیتابیس، سرویس فرم ثالث، پکیج npm و VPS ندارد.
- اگر تلگرام در دسترس نباشد، Worker خطا برمی‌گرداند و فرم موفقیت کاذب نشان نمی‌دهد؛ داده نیز در سرور ذخیره نمی‌شود.
- محدودسازی مبدأ و فیلد مخفی ضدربات جلوی استفاده عادی از فرم را می‌گیرند، اما جایگزین محدودکننده نرخ و Turnstile نیستند؛ در صورت دریافت اسپم باید آن‌ها را اضافه کرد.
- فقط اطلاعات لازم برای پیگیری را جمع‌آوری کنید و به کاربر بگویید شماره برای تماس درباره درخواست استفاده می‌شود.
- زمان ثبت در پیام به UTC است.
