# CineNova Admin (Standalone Command Center App)

Private Android Admin APK (`com.aistudio.cinenova.admin`) that controls **CineNova** remotely using **GitHub (`adriyanmimu-tech/CineNova-Releases`)** and **Firebase (`cine-nova-14434`)**.

## Features Included
- **Movie Poster Grid & Instant Push**: Browse live CineNova posters (Trending, Movies, Series, Anime, K-Drama, Bangla, 18+), search titles, tap any poster to preview and send a rich MovieBox-style poster notification directly to users' phones (or pin to Hero / Featured Shelf / copy FCM payload).
- **Test-First Update Approval Gate**: Detects new GitHub Releases before rolling out to users. Download & test Mobile/TV APKs directly on your phone, then tap **1-Click Rollout to All Users** (Mobile / TV / Both + Force Update).
- **Full App Layout & Category Control**: Reorder and toggle **Top Category Tabs** (Trending, Movies, Series, Anime, Dramas, **18+**, Natok, Bangla, Sports, Upcoming), **18+ Master Switch + PIN Lock toggle**, and **Home Screen Shelves** (including Continue Watching).
- **GitHub + Firebase Combined Overview**: Live APK download counts (Mobile vs TV + per-version chart), **Firebase Online Users / Active Today / Installs / Stream Plays / Country Breakdown** (reads real Firestore REST `analytics/live_summary` or custom HTTPS telemetry JSON — zero fake numbers), plus direct Firebase Console shortcuts.
- **Tools**: Auto-Push Scheduler, In-App Notices, Maintenance Mode, Live Server Health Ping, FCM Payload Builder, Raw JSON Editor & Backup, Commit History, Official Download Page (`index.html`) links.

## Separate Repository Setup (`adriyanmimu-tech/CineNova-Admin`)
1. Create a new **private** GitHub repository named `CineNova-Admin` under `adriyanmimu-tech`.
2. Push the contents of this `admin-app/` folder to the root of `CineNova-Admin` (`main` branch).
3. GitHub Actions (`.github/workflows/build-admin-apk.yml`) automatically builds `CineNova-Admin-release.apk` and uploads it under **Actions → Artifacts**.
4. *(Optional)* Add `KEYSTORE_BASE64`, `STORE_PASSWORD`, and `KEY_PASSWORD` to GitHub Secrets to keep the same signing key across Admin updates.

## Live Firebase Country / Online Telemetry Schema
To display real-time online counts and country breakdowns inside Overview, populate document `analytics/live_summary` in Firestore (or serve the same JSON from a HTTPS endpoint in **Tools → Firebase Live Telemetry Setup**):

```json
{
  "onlineNow": 124,
  "activeToday": 890,
  "totalInstalls": 4520,
  "totalDownloadsStarted": 3100,
  "totalStreamPlays": 9420,
  "updatedAt": "2026-12-23T15:30:00Z",
  "countries": {
    "BD": 3100,
    "IN": 620,
    "SA": 310,
    "AE": 210
  }
}
```
