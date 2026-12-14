# Screenshots

Drop your PNG (or WebP/JPG) screenshots into **this folder** using the exact
filenames below. The site shows a labelled empty frame until the matching file
exists, then swaps in the image automatically — no HTML edits required.

Recommended: landscape ~16:10, ≥ 1280px wide, exported as `.png`.

| Filename | Where it appears | Suggested shot |
|---|---|---|
| `hero-dashboard.png`        | Hero (top of page)      | Live dashboard, dark theme — your best-looking screen |
| `og-cover.png`              | Social share preview    | 1200×630 banner (can reuse the hero shot) |
| `range-projection.png`      | Range Engine section    | Live range projection view |
| `dashboard-dark.png`        | Screenshots gallery     | Dashboard, dark theme |
| `dashboard-light.png`       | Screenshots gallery     | Dashboard, light theme |
| `trip-history.png`          | Screenshots gallery     | Trip history list |
| `trip-detail.png`           | Screenshots gallery     | Trip detail / analysis |
| `route-map.png`             | Screenshots gallery     | OpenStreetMap route overlay |
| `charts.png`                | Screenshots gallery     | High-resolution charts |
| `heatmaps.png`              | Screenshots gallery     | Correlation heatmaps |
| `charging-detail.png`       | Screenshots gallery     | Charging session detail |
| `battery-degradation.png`   | Screenshots gallery     | Battery health / SoH trend |
| `companion-trips.webp`      | Web companion (wide)    | Companion on a computer: Trips with a Dates range (1280×800 at 2×) |
| `companion-*-phone.webp`    | Web companion (phones)  | Car, Trips, Trip 2 with cost, a trip's Export menu (412×892 at 2×) |
| `companion-trip-charts.webp`, `companion-charging.webp` | Web companion (pair) | A trip's charts; Charging (1280 wide at 2×) |
| `essentials-dark.webp`, `essentials-light.webp` | Essentials (pair) | The Essentials layout in each theme (1600 wide) |
| `floating-card-full.webp`, `floating-card-compact.webp` | Essentials (pair) | The trip card floating over the home screen, full and compact, cropped to the card and its surroundings (1600×900) |

> The companion shots come from the app's own web server on the emulator, fed a backup: keep
> maps and positions out of them (a trip's route starts and ends at someone's door). Retake them
> with headless Chrome at the sizes above and convert with `cwebp -q 82`.

> If you want a different set of gallery images, edit the `data-shot` / `src`
> filenames in `website/index.html` to match what you upload.
