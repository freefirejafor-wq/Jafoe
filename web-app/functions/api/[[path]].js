// Cloudflare Pages Function: MovieBox H5 API proxy with mirror failover & token bootstrap.
// Route: /api/<upstream-path>?<query>

const HOSTS = [
  "https://movieboxhd.net",
  "https://moviebox01.com",
  "https://themoviebox.xyz",
  "https://h5-api.aoneroom.com",
];

const UA =
  "Mozilla/5.0 (iPhone; CPU iPhone OS 17_6 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.6 Mobile/15E148 Safari/604.1";

let cachedBearer = "";
let cachedBearerAt = 0;

// Compact pure-JS MD5 for MovieBox X-Client-Token
function md5hex(str) {
  const bytes = new TextEncoder().encode(str);
  const len = bytes.length;
  const words = new Int32Array((((len + 8) >>> 6) + 1) * 16);
  for (let i = 0; i < len; i++) {
    words[i >>> 2] |= bytes[i] << ((i % 4) * 8);
  }
  words[len >>> 2] |= 0x80 << ((len % 4) * 8);
  words[words.length - 2] = len * 8;

  const s = [
    7, 12, 17, 22, 5, 9, 14, 20, 4, 11, 16, 23, 6, 10, 15, 21,
  ];
  const k = new Int32Array(64);
  for (let i = 0; i < 64; i++) {
    k[i] = Math.floor(Math.abs(Math.sin(i + 1)) * 0x100000000) | 0;
  }

  let a0 = 0x67452301 | 0;
  let b0 = 0xefcdab89 | 0;
  let c0 = 0x98badcfe | 0;
  let d0 = 0x10325476 | 0;

  for (let i = 0; i < words.length; i += 16) {
    let a = a0, b = b0, c = c0, d = d0;
    for (let j = 0; j < 64; j++) {
      let f, g;
      if (j < 16) {
        f = (b & c) | (~b & d);
        g = j;
      } else if (j < 32) {
        f = (d & b) | (~d & c);
        g = (5 * j + 1) % 16;
      } else if (j < 48) {
        f = b ^ c ^ d;
        g = (3 * j + 5) % 16;
      } else {
        f = c ^ (b | ~d);
        g = (7 * j) % 16;
      }
      const shift = s[((j >>> 4) << 2) + (j & 3)];
      const sum = (a + f + k[j] + words[i + g]) | 0;
      a = d;
      d = c;
      c = b;
      b = (b + ((sum << shift) | (sum >>> (32 - shift)))) | 0;
    }
    a0 = (a0 + a) | 0;
    b0 = (b0 + b) | 0;
    c0 = (c0 + c) | 0;
    d0 = (d0 + d) | 0;
  }

  return [a0, b0, c0, d0]
    .map((n) => {
      let hex = "";
      for (let b = 0; b < 4; b++) {
        hex += ((n >>> (b * 8)) & 0xff).toString(16).padStart(2, "0");
      }
      return hex;
    })
    .join("");
}

function makeClientToken() {
  const ts = String(Date.now());
  const rev = ts.split("").reverse().join("");
  return `${ts},${md5hex(rev)}`;
}

async function ensureBearer(host) {
  if (cachedBearer && Date.now() - cachedBearerAt < 10 * 60 * 1000) {
    return cachedBearer;
  }
  try {
    const res = await fetch(`${host}/wefeed-h5api-bff/subject/everyone-search`, {
      headers: {
        "User-Agent": UA,
        Accept: "application/json",
        Origin: host,
        Referer: `${host}/`,
        "X-Client-Info": '{"timezone":"Asia/Dhaka"}',
        "X-Vip-Restrict": "0",
        "X-Client-Token": makeClientToken(),
      },
    });
    const xUser = res.headers.get("x-user");
    if (xUser) {
      const parsed = JSON.parse(xUser);
      if (parsed && parsed.token) {
        cachedBearer = parsed.token;
        cachedBearerAt = Date.now();
        return cachedBearer;
      }
    }
    const sc = res.headers.get("set-cookie") || "";
    const m = sc.match(/(?:^|;\s*)token=([^;]+)/);
    if (m && m[1]) {
      cachedBearer = m[1];
      cachedBearerAt = Date.now();
      return cachedBearer;
    }
  } catch {
    // non-fatal
  }
  return "";
}

function corsHeaders() {
  return {
    "Access-Control-Allow-Origin": "*",
    "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
    "Access-Control-Allow-Headers": "Content-Type",
    "Content-Type": "application/json; charset=utf-8",
  };
}

export async function onRequest(context) {
  const { request, params } = context;
  if (request.method === "OPTIONS") {
    return new Response(null, { status: 204, headers: corsHeaders() });
  }

  const parts = Array.isArray(params.path) ? params.path : [params.path || ""];
  const upstreamPath = "/" + parts.join("/");
  if (!upstreamPath.startsWith("/wefeed-h5api-bff/")) {
    return new Response(JSON.stringify({ code: 403, message: "Path not allowed" }), {
      status: 403,
      headers: corsHeaders(),
    });
  }

  const reqUrl = new URL(request.url);
  const queryStr = reqUrl.search || "";
  const bodyText = request.method === "POST" ? await request.text() : null;
  const needsBearer =
    request.method === "POST" ||
    upstreamPath.includes("/subject/play") ||
    upstreamPath.includes("/subject/download");

  let lastStatus = 502;
  let lastBody = JSON.stringify({ code: 502, message: "Upstream unavailable" });

  for (const host of HOSTS) {
    try {
      const headers = {
        "User-Agent": UA,
        Accept: "application/json",
        Origin: host,
        Referer: `${host}/`,
        "X-Client-Info": '{"timezone":"Asia/Dhaka"}',
        "X-Vip-Restrict": "0",
        "X-Request-Lang": "en",
      };
      if (request.method === "POST") {
        headers["Content-Type"] = "application/json";
      }
      if (upstreamPath.includes("/subject/play") || upstreamPath.includes("/subject/download")) {
        const sid = reqUrl.searchParams.get("subjectId") || "";
        const dp = reqUrl.searchParams.get("detailPath") || "movie";
        headers["Referer"] = `${host}/movies/${dp}?id=${sid}`;
        headers["x-fetc-url"] = "h5sec";
        headers["x-fetch-thief"] = "everyday";
      }

      if (needsBearer) {
        const tok = await ensureBearer(host);
        if (tok) {
          headers["Authorization"] = `Bearer ${tok}`;
        } else {
          headers["X-Client-Token"] = makeClientToken();
        }
      } else {
        headers["X-Client-Token"] = makeClientToken();
      }

      const res = await fetch(`${host}${upstreamPath}${queryStr}`, {
        method: request.method,
        headers,
        body: bodyText,
      });

      const text = await res.text();
      if (res.ok && text && text.includes('"data"')) {
        return new Response(text, {
          status: 200,
          headers: {
            ...corsHeaders(),
            "Cache-Control": request.method === "GET" && !upstreamPath.includes("/play")
              ? "public, max-age=120"
              : "no-store",
          },
        });
      }
      lastStatus = res.status;
      lastBody = text || lastBody;
      if (res.status === 401 || res.status === 400) {
        cachedBearer = "";
      }
    } catch {
      // try next mirror
    }
  }

  return new Response(lastBody, { status: lastStatus, headers: corsHeaders() });
}
