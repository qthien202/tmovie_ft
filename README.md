# TMovie

[![SwiftUI](https://img.shields.io/badge/SwiftUI-F05138?style=for-the-badge&logo=swift&logoColor=white)](https://developer.apple.com/xcode/swiftui/)
[![iOS 17+](https://img.shields.io/badge/iOS-17%2B-000000?style=for-the-badge&logo=apple&logoColor=white)](https://developer.apple.com/ios/)
[![Firebase](https://img.shields.io/badge/Firebase-FFCA28?style=for-the-badge&logo=firebase&logoColor=black)](https://firebase.google.com)
[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg?style=for-the-badge)](https://opensource.org/licenses/MIT)

**TMovie** is a native movie and series streaming app with an Apple TV-inspired, cinematic design:
- full-bleed key art and autoplay previews,
- Liquid Glass surfaces,
- Netflix-style browsing,
- a real "what's hot in Vietnam" list.

| <img src="screenshots/ios/home.png" width="200" /><br><sub><b>Home</b></sub> | <img src="screenshots/ios/detail.png" width="200" /><br><sub><b>Detail</b></sub> | <img src="screenshots/ios/category.png" width="200" /><br><sub><b>Category</b></sub> |
| :---: | :---: | :---: |
| <img src="screenshots/ios/new_hot.png" width="200" /><br><sub><b>New & Hot</b></sub> | <img src="screenshots/ios/search.png" width="200" /><br><sub><b>Search</b></sub> | <img src="screenshots/ios/profile.png" width="200" /><br><sub><b>Profile</b></sub> |
| <img src="screenshots/ios/onboarding.png" width="200" /><br><sub><b>Onboarding</b></sub> | | |

---

## ✨ Features

- 🎞 **Apple TV-style hero**: full-bleed, textless key art.
  - Paging parallax, a slow Ken Burns drift, depth from device tilt, and a tint sampled from the artwork.
  - After a moment, a **muted preview of the film** fades in, with a mute toggle.
- 🔥 **What's hot, for real**: the hero and "Top 10 phim bộ tuần này" follow **Netflix's weekly Top 10 for Vietnam**, crawled every 6 hours and matched to playable films (see [Hot list](#-hot-list)).
- 🧊 **Liquid Glass** on iOS 26 (glass tab bar, chips and buttons), with material fallbacks on iOS 17–18.
  - Poster → detail **zoom transitions** on iOS 18+.
- 📺 **Netflix-style browsing**:
  - Category pages with a full-screen genre picker, a featured card, shelves by country, and an endless filtered grid.
  - New & Hot (upcoming / airing / completed), and Search with genre chips and top searches.
- ▶️ **Native player**: Picture in Picture, AirPlay, landscape, resume at the saved second, and a "next episode" button that also auto-plays.
- 💾 **Your library**: My List, Continue Watching with progress bars, and per-episode resume points, all stored on the device.
- ♿️ **Respects Reduce Motion and Low Power Mode**: parallax, tilt and autoplay previews switch off.
- 🔗 **Deep links**: `tmovie://phim/{slug}` and `tmovie://the-loai/{slug}`.

---

## 🛠 Tech Stack

| Layer | Technology |
| :--- | :--- |
| **UI** | SwiftUI (iOS 17+), Liquid Glass on iOS 26, `@Observable` |
| **Architecture** | Local Swift package `TMovieKit`, one module per layer and feature |
| **Networking** | `URLSession` + async/await + `Codable` |
| **Persistence** | SwiftData |
| **Player** | AVKit (`AVPlayerViewController`) |
| **Project** | [Tuist](https://tuist.dev) |
| **Data** | [PhimAPI](https://phimapi.com) (films, episodes, HLS streams), TMDB images |

---

## 📂 Project Structure

```text
tmovie_ft/
├── ios/
│   ├── App/Sources/            # Thin app target: @main, tab shell, route → screen mapping
│   ├── TMovieKit/Sources/
│   │   ├── Models/  Networking/  Persistence/  DesignSystem/  AppRouter/
│   │   ├── FilmUI/  PlayerFeature/
│   │   └── HomeFeature/  DetailFeature/  BrowseFeature/  ProfileFeature/  OnboardingFeature/
│   ├── TMovieKit/Tests/        # Decoding + URL tests against recorded PhimAPI JSON
│   └── Tools/make_icon.swift   # Generates the app icon
├── tools/hot/crawl_hot.py      # Hot-list crawler (Netflix Top 10 Vietnam → PhimAPI)
├── android/                    # Native Android phone and TV apps (Kotlin + Jetpack Compose)
├── web/                        # Web app (Rust, Leptos) on Cloudflare Pages
├── Cargo.toml                  # Rust workspace: the shared core (private/rust/core), its bindings, the web
├── private/                    # 🔒 Private submodule (qthien202/tmovie-core), see below
├── .github/workflows/          # Android CI, hot-list cron, release builds
└── (Flutter apps: archived on the `flutter` branch)
```

Features depend only on the foundation and shared UI modules (`FilmUI`, `PlayerFeature`) and never import each other. They push `FilmRoute` / `ListRoute` values, and the app target maps those to screens.

### 🔒 Private core

The shared Rust core (`private/rust/core`: models, PhimAPI client, content policy, hot list, watch-history rules, HLS ad filter, M3U), account sync and the hot-list crawler live in a **private** repository. Every app uses that one core: the web as a Rust crate, Android (phone and TV) and iOS through bindings UniFFI writes at build time (`android/core/rust`). It is mounted at `private/` as a git submodule, and some original paths are symlinks into it. Builds therefore need access to that repository:

- **CI** checks out the submodule with a read-only deploy key (`CORE_DEPLOY_KEY`) and builds against the latest commit of the branch named in `.gitmodules` (`main`).
- **Locally** you need `git clone --recurse-submodules` with an account that has access. Without it the symlinks dangle and the apps won't build.

---

## 🔥 Hot List

The PhimAPI catalogue can't be sorted by popularity, so "what's hot" comes from outside:

1. A crawler in the private core reads Netflix's public weekly Top 10 for Vietnam (TV and films).
2. It searches PhimAPI for each title and matches by original name.
3. [`.github/workflows/hot.yml`](.github/workflows/hot.yml) runs the crawler every 6 hours. It publishes the result as `hot.json` on the `hot-data` branch, a single force-pushed commit.
4. The apps read `https://raw.githubusercontent.com/qthien202/tmovie_ft/hot-data/hot.json`. If that's unavailable, they fall back to ranking currently updating titles by view count.

---

## 🚀 Getting Started

**Requirements:** Xcode 26, [Tuist](https://tuist.dev) 4, and an iPhone or simulator on iOS 17 or later.

```bash
git clone --recurse-submodules git@github.com:qthien202/tmovie_ft.git   # needs access to the private core
cd tmovie_ft/ios
tuist generate              # creates TMovie.xcworkspace (gitignored)
open TMovie.xcworkspace     # set your signing team, then run
```

Run the tests:
```bash
cd ios/TMovieKit
xcodebuild test -scheme TMovieKit -destination 'platform=iOS Simulator,name=iPhone 17'
```


---

> Content comes from a third-party aggregator API. That's fine for personal use, but the app isn't meant for App Store distribution.
