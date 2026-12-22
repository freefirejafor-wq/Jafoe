# CineNova Web PWA (iPhone, iPad, Mac & Desktop)

এই `web/` ফোল্ডারে CineNova-র সম্পূর্ণ ইনস্টলযোগ্য **Web / PWA** ভার্সন দেওয়া আছে—iPhone, iPad, Mac ও যেকোনো ব্রাউজারে App Store বা AltStore ছাড়াই চলে।

## কোথায় হোস্ট করবে? (১০০% ফ্রি)

সবচেয়ে সেরা ও ফ্রি অপশন হলো **Cloudflare Workers + Cloudflare Pages** (ক্রেডিট কার্ড ছাড়াই ফ্রি টিয়ার):

### ধাপ ১: ব্যাকএন্ড Worker ডিপ্লয় করো (CORS ও স্ট্রিম প্রক্সি)
ব্রাউজার সরাসরি MovieBox API কল করতে দেয় না, তাই আগে `web/worker` ডিপ্লয় করতে হবে:

```bash
cd web/worker
npx wrangler login
npx wrangler deploy
```

ডিপ্লয় শেষে তুমি এরকম একটা লিংক পাবে:
`https://cinenova-web-proxy.<তোমার-নাম>.workers.dev`

### ধাপ ২: Worker লিংক বসাও
`web/config.js` ফাইলে লিংকটা বসাও:

```js
window.CINENOVA_CONFIG = {
  apiBase: "https://cinenova-web-proxy.<তোমার-নাম>.workers.dev",
};
```

*(চাইলে ফাইল এডিট না করেও অ্যাপ খুলে **Me → Settings → Cloudflare Worker API URL** থেকে বসিয়ে **Save & Test** চাপতে পারো।)*

### ধাপ ৩: Web PWA হোস্ট করো (Cloudflare Pages)
1. [Cloudflare Dashboard](https://dash.cloudflare.com) → **Workers & Pages** → **Create** → **Pages** → **Connect to Git**।
2. তোমার GitHub রিপো (`adriyanmimu-tech/Jafoe`) সিলেক্ট করো।
3. Build settings:
   - **Framework preset:** `None`
   - **Build command:** *(ফাঁকা রাখো)*
   - **Build output directory:** `web`
4. **Save and Deploy** চাপো — ফ্রি `https://...pages.dev` লিংক পেয়ে যাবে!

*(বিকল্প: চাইলে **GitHub Pages** বা **Vercel** বা **Netlify**-এও শুধু `web/` ফোল্ডার আপলোড করে হোস্ট করা যাবে, শুধু Worker URL টা `config.js`-এ বসিয়ে রাখবে।)*

## iPhone ও Mac-এ অ্যাপের মতো ইনস্টল করার নিয়ম
- **iPhone / iPad (Safari):** লিংকটা খুলে **Share** → **Add to Home Screen**।
- **Mac (Safari):** লিংকটা খুলে মেনু বার থেকে **File** → **Add to Dock…**।
