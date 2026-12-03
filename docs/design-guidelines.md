# Design Guidelines — JSystems brand

Extracted from <https://jsystems.pl/> on 2026-12-03 (computed styles in Chrome, cookie banner rejected, chat widget hidden for the screenshot). Machine-readable tokens: [`assets/design-tokens.json`](../assets/design-tokens.json).

## Assets

| File | Description |
|---|---|
| [`assets/homepage.png`](../assets/homepage.png) | Full-page reference screenshot (1371 px wide) |
| [`assets/logo.svg`](../assets/logo.svg) | Colored wordmark (`logo-colored.svg` from the site), 230×72 |
| [`assets/favicon.png`](../assets/favicon.png) | Favicon (PNG) |
| [`assets/design-tokens.json`](../assets/design-tokens.json) | Colors, typography, spacing, radii, shadows, components |

No custom fonts were downloaded: Poppins is served from Google Fonts (load it from there), Font Awesome is an icon library, not a brand font.

> Logo and favicon belong to JSystems. Verify usage rights before using them outside this course project.

## Colors

| Token | Hex | Usage |
|---|---|---|
| `brand.primary` | `#800000` | Maroon — top bar, primary buttons, hero badge, links, active nav, icons |
| `brand.primaryHover` | `#C23B3B` | Lighter red for hover / error text |
| `brand.logoRed` | `#ED1C24` | Red accent inside the logo only |
| `brand.logoGray` | `#656263` | Logo dot pattern |
| `brand.accent` | `#EDC82B` | Yellow highlights (ratings stars, promo dates) |
| `brand.success` / `successBg` | `#2E7D32` / `#E8F5E9` | "Termin gwarantowany" badges |
| `brand.warning` / `background.warningBg` | `#F57F17` / `#FFF8E1` | "Ostatnie miejsca"-type badges |
| `brand.info` / `infoBg` | `#006EE9` / 10 % tint | Info badges |
| `background.default` | `#FFFFFF` | Page and cards |
| `background.light` | `#F5F5F5` | Light sections |
| `background.darkNavy` | `#111827` | Dark sections (guaranteed dates list, footer) |
| `background.dark` | `#000000` | Footer / deep dark areas |
| `background.glassOnDark` | `rgba(255,255,255,.15)` | Translucent tiles on dark backgrounds |
| `text.primary` | `#000000` | Body text on light |
| `text.secondary` | `#333333` | Inputs, secondary copy |
| `text.muted` | `#888888` | Captions |
| `text.onDark` | `#FFFFFF` | Text on dark / maroon |
| `text.onDarkMuted` | `rgba(255,255,255,.6)` | Secondary text on dark |
| `border.light` | `#E6E6E6` | Round icon buttons, dividers |

The palette is essentially **maroon + white + black/navy**, with small functional colors for status badges.

## Typography

- **Primary font:** `Poppins, "Poppins Fallback", Arial, sans-serif` — Google Fonts, weights 400, 500, 700, 800 (+ italic 400/700). The site defines metric-matched `Poppins Fallback` (`@font-face` with `src: local("Arial")` and size-adjust ≈ 104–109 %) to avoid layout shift.
- **Secondary:** Inter (with `Inter Fallback`) appears in a few widgets; Poppins is the default everywhere.

| Weight | Value | Use |
|---|---|---|
| regular | 400 | Body |
| medium | 500 | Inputs, sub-nav |
| semibold | 600 | Card buttons |
| bold | 700 | Nav, buttons, h3 |
| extrabold | 800 | Section headings, hero badge |

| Size | Value | Use |
|---|---|---|
| sm | 14px | Inputs, small labels |
| base | 16px | Body, primary button |
| md | 17px | Links, card buttons |
| lg | 18px | Nav, h3, secondary button |
| xl | 22px | h2 section headings (line-height 1.3) |
| 2xl | 25.6px | Hero badge, uppercase, wide letter spacing |

## Spacing

Base unit **4px**; frequently used values: 8, 12, 14, 16, 20, 30, 36, 40, 50px. Header uses `20px 50px` padding; buttons use generous horizontal padding (30–40px).

## Border radius

| Token | Value | Usage |
|---|---|---|
| `pill` | 50px | Most common: buttons, header container, hero badge, search input |
| `xl` | 16px | Cards, course tiles, slider frames |
| `2xl` | 20px | Large section containers |
| `lg` / `md` / `sm` | 12 / 8 / 6px | Badges, small panels |
| `circle` | 50% | Round arrow buttons, avatars |

## Components

- **Top bar:** full-width maroon `#800000` strip, white bold text (promo + phone + e-mail).
- **Header / nav:** logo left, pill search input, then nav links in Poppins 18px/700 black, each with a "→" arrow; "Kontakt" in maroon; red "HOT" mini-badge. Header sits inside a large rounded (50px) light container over a grey tech-pattern hero.
- **Hero badge:** maroon pill, white uppercase 800 text with wide letter spacing ("JSYSTEMS: SZKOLENIA IT I AI…").
- **Primary button:** `#800000` background, white 16px/700 text, padding `16px 30px` (e.g. "Szukaj" attached to the search field).
- **Secondary button:** white pill, maroon 18px/700 text, padding `14px 40px`, shadow `0 4px 25px rgba(0,0,0,.25)`.
- **Card button:** white pill, maroon 17px/600, padding `12px 35px`.
- **Round arrow button:** white circle, maroon icon, 1px `#E6E6E6` border, shadow `0 4px 14px rgba(0,0,0,.12)`.
- **Input:** white, `#333` 14px/500 text, pill shape, maroon search icon.
- **Dark list section:** `#111827` background, white 22px/800 heading with flame icons, rows on `rgba(255,255,255,.04)` with green/yellow/blue status badges and maroon "Sprawdź →" buttons.
- **Cards:** white, 16px radius, soft shadow; image on top, title bold, date and guarantee badge below.

## Logo usage

- Use [`assets/logo.svg`](../assets/logo.svg) (colored: grey dots, red accent, dark wordmark) on **light** backgrounds, left-aligned in the header at ~200px width.
- The site shows a **white** version over dark/photographic backgrounds (hero, footer). It was not downloaded; on dark backgrounds use a white monochrome variant (e.g. CSS `filter: brightness(0) invert(1)`) rather than the colored file.
- Keep clear space of at least the height of one dot cluster around the logo; do not recolor the red accent.

## Visual style summary

JSystems presents itself as a confident, corporate training provider: a deep **maroon** brand color on white, contrasted with dark navy sections for urgency-driven content ("terminy gwarantowane"). Typography is **Poppins** in heavy weights (700–800), giving a bold, modern, slightly marketing-oriented tone. Shapes are soft — pill buttons and 16px-radius cards — with subtle shadows. Green/yellow status badges and countdown-like dates reinforce reliability and "guaranteed date" messaging. The overall feel is dense, energetic and sales-focused while staying professional.
