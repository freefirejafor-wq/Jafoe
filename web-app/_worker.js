const CHROME_UA =
  "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

function srtToVtt(raw) {
  const clean = String(raw || "").replace(/^\uFEFF/, "").replace(/\r\n?/g, "\n");
  if (clean.trimStart().startsWith("WEBVTT")) return clean;
  return (
    "WEBVTT\n\n" +
    clean.replace(/(\d{2}:\d{2}:\d{2}),(\d{3})\s*-->\s*(\d{2}:\d{2}:\d{2}),(\d{3})/g, "$1.$2 --> $3.$4")
  );
}

function corsHeaders(extra = {}) {
  return Object.assign(
    {
      "Access-Control-Allow-Origin": "*",
      "Access-Control-Allow-Methods": "GET, HEAD, OPTIONS",
      "Access-Control-Allow-Headers": "Range, Content-Type",
      "Access-Control-Expose-Headers": "Content-Length, Content-Range, Accept-Ranges, Content-Type",
    },
    extra
  );
}

export default {
  async fetch(request, env) {
    const reqUrl = new URL(request.url);

    if (reqUrl.pathname === "/api/stream") {
      if (request.method === "OPTIONS") {
        return new Response(null, { status: 204, headers: corsHeaders() });
      }
      const targetUrl = (reqUrl.searchParams.get("url") || "").trim();
      const mode = (reqUrl.searchParams.get("mode") || "video").toLowerCase();
      const dlName = (reqUrl.searchParams.get("dl") || "").trim();
      if (!targetUrl.startsWith("http")) {
        return new Response("Missing url", { status: 400, headers: corsHeaders() });
      }

      let hostLower = "";
      try {
        hostLower = new URL(targetUrl).hostname.toLowerCase();
      } catch {
        return new Response("Invalid url", { status: 400, headers: corsHeaders() });
      }

      const defaultRef = hostLower.startsWith("sbcdn")
        ? "https://sportslive.wine/"
        : "https://movieboxhd.net/";
      const ref = (reqUrl.searchParams.get("ref") || defaultRef).trim();

      const buildHeaders = (referer, includeRange = true) => {
        const h = new Headers();
        h.set("User-Agent", CHROME_UA);
        h.set("Accept", "*/*");
        h.set("Accept-Language", "en-US,en;q=0.9");
        h.set("Referer", referer);
        h.set("Sec-Fetch-Dest", "video");
        h.set("Sec-Fetch-Mode", "no-cors");
        h.set("Sec-Fetch-Site", "cross-site");
        if (includeRange) {
          h.set("Range", request.headers.get("range") || "bytes=0-");
        }
        return h;
      };

      try {
        if (mode === "sub") {
          const up = await fetch(targetUrl, { headers: buildHeaders(ref, false), redirect: "follow" });
          const text = await up.text();
          return new Response(srtToVtt(text), {
            status: 200,
            headers: corsHeaders({
              "Content-Type": "text/vtt; charset=utf-8",
              "Cache-Control": "public, max-age=3600",
            }),
          });
        }

        const refs = [ref, "https://moviebox01.com/", "https://themoviebox.xyz/", "https://123movienow.cc/"];
        let up = null;
        for (const r of refs) {
          up = await fetch(targetUrl, { headers: buildHeaders(r, true), redirect: "follow" });
          if (up.status === 200 || up.status === 206) break;
          if (up.status !== 403 && up.status !== 426 && up.status !== 429) break;
        }

        const outHeaders = corsHeaders({
          "Content-Type": up.headers.get("content-type") || "video/mp4",
          "Accept-Ranges": "bytes",
        });
        const cl = up.headers.get("content-length");
        const cr = up.headers.get("content-range");
        if (cl) outHeaders["Content-Length"] = cl;
        if (cr) outHeaders["Content-Range"] = cr;
        if (dlName) {
          outHeaders["Content-Disposition"] = `attachment; filename="${dlName.replace(/[^A-Za-z0-9._ -]/g, "")}"`;
        }
        return new Response(up.body, { status: up.status, headers: outHeaders });
      } catch (err) {
        return new Response(`Edge stream error: ${err.message || err}`, {
          status: 502,
          headers: corsHeaders(),
        });
      }
    }

    return env.ASSETS.fetch(request);
  },
};
