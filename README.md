# dominion-invite-android

Native Android app for **DOMINION — Global Personal AI Assistant Invite Code Portal** ([dominionai.kr](https://dominionai.kr)).

A minimal, free native Jetpack Compose app that rebuilds the dominionai.kr v492 mobile board 1:1.
Everything is server-driven — no service list is hard-coded in the app.

## Screens (all native Jetpack Compose, dark theme)

- **Header (56dp)**: `[D] DominionAI` logo + `🌐` button → 2-column bottom sheet with 39 languages
  (applied immediately, saved to SharedPreferences; dictionary from `/data/lang/{code}.json`, built-in fallback)
- **Hero**: title + one-line subtitle
- **Service tabs** (`LazyRow`): compact 76×84dp tiles (icon + name + code count) from `/data/services.json`
- **Invite list** (3 cards + `더 보기`, `LazyColumn`):
  - link cards (OG preview) use the v492 two-column compact layout (122dp OG box on the right)
  - code-only cards use a clean full-width layout
  - copy (clipboard + `/api/copy-track`), use / report (`/api/invites/use`, `/api/invites/report`)
  - a successfully reported card is hidden **on this device only** (shared prefs) and the next code comes up
- **Register / Delete card** right under the list:
  - half-split `[ 등록하기 | 삭제 ]` toggle
  - register: paste code/link → service auto-detected from `services.json` hosts/aliases
    (manual pick from the same server list when unsure) + remaining (1~99) + benefit + nickname + delete password (4+)
  - delete: inline form → `DELETE /api/invites/delete`
- **Footer**: `© 2026 DOMINION · All Rights Reserved` + Terms / Privacy links

No ranking, no visit statistics, no chatbot widget, no ads, no analytics, no login.

## Server API

All data and copy come from the live site:

- Services (names, hosts for auto-detection, aliases, counts, status): `https://dominionai.kr/data/services.json`
- Invite list: `https://dominionai.kr/api/invites?limit=5&offset=0[&service=]`
- Language dictionary: `https://dominionai.kr/data/lang/{code}.json`
- Copies: `POST /api/copy-track` · Use: `POST /api/invites/use` · Report: `POST /api/invites/report`
- Register: `POST /api/invites` · Delete: `DELETE /api/invites/delete`
- Browser verification: Cloudflare Turnstile token → `POST /api/verify-browser`
  (a hidden 1dp WebView only issues the token; the UI itself is 100% Compose)

No private keys or account data live in the app.

## Build

GitHub Actions `Android CI` builds on every push to `main`:

- `./gradlew :app:assembleDebug :app:bundleRelease`
- API 36 (`compileSdk = 36`, `targetSdk = 36`), minSdk 26

## Privacy

- No sign-up, no login
- No ads, no analytics, no tracking
- Privacy policy: https://dominionai.kr/privacy · Terms: https://dominionai.kr/terms

## Website

https://dominionai.kr
