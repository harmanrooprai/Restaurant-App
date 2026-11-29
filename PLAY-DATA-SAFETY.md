# Play Console — Data safety answers

Answers to fill into **App content → Data safety**, derived from tracing the code rather
than from guesswork. Section references point at `RELEASE-REVIEW.md`.

Two of these are judgement calls, not facts. They are marked **JUDGEMENT CALL** and you
should decide them deliberately: an understated Data safety form is a policy violation,
not just a rejected submission.

Privacy policy URL to enter: `https://restaurant-app-562.pages.dev/privacy/`

---

## Overview questions

| Question | Answer |
|---|---|
| Does your app collect or share any of the required user data types? | **Yes** |
| Is all of the user data collected by your app encrypted in transit? | **Yes** — every endpoint is HTTPS: Overpass, Nominatim, the OSM tile server and the Maps URL. Verified by grep: the only `http://` strings in the source are XML namespace declarations, and `targetSdk 36` blocks cleartext at the platform level anyway. |
| Do you provide a way for users to request that their data is deleted? | **No** — and the reason is that there is nothing server-side to delete. There is no account and no backend belonging to this app; all app data is local and is removed by uninstalling or clearing storage. Say exactly that in the free-text explanation. |

---

## Data types to declare

### Location → Precise location · **DECLARE**

| Field | Answer |
|---|---|
| Collected | **Yes** |
| Shared | **Yes** — see the judgement call below |
| Processed ephemerally | **No** |
| Required or optional | **Optional** — the app works without it; you can search by place name instead |
| Purpose | **App functionality** only |

Why: the device's coordinates are transmitted off-device on three paths (§4) — in the
Overpass POST body at full precision for a nearby search, in a Nominatim `viewbox` query
parameter for a name search, and implicitly in the map tile coordinates requested while
viewing the map.

### Location → Approximate location · **DECLARE**

Same answers as precise location. Declare both: the app requests both
`ACCESS_FINE_LOCATION` and `ACCESS_COARSE_LOCATION` and accepts whichever is granted
(`DeviceLocationProvider.hasPermission` returns true if *either* is), so a coarse-only
grant is a supported path.

---

## The two judgement calls

### 1. Is location "shared", or only "collected"? · **JUDGEMENT CALL**

**Recommended answer: declare it as shared.**

Play distinguishes *collected* (transmitted off the device) from *shared* (transferred to a
third party), and excludes transfers to a "service provider" processing data on your
behalf. The OpenStreetMap Foundation is not a service provider here — there is no contract,
no data-processing agreement, and the app is simply calling public endpoints that log their
own traffic under their own privacy policy.

So the conservative and, I think, correct reading is that this is sharing with a third
party. Declaring it as shared when it might only be collection costs you a line on the
listing. Declaring it as collection-only when it is sharing is the kind of understatement
that gets apps pulled.

### 2. Is the display name collected? · **JUDGEMENT CALL**

**Recommended answer: do not declare it — but read this first.**

The display name (`UserProfile`, SharedPreferences `profile`, key `display_name`) is stored
locally. It leaves the device only inside a share link, and only when the user taps share
and chooses a destination app themselves. Play's collection definition is about the *app*
transmitting data off-device; a share-sheet handoff the user initiates to a destination they
pick is generally treated as the user sending their own data, not the app collecting it.

What makes this worth a second look: the data genuinely does reach another person, it
includes a name and free text they wrote, and on the recipient's device it is written into
their database as a `friend_reviews` row. If you would rather be cautious, declare
**Personal info → Name** and **Messages → Other in-app messages** as collected = No,
shared = Yes, purpose App functionality, and explain the share-link mechanism in the
free-text box. That is defensible and costs nothing but a longer listing.

---

## Data types NOT to declare, and why

| Type | Why not |
|---|---|
| Personal info (name, email, address, phone, IDs) | No account, no sign-in, no identifier created by the app. The display name is the §2 judgement call above. |
| Financial info | None. |
| Health and fitness | None. |
| Messages | Notes and ratings never leave the device except via a user-initiated share link. |
| Photos and videos | No camera or media access at all. |
| Audio | No microphone. |
| Files and docs | No storage permission; the tile cache is app-private. |
| Calendar, Contacts | Not requested, not accessed. |
| App activity (searches, interactions) | Search text is sent to OSM to answer the query, which is covered under location/app functionality rather than retained activity. **Note:** if you take the cautious line on judgement call 1, consider also declaring App activity → Other actions, since the search term travels with the coordinates. |
| App info and performance (crash logs, diagnostics) | No analytics, no crash reporting, no Firebase, no Crashlytics, no Sentry, no ads — verified by grep across the whole source tree and the dependency list. |
| Device or other IDs | None collected. |

---

## Things to have ready for the same section

- **Privacy policy URL** — `https://restaurant-app-562.pages.dev/privacy/`. **Live and
  verified serving 200**, so this is ready to enter.

  One caveat for later: it is live because of a manual `wrangler pages deploy`. The Pages
  project is Git-connected to `main` but has stopped deploying on push, so any future change
  to `web/` needs that command run again — including the `assetlinks.json` that App Links
  will require. See §9.1 of `RELEASE-REVIEW.md`.
- **Location permission disclosure** — Play also expects an in-app disclosure before the
  system prompt. That now exists (`LocationDisclosureDialog` in `RestaurantListScreen.kt`),
  and a reviewer may look for it, so mention where it appears if asked.
- **Backups** — Android backup is enabled, with explicit rules
  (`res/xml/data_extraction_rules.xml`, `res/xml/backup_rules.xml`) that include the user's
  own data and exclude the map tile cache. This is Android's backup rather than data
  collection by the app, so it is not a Data safety declaration, but it is described in the
  privacy policy and is worth knowing if a reviewer asks.

---

## What is deliberately not settled here

The **§3 infrastructure problem** is unaffected by any of this. Declaring the data flows
honestly does not make the volume of them compatible with OSM's usage policies, and that
remains the gate on a production release.
