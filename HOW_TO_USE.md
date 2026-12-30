# How to Use BYD Trip Stats

A plain-language guide for using the app in its current **Phase 2** form, where telemetry is read directly from the car.

---

## Before You Start

You need:

1. **A BYD vehicle with DiLink 3.0** (tested on Seal; should work on Atto 3, Dolphin, Seal U), or **DiLink 5.0** (Sealion 7), which uses its own build. The **Atto 3 EVO** has a **DiLink 100** head unit — its screen says *DiLink 5.0 UI*, but that is the interface version — and it uses the regular DiLink 3 build; speed, gear, power, battery level, range, charging, outside temperature and trip distance work there, while the odometer, tyre pressures and the battery's health and cell readings can't be read yet. The **2026 Atto 3 Premium**, on **DiLink 50F** (BYD's *DiLink 5.1*), uses the DiLink 3 build too, and works as a DiLink 3 car does; only the battery's health hasn't been seen there yet
2. **BYD Trip Stats installed on the DiLink unit**

You do **not** need Electro or an MQTT topic for normal operation.

---

## Installation

1. Download the latest `.apk` from the [Releases page](https://github.com/angoikon/byd-trip-stats/releases) — on a DiLink 5 car such as the Sealion 7, the `dilink5` one; on every other car, including the Atto 3 EVO and the 2026 Atto 3 Premium, the `dilink3` one
2. On the DiLink unit, enable installation from unknown sources when prompted
3. Grant the requested permissions
4. Open **BYD Trip Stats**
5. When it asks for the **one-time ADB authorisation**, tap **Authorize**, then **Allow** when the car asks to allow USB debugging

The ADB authorisation lets the app keep running in the background and restart itself after the car stops it, and on DiLink 3 it streams live speed and power up to 10 times a second. The Wi-Fi keepalive, Tailscale remote access and (on DiLink 5) in-app updates also run through it.

Later versions can be installed from inside the app: **Settings → About & FAQ** shows when one is available, with **Download update** and **Install now**. A database backup is taken before every install.

---

## First Launch

On first launch, select your exact car model.

This loads the correct:
- battery capacity
- WLTP range
- reference consumption
- recommended tyre pressures
- vehicle mass and drag area (used for energy breakdown)

You can change the selected car later by tapping the car name on the dashboard.

---

## Main Dashboard

The dashboard is the live vehicle screen.

### Top Bar

- **Car name** — tap to change model
- **Music controls** — the track that's playing, with previous, play/pause and next. Tap the cover or title for a larger view with bigger buttons and the position in the track. **Lyrics** there shows the words, moving with the music where they are timed: scroll to look ahead, tap a line to play from it. It asks once before looking anything up online. In split screen they have a slim bar of their own, under the top bar or, in Classic, above the range chart. At full width with nothing playing, the music note opens Spotify. They work with the car's Spotify app, and on DiLink 3 with any player, in either background mode. There, the button at the top of the larger view, or the music note, also **changes the source**: radio, Bluetooth, Spotify or another player with something loaded. BYD's media screen may come up for about a second on the way; it stays if nothing plays, for example with no phone connected. With the car's radio playing on DiLink 3, **tap** previous or next for your previous or next favourite station, and **hold** it to search for the next frequency with a signal. The app learns a favourite when it hears it play, so the first time open BYD's list with the **star** and tap each station once, letting it play for a second or two. You only do this once: the app remembers them, and the settings backup holds them too. The arrows work in split screen too; the star isn't shown there. If BYD's radio screen shows for a moment with each tap, the app's background helper isn't running. Hide them in *Settings → Preferences → Appearance*
- **History icon** — opens trip and charging history
- **Settings icon** — opens settings

### Energy Flow Area

On the Classic layout, with **Dashboard icons & animations** enabled (Settings → Preferences → Appearance, shown while Classic is the layout — the default):

- **Battery icon** — live SoC, animated while charging
- **Drivetrain graphic** — tyre pressure overview
- **Tyre badges** — green = healthy, orange/red = attention needed, grey = no data yet
- **Consumption chart thumbnail** — tap to expand consumption, distance and energy charts per day, week or month, for a fixed period or dates you pick

With that preference turned **off**, these elements move into the top app bar (battery + consumption icons) and a dedicated **Tyres** card on the right-side stat panel — freeing the full height for the range projection chart and disabling animations to lower CPU load on older firmware.

### Range Projection

The main chart compares:

- **Dashed line** — the car's own BMS estimate
- **Solid line** — BYD Trip Stats projection from your actual driving

The chart's scale covers the range the two lines span rather than starting at 0, so the gap between them fills the chart. During a trip it stays put until a line comes near its edge, and then only grows.

The projection uses your consumption over your **last 10, 100 or 500 km** of driving (**Settings → Preferences → Battery and range estimate**, or tap the dashboard's **Range** tile to choose; 100 km by default). That distance runs back across your earlier trips, so the projected range (above the chart, and on the **Range** tile) is there as soon as you switch on — it doesn't have to re-learn your driving each time. The chart itself shows a **SCANNING…** placeholder until you move off and it has a line to draw. Once a trip is longer than the window, it's that trip's own last 10 / 100 / 500 km. A small badge shows what the projection is based on — **Last 100 km** (or whichever you chose), or **Baseline** (the car's catalog consumption) on a fresh install until there's about 3 km of driving to go on. Next to it is the consumption the projection is working from (e.g. *Last 100 km · 17.4 kWh/100km*): the energy left divided by that figure is the projected range. It can read differently from your trips' consumption over the same distance, because it is smoothed, leaves hills out on a BEV and is held to no more than about a third below your last 500 km.

### Vehicle Stat Cards

On the car's full-width screen these sit in two columns of four; in split screen they stack in one column. If you'd rather give the range chart more of the width, **Settings → Preferences → Appearance → Vehicle cards → One column** keeps them in one narrow column at full width too, as before 2.21. They sit to the right of the range chart unless **Settings → Preferences → Appearance → Range chart side** is set to **Right**, which swaps the two: the cards on the left, the chart and Trip Tracking on the right, as some prefer on a right-hand-drive car. Typical cards include:

- **Estimated SoH / Battery health**
- **Environment** — particulates (PM2.5) inside / outside, with the outside temperature under them; a car without particulate sensors shows the temperature instead
- **HV / 12V**
- **Front / Rear Motors** (RPM + power split)
- **Odometer**
- **Total Discharge** — the car's lifetime counter of energy taken from the battery; tap it to see what it counts, the lifetime average it gives, and your recorded trips' average beside it

Notes:
- `Estimated SoH` is derived from telemetry unless a direct in-car SoH source is confirmed
- Cabin temperature may remain blank if the car does not expose a trustworthy live reading

### Bottom Metrics

- **Power** — live motor output or regen. Tap to switch it to your **instant consumption** (*Consumption*, in kWh/100 km) and back: shown above 10 km/h, negative while regenerating, a dash when stopped
- **Speed** — tap to switch it to your **altitude** above sea level (from the GPS, in metres or feet) and back, and long-press it for the trip's **elevation profile**; a dash while the GPS has no altitude, and expect the last digit to wander by a few metres
- **Battery (SoC)** — tap to switch between the state of charge and the energy left in kWh
- **Range** — the projected range; tap to choose the distance it is taken over (10 / 100 / 500 km). On the Cards layout the tile names that distance underneath (*Last 100 km*), or *BMS estimate* while it shows the car's own figure before a projection exists, and a long press opens the range chart
- **Distance** — current engine-on segment distance; when a trip survives a brief stop the cumulative trip distance is shown alongside it. Tap to switch to the distance driven since your last charge

On DiLink 3, speed, gear, power and front-motor RPM update up to 10 times a second once the one-time ADB authorisation is done.

### Cards layout (Pro)

**Settings → Preferences → Appearance → Dashboard Layout** switches to **Cards**: big tiles instead of the central chart. Tap the pencil to drag tiles into a new order or hide the ones you don't need, and long-press the Range tile for the projection chart full-size.

### Essentials layout (Pro)

**Settings → Preferences → Appearance → Dashboard Layout** → **Essentials** leaves out what the car's own display already shows, such as speed and power, and leads with what it doesn't:

- **The trip card** — the projected range (tap it for the projection chart full-size; the chip under it picks 10, 100 or 500 km; the other two sit beside it), the current trip's figures, **Auto** and **Record** / **Stop**, and a picture of your car with its name: tap the picture to change the car (the top bar leaves the name out while the picture shows it). With no trip open it shows your last trip, dimmed. On a right-hand-drive car, *Settings → Preferences → Appearance* → **Trip side** → **Right** puts the trip on the right, nearer you, and the picture on the left.
- **Trip 1 and Trip 2** — the tabs at the top of the card, for a weekend or a holiday. Tap **Start** as you set off and it adds up every drive from then on. The chip beside **Start** sets when it stops:
  - **Round trip** (the default) — when a drive ends within about 500 m of where you started, once you've been at least 2 km away. It ends with that drive, so a few minutes after you switch off. **Resume** carries on if you weren't done.
  - **Weekend** — at the end of the weekend's last day where you are.
  - **Custom** — after the number of days you set with − and +, the start day included.
  - **Manual** — only when you tap **Stop**, as the car's own trip meters work: for a stay longer than 30 days, a one-way trip, or a running tally.

  Trip 1 and Trip 2 add up the trips the app records anyway; they record nothing of their own, so a trip you delete in History drops out of them too.

  Once a Trip has a finished drive, the **share** button at the end of its row exports it, as a trip's **Export** does: **Copy Summary** (the dates, the totals and a line for each drive), and **Save to Downloads** or **Send to Telegram** as a **CSV** (a row per drive, for a spreadsheet), a **JSON**, the **HTML viewer**, which shows every drive on one map, each in its own colour, with a table of the drives and charts along the distance driven, or **GPX** / **KML** with a track for each drive, for other map apps. The files hold the finished drives; the one under way joins once it ends. Starting a Trip again begins a new one, so export it first if you want to keep it as a whole (its drives stay in History either way).
- **The cards** — battery temperature on a cold-to-hot gauge, HV / 12 V, motor speeds, altitude and incline (tap it for the trip's elevation profile), and environment. A card with a › opens something. **Edit** chooses up to six and their order, including **Consumption**, the instant consumption that the other layouts show when you tap Power, and the Cards layout's tyres, driving modes, odometer and total discharge. The full-width row shows the first five; the sixth shows in split screen.
- **Shortcuts** — Battery Health, Charges and Trips (this month's energy and distance), and Charts (consumption, distance and energy).
- **The trip card over other apps** — tap the **pop-out button** at the end of the trip card's tabs (a screen with an arrow into a small window) and the app steps aside, back to your navigation or whatever you had open, with the trip card floating over it; from then on it floats whenever the car is on and the app isn't on screen, in P too. With the car off or in R the app stays and tells you it will float once the car is on. The same setting is a switch in *Settings → Preferences → Appearance*, **Float the trip card over other apps**, under the dashboard layout while Essentials is the one in use, which is also where you turn it off. The full card has the tabs, the range and the figures, without the picture or the controls; the compact one is a strip with the trip's name, the range over your stretch, and distance, driving time, average speed, consumption and energy (tap the name for the next trip; the dots say which). It disappears in R and while the car's camera view is on screen (turned on by hand, or still up for a few seconds after R), and comes back when the cameras close; also while the app is on screen. You can drag it anywhere, drag the arrow in its bottom-right corner with one finger to make it larger or smaller, and switch trips, on the move too. The button left of **`_`** switches between the full card and the compact one. **`_`** shrinks it to a bubble at the right, above the home screen's row of widgets (drag the bubble anywhere; tap it to bring the card back), and **×** closes it until you next switch the car off or open the app, so it's quick to get out of the way of the map or the music. A tap elsewhere on the card opens the app. It uses Android's *display over other apps* permission and *usage access* (to see the camera view), which the app grants itself through the one-time ADB setup. On DiLink-5, and on a car whose gear the app can't read, it can't tell reversing from driving, so it shows only once it can see the camera view and steps aside when the reversing camera comes up. If the app ever stops unexpectedly while the card is up (DiLink-5, DiLink 100), the card turns itself off and *Settings → Preferences → Appearance* says so; switch it on again to bring it back.

In split screen everything stacks into one column, without the picture. The cards come in three pairs there, the sixth included; with an odd number chosen, the last one takes the whole row, with its second line beside the reading.

---

## Trip Recording

### Automatic recording

Recommended mode.

When **Auto** is enabled:
- you drive off (car on, in **D** or **R**, moving) → trip starts
- you switch the car off → trip ends once the **Engine-off trip timeout** has passed (Settings → Preferences → Trip recording — default 3 minutes)

Stops with the car still on — lights, queues, waiting in **P** — are part of the trip. Short engine-off breaks continue the same trip too, as long as you return within the timeout. If you'd rather be asked, turn on **Ask before auto-stopping** on the same page. The current engine-on segment distance and the cumulative trip distance are then shown side by side in the dashboard's Distance metric.

If you often park without switching the car off, set **End trip after time in P** on the same page: after that many minutes in P the trip ends where you parked, and the next drive starts a new one. It is off by default, and DiLink 5 cars don't have it, as they report no gear.

A charge on the way is part of the trip. If you don't drive on after it, the trip ends when the charge started, even with the car left on.

### Manual recording

If Auto is turned off, a manual record button is shown. Use this only when you intentionally want to skip automatic detection.

---

## Trip History

Open from the history icon.

You can:
- browse all trips
- sort by six criteria (date, distance, energy, duration, efficiency, cost) with ascending/descending toggle
- filter by date with the **calendar** in the top bar: pick a day, or a first and a last day, and only the trips that started on those days are listed. The days show under the top bar: tap them to change the range, or **✕** to see every trip again. The range lasts until the app restarts
- filter by distance, energy, duration, efficiency and tags with the filter button
- open trip details
- long-press to select multiple trips for comparison or export
- see the **Monthly Cost** card at the top: distance, energy and cost per month (tap *Show more* for earlier months and the cost-history chart)

### Trip Detail

Each trip detail screen includes:

**Overview** — key stats: distance, duration, energy, consumption, SoC change, max speed, max power, max regen, regeneration efficiency, cost.

**Charts** — per-trip timeseries:
- speed
- power
- SoC
- altitude above sea level
- motor RPM (front / rear / both, depending on drivetrain)
- instantaneous consumption
- battery voltage (HV bus + cell min/max band)
- tyre pressures (all four wheels)
- drive mode and regen mode timeline

**Heatmaps** — 14 correlation dimensions including power vs speed, consumption vs speed, regen vs speed, RPM vs speed, battery temp vs power, SoC vs consumption, altitude vs consumption, tyre pressure vs consumption, and more. AWD cars gain an additional front vs rear RPM torque-split heatmap.

**Route** — trip path on OpenStreetMap with energy event markers. Works fully offline once the map tiles are cached.

**Analysis** — computed insights and the **Energy Breakdown** (see below).

### Energy Breakdown

Found in the Analysis tab of each trip detail.

The breakdown splits total energy consumed into four physics-based components:

| Component | What it represents |
|---|---|
| **Rolling resistance** | Energy lost to tyre friction over the trip distance. Proportional to mass × distance. |
| **Aerodynamic drag** | Energy lost to air resistance. Proportional to CdA × speed² × distance, from the speed the odometer implies (speedometers read a few % high). |
| **Net gradient** | Net energy cost of elevation changes, shown as a climb / descent split. A climb costs the car's weight × the height ÷ 0.88 (the motor's losses), and a descent is credited the same, so a road driven up and back nets to zero and what the hill really cost (braking, regen losses) shows under other losses. A trip that ends lower than it started shows a negative net gradient. |
| **Other losses** | Whatever the three modelled forces don't explain, with a net descent counted as the credit it is: climate, the 12 V system, braking and speed changes, wind, drag above the catalogue figure, GPS noise and model error. Often about half of a trip's energy: even at a steady motorway speed the forces with catalogue figures explain only about three quarters of what the car draws. |

The modelled forces are **scaled down together if they ever come to more than the measured consumed energy**, so the rows always add up to it.

The distance is the odometer's: the car stores it in 0.1 km counts, so speed × time shares it out between the points, and a gap of more than a minute in the recording takes the odometer's figure.

The height comes from the GPS, so it is taken once every 100 m of driving, measured from the last good reading (the GPS's jitter in between cancels); a reading without a fix is skipped, and a step's rise is held to a 15 % grade so a GPS jump can't swing it. These are the rules the range projection levels hills with.

Notes:
- Requires vehicle mass and CdA from the car catalog (all supported models have these)
- On a plug-in hybrid only all-electric trips are broken down: with the engine running, fuel pays for part of the driving while the total is battery energy. Other trips show the total consumed with a note
- HVAC is not separately quantified — the DiLink firmware does not expose a reliable real-time HVAC power signal, so it appears inside other losses
- The percentage shown next to each component is its share of total consumed energy

### Trip Export

From a trip's detail screen, open **Export** for five formats:

- **CSV** — every recorded telemetry field per data point, for spreadsheets
- **JSON** — the same data in structured form
- **HTML viewer** — a single self-contained `.html` file with the trip data embedded inside it. Double-click it on any computer and every chart renders in the browser — no separate JSON to manage, no viewer to host, nothing to install
- **GPX** — the route for map and route apps (Strava, Komoot, OsmAnd, …): every reading with its time, height above sea level and speed; a gap of two minutes or more starts a new segment
- **KML** — the route for Google Earth and Google My Maps: a line on the ground with a pin at the start and at the end

Each format can be saved to the car's Download folder or sent straight to your configured Telegram bot. The Download and Telegram groups in the Export dialog are collapsible — tap a section header to expand it.

### Trip Comparison

Long-press a trip → select 2–3 trips → tap the compare icon.

Opens a side-by-side view with:
- **Summary tab** — metric table with winner highlighted per row
- **Charts tab** — overlaid speed, power, consumption, SoC, and elevation normalised to 0–100% trip distance
- **Routes tab** — all routes on a shared map with per-trip visibility toggle

---

## Charging History

Charging sessions are recorded separately from trips and cover two scenarios:

- **Car ON** — real-time session with full Power / SoC / Voltage / Temperature charts
- **Car OFF** — SoC delta reconstruction on next wake-up covers overnight, timed, and remote charging when DiLink kills the app mid-charge

The summary at the top shows the number of sessions, the **total added**, the car's **Total Discharge** (its lifetime energy out, the figure on the dashboard's Total Discharge card) and the average SoC gain. The **calendar** in the top bar filters the list by date, as in Trip History, and the summary then covers those days; Total Discharge stays the car's lifetime figure. The **star** shows only your favourite sessions.

### Charging Detail

Five tabs:
- **Overview** — summary: kWh added, kWh received, SoC start/end, peak/avg kW, duration, cost, and the distance driven since the previous charge
- **Power + SoC** — dual-axis chart; switch between Time and SoC x-axis (SoC mode is useful for DC taper analysis)
- **Voltage** — HV bus voltage over time
- **Cells** — each cell's high and low voltage, and the spread between them
- **Temperature** — battery temperature rise during the session

### Charging Costs

A charge is priced by the first of these that is set:
1. **Its own price** — on the charge's Overview tab, tap the pencil on **Cost** and enter what you paid, per kWh or in total. 0 is free.
2. **The DC price**, for a DC charge — optional, set in Settings → Preferences → Costs → Electricity tariff
3. **The electricity tariff** — your home price, set in the same place

A trip is priced from the charges its energy came from, oldest energy first, so there is nothing to enter on a trip. Changing the tariff or the DC price also changes the estimates of past charges that have no price of their own, and the trips that used their energy.

Every charge is marked **AC** or **DC**, and the **AC/DC** button in Charging History's top bar shows only one kind, with the summary counting just those. The app goes by power: a charge that went above 12 kW is DC, since no BYD takes more than 11 kW of AC. A *Reconstructed* charge has no power readings, so its average is used instead. A DC charge that stayed at 12 kW or less is therefore marked AC, and so is a reconstructed one after which the car stayed parked for long; enter the price on the charge and its cost is right.

A charge can show two energy figures. **kWh added** is what the battery ended up holding, worked out from the change in state of charge. **kWh received** is what the car measured arriving, worked out from the power readings recorded during the session, and it is the larger of the two by whatever was lost on the way in. It is the car's own measurement rather than a meter reading: on DC it comes close to what the charger charges you for, while on AC the car can only see what leaves its on-board charger, so the figure is below what a wallbox or a home meter would say. **Cost is calculated from kWh added**, as it always has been; for an exact amount, enter the total you paid against the session. A session reconstructed after charging with the car switched off has no power readings and shows no received figure at all.

---

## Consumption Charts

Tap the small chart thumbnail on the dashboard to expand. The tabs along the top pick the period:

- **This week** — the last 7 days, day by day
- **This month** — the last 30 days, day by day
- **This year** — the last 12 months, month by month
- **Custom…** — pick any start and end date. Up to a month is shown day by day, up to half a year week by week, and anything longer month by month. Tap the tab again to change the dates.

The row under them picks what is plotted:

- **Avg Consumption** — a line of your consumption per day / week / month, with your average for the period and your selected car's reference consumption. Outlier trips outside a plausible consumption range are left out to keep the line readable.
- **Distance** and **Energy** — bars of how far you drove and how many kWh you used per day / week / month, with the period's total and the average per day / week / month. Every completed trip counts here, so the totals match what you drove.

---

## Analytics

### Battery Degradation

Tap the **Battery Health** stat card on the dashboard.

Shows SoH per trip over time with a least-squares trend line, a projected trajectory, and an estimated year when the pack will reach 80% — the typical EV warranty threshold.

**Current SoH** is the figure the car reports right now, the same as the dashboard tile; on a car that doesn't report one, it is the last trip's average. The chart has one point per completed trip, so a change while parked, such as after a battery calibration, shows on the card at once and joins the chart after your next drive.

### Seasonal Analysis

Accessible from the ☀️ icon in the Trip History toolbar.

Groups all trips by meteorological season (Spring / Summer / Autumn / Winter) and shows average consumption per season as a colour-coded bar chart. Automatically highlights a winter efficiency penalty when both winter and summer data are present.

### Trip Goals & Personal Bests

Accessible from **Settings → Preferences → Goals & personal bests**.

- **Personal bests** — lowest efficiency, longest trip, longest consecutive daily driving streak
- **Goals** — set a consumption target and/or a monthly distance goal; animated progress bars update in real time

---

## Settings

Open from the gear icon. Five tabs. **App**, **Connections** and **Preferences** each open on an
overview of cards that show the current state at a glance — tap a card for that topic on its own
page, and use the back arrow (or the car's back gesture) to return.

### App

| Card | What's inside |
|---|---|
| **Power & background** | What keeps running when the car is off (**Always On** / **Deep Sleep**; DiLink 5 always runs Always On); on DiLink 3 and DiLink 100 **Open when the car starts** (on by default: the app comes to the screen at every switch-on, unless you're already driving or it's already open); and on DiLink 3 **Keep Wi-Fi alive when car is off**. On DiLink 5, also **Allow reading vehicle data** |
| **Backup & Restore** | Opens the backup screen — local, SD card (Pro) and Telegram backups, restore, settings backup, and reset |
| **Vehicle Compatibility** | Records a telemetry report that helps add support for your model; send it by Telegram, save it, or email it via a QR code |
| **App Diagnostics** | Sends the diagnostics log the same three ways, and shows live CPU / memory, permissions and an ADB shell. Below that, a separate **Performance overlay** section puts the app's CPU, frame rate and render time, and the head unit's GPU / CPU clocks and temperatures, in a small strip over the app while it is open (drag it out of the way) |

### Connections

Everything the app talks to outside the car. **All are off by default except the web companion**,
which only answers on your own network. Five cards show live status at a glance; **tap one** to
configure that connection on its own page.

| Connection | What it does |
|---|---|
| **ABRP** | Sends a live telemetry snapshot (SoC, speed, power, GPS) to ABRP servers via the Link Generic API, using your user token |
| **MQTT** | Publishes full telemetry JSON at a configurable interval to a broker you specify (host, port, topic, credentials), plus a summary of each finished trip and charging session on their own topics (see [HOME_ASSISTANT.md](HOME_ASSISTANT.md)) |
| **Web Companion** | The companion's on/off switch, port and PIN, and every address it can be reached at |
| **Tailscale** | Puts the car on your private network so the web companion and ADB work from anywhere |
| **Telegram** | Links your own bot — used for backups, notifications, diagnostics and trip exports |

ABRP and MQTT each have a **Test** action and show a last-sync timestamp. Disabling any of them has
no effect on local trip recording or the dashboard.

### Preferences

| Card | What's inside |
|---|---|
| **Appearance** | Theme (System / Light / Dark / Neon *Pro*), dashboard layout (Classic / Cards *Pro* / Essentials *Pro*), music controls in the top bar (on / off) and their lyrics (off until you allow them); then the chosen layout's own settings. Classic: range chart side (Left / Right), vehicle cards (full width: One column / Two columns), dashboard icons & animations — off moves the icons into the top bar and lowers CPU use on older firmware. Essentials: trip side (Left / Right; the picture of your car takes the other side), float the trip card over other apps |
| **Language & units** | App language (overrides the head unit's for this app only), metric or imperial. The web companion and the exported HTML pages follow the same units, whichever unit the car itself is set to; CSV and JSON exports are always metric |
| **Trip recording** | Engine-off trip timeout (default 3 minutes), ask before auto-stopping, end the trip after a set time in P (off by default; not on DiLink 5), minimum trip distance (shorter trips are discarded; 0 keeps every trip) |
| **Battery and range estimate** | SoC source (dashboard **Panel** percentage or the **BMS** reading), the **range estimate** window (last 10 / 100 / 500 km of driving), and the cell-imbalance alert *(Pro)* |
| **Costs** | Electricity tariff (price per kWh, an optional DC price, and currency) |
| **Goals & personal bests** | Opens the Goals screen |

### Pro

The unlock card, and what each Pro feature does. See the website or the in-app card for how to get a
code.

### About & FAQ

- App version, and **Download update** / **Install now** when a new version is out
- In-app FAQ covering common DiLink behaviour, autostart survival, and charging-session caveats
- Disclaimer

---

## Backup & Restore

### Local backup

`Settings → App → Backup & Restore`

Backups are stored in `Download/BydTripStats/` on the car's internal storage, as compressed
`.db.gz` files with a small settings file beside each one. Restore reads both `.db.gz` and older
`.db` backups. With Pro, **Backup to SD card** writes to a removable card as well, which survives an
app uninstall.

### Telegram backup

Connect a private Telegram bot for remote personal backups. This is optional.

Setup: link the bot once in **Settings → Connections**, alongside MQTT and ABRP — paste the token from @BotFather and the app finds your chat ID itself. Backups then live in **Settings → App → Backup & Restore**, where you can send one manually or set a schedule (daily / weekly / monthly).

The same bot carries **notifications** if you want them (Connections → Telegram Notifications): a summary after each drive, a note when a charge finishes, and the Pro cell-imbalance alert. Each has its own switch and all are off until you turn them on. On DiLink 5, trip summaries are sent only when you end the trip yourself with **Stop** — the car closes the app at switch-off, so the app can't announce a trip it only finishes later.

**Note:** When enabled, your database backup is sent to Telegram's servers as a file attachment to your bot. It is compressed, **not encrypted** — anyone with access to that chat can read your trip history. If you prefer to keep data entirely off third-party servers, use local or SD-card backup instead.

Telegram lets a bot download files of at most **20 MB**, so restoring from the in-app Telegram list only works for backups up to that size. A larger one: save it from the chat on your phone, upload it to *Backups (Download)* in the web companion's **Files** tab, and restore it from the backup list.

---

## Web companion

The app runs a small web server so you can look at your data from a phone or laptop on the same
Wi-Fi. It is **on by default**. **Settings → Connections → Web Companion** shows its PIN and every
address it answers on — open one in a browser and enter the PIN.

It opens on **Car**: the car as it is now (below). It shows your trips and charging history, a **notification feed** (the bell in the header: trip
summaries, finished charges, the Pro cell-imbalance alert — it works with no Telegram bot at all; delete one with its **✕**, or empty the list with **Clear all**),
the **battery history** chart and a **Files** tab (both below). Away from home, use
[Tailscale](#remote-access-tailscale).

**Trips** and **Charging** open on a summary of a period — **Today**, **7 days**, **30 days**,
**90 days** or **All time**, or your own **From** and **To** dates with the calendar button — with a chart of distance (or energy added) per hour, day, week or month; tap a bar to jump
to that day in the list. Dates opens on the period you were looking at, so change either day from there;
both days count, and the next visit opens on the period you picked before them. The list below is grouped by day with each day's totals. A trip's
efficiency is green when it used noticeably less energy than your average for the period (on
**Today**, your 7-day average), amber when it used noticeably more. Sort by tapping a column heading (on a phone, the **Date** control),
show only your **Favourites**, or narrow the list with the filter button. On a wide screen a tap on a
row shows its details beside the list, odometer included; **Open trip** (or a double-click) opens the
map and charts. On a phone a tap opens the trip straight away, the tabs sit at the bottom of the
screen, and the trip's map comes after its charts, so swiping scrolls the page rather than the map.

**CSV** (beside Filters; on a phone, beside the title) saves the trips or charging sessions listed, as they're filtered and
sorted, as a spreadsheet file named after their days (`trips_2026-08-01_2026-08-31.csv`). A trip's
page and the Trip 1 / Trip 2 page have **Export**: the route as **GPX** (Strava, Komoot, OsmAnd) or
**KML** (Google Earth), the readings (or a row per drive) as **CSV** or **JSON**, or the **web page**
the app's *Save as HTML* makes. The car makes these files with the app's own Export, so they are the
same files; Export needs the car, so it isn't there for a backup opened with Load DB, while CSV is.

**Load DB** opens a backup file (`.db` or `.db.gz`) in the browser instead of the car's data.

**Car** shows the car without being in it, each figure as the car last read it: the battery level
and range, on / charging / parked (and since when), the 12 V battery, the battery's temperature and
state of health, the tyre pressures (in the unit chosen in the app) and temperatures, the outside and
cabin temperature, the odometer and total discharge, and a map with where it is (**Open in Maps**
finds it). A figure more than 10 minutes older than the rest has its time beside it. Below are
**Trip 1** and **Trip 2**: their totals, with an **estimated cost** once a price is set in the app,
how they stop, a drive under way, and **Open** for every drive on one map, each drive with its own cost. On a phone these maps sit at the bottom too. The page asks the car again every minute while it is open and keeps the last
answer on the phone, so when the car stops answering it shows what it said last, and when. It can't
ask in the background: open it before the car goes to sleep (on DiLink-5 that is within minutes of
switching off; on DiLink-3 with **Always On** and the Wi-Fi keepalive it stays reachable for hours).
Opened at the Tailscale (https) address it shows that copy even with the car out of reach; at the
home-network address the page needs the car to load.

---

## Battery history in the web companion

The battery button beside the notification bell shows the car's battery level as last read (at most
a minute old while the app runs, with a ⚡ while it charges; a page showing a backup shows where its
newest trip or charge ended) and the odometer. It opens the same **48-hour HV / 12V chart** as the dashboard card: **12V** on the left axis, **SoC** on the right, charging periods shaded green, and
Latest / Min / Max / Δ above it along with the current HV pack voltage.

Gaps in the line are stretches where the app wasn't running, so nothing was sampled. On a DiLink-3
with **Always On** and the parked **Wi-Fi keepalive** enabled the trace is continuous, which is what
makes it useful for watching the 12V overnight from somewhere else — over
[Tailscale](#remote-access-tailscale), from anywhere.

---

## Getting files off the car (web companion → Files)

The web companion has a **Files** tab, so backups, exports and the diagnostics log can be pulled off
the head unit onto whatever device you are holding — no cable, no file manager on the car.

Open the companion (**Settings → Connections → Web Companion** shows the address), enter the PIN, and
pick **Files**. These folders may be listed:

| Folder | What's in it |
|---|---|
| **App files** | The diagnostics log (`diag.log`) and HTML trip exports |
| **Backups (Download)** | What *Save to Download* writes — `Download/BydTripStats/` |
| **Screenshots** | Screenshots taken on the head unit — `Download/Screenshots/` |
| **Backups (SD card)** | The card's `BydTripStats/` folder, if a card is inserted |
| **Dashcam (SD card)** | The car's dashcam recordings — the card's `Recorder/` folder, newest first |
| **Dashcam (internal)** | Emergency-braking and airbag clips the car keeps on internal storage — `Recorder/` |
| **Automatic backups** | The rolling copies the app keeps itself — **read-only** |

Backups, screenshots and dashcam recordings list the newest first; *App files* lists by name.

- **Download** saves the file to your device.
- **View** opens text files — `diag.log` above all — in the browser without downloading first, and
  shows screenshots full-size.
- **Upload** copies a file from your device into the folder you're in: a database backup to restore,
  for example. It is not available in *Automatic backups*.
- **Delete** removes a file after asking you to confirm. Files only, never folders, and not in
  *Automatic backups* — the app prunes those itself. The dashcam clip still being recorded can't be
  deleted either.

The car records its normal dashcam footage only with an SD card in. Without one, all it keeps is the
last few emergency-braking and airbag clips. A five-minute recording is about 150–180 MB, so fetch it
over Wi-Fi if you can. Recordings download; they don't play in the companion.

Over [Tailscale](#remote-access-tailscale) this works from anywhere, which makes fetching a
diagnostics log something you can do without going out to the car.

**What it does not do:** it is not a browser for the whole head unit. Only the folders above are
listed, and everything is behind the companion's PIN — the companion also answers on the car's Wi-Fi,
and a database backup is your complete trip history. For wider access, use ADB.

---

## Remote access (Tailscale)

The web companion and ADB normally work only on your home network. Putting the car on a
[Tailscale](https://tailscale.com) network makes both reachable from anywhere — over mobile data,
including while the car is turned off — without exposing anything to the internet or opening ports on
your router. It is optional and off until you set it up.

You do **not** install the Tailscale app on the head unit. The app carries the Tailscale daemon and
runs it itself, using the same one-time ADB authorisation that instant telemetry uses.

**Setup — the easy way, nothing to type**

1. Create a free account at [tailscale.com](https://tailscale.com), and install Tailscale on your
   phone or laptop signed into that account.
2. In the car: **Settings → Connections → Tailscale → Sign in with your phone**.
3. A **QR code** appears. Scan it with your phone's camera and approve the sign-in in the browser it
   opens. That's it — the car joins your network, and you never type anything on the car screen.

The sign-in waits patiently, so you can leave the screen while you do it. If sunlight makes the QR
unreadable, the same link is printed underneath it.

**Other ways in** (under *Other ways to sign in*)

- **Type the key from your computer.** Generate an auth key in the console (**Settings → Keys**,
  leave *Ephemeral* off), tap the Auth key box on the car so it has focus, then from your computer:
  `adb shell input text "tskey-auth-…"`. You already have ADB set up, since Tailscale needs the same
  authorisation.
- **Paste an auth key** directly into the field, if you have some way to get it onto the car's
  clipboard.

The app then shows the car's address, e.g. `100.99.138.80`, with the two things you can do with it:

```
http://100.99.138.80:8888      # the web companion, from anywhere
adb connect 100.99.138.80:5555 # ADB, from anywhere
```

The address is **stable** — it stays the same across reboots and across switching between Wi-Fi and
mobile data.

**A broker on your tailnet**

If your MQTT broker runs on a machine that is also on your tailnet (Home Assistant with the
Tailscale add-on, say), enter it in **Settings → Connections → MQTT** by its **100.x address** or
its **full Tailscale name** (`homeassistant.tail1234.ts.net`). The car then connects to it through
Tailscale, from anywhere, mobile data included. A short name such as `homeassistant` is not sent
through Tailscale, because the app can't tell it apart from a name on your home network.

**Encrypting it (optional)**

Turn on **Serve over HTTPS** and the Tailscale daemon terminates TLS itself, using a real
certificate for the car's Tailscale name. The companion then answers at
`https://<car>.<tailnet>.ts.net/` instead of an `http://` address, so the browser stops calling it
insecure — and features browsers only allow on a secure page start working, notifications and
copy-to-clipboard among them.

Two one-time settings are needed first, in the Tailscale admin console. They apply to your whole
network, not just the car, and both are free:

1. On your phone or computer, open [login.tailscale.com/admin/dns](https://login.tailscale.com/admin/dns).
2. **MagicDNS** — check it is on. Confusingly, it is **on** when the button reads
   *"Disable MagicDNS…"* — that button would turn it off, so leave it alone. If you see
   *"Enable MagicDNS…"* instead, click it.
3. **HTTPS Certificates** — click *"Enable HTTPS…"* and confirm.
4. Back in the car: **Settings → Connections → Tailscale → Serve over HTTPS**. Nothing needs
   restarting.
5. Open the `https://` address the app now shows — **exactly as shown, with no `:8888` on the end**.
   The encrypted address uses the standard HTTPS port; only the `http://` addresses need a port.
   The first load takes a few seconds while the certificate is issued, then it is instant.

Enabling HTTPS exposes nothing to the internet — the certificate just proves the car is who it says
it is, to devices already on your network. Only the `.ts.net` name is encrypted: a certificate
cannot be issued for a bare `100.x` address, so that one and the Wi-Fi address stay `http://`.

**Three things to set once, in the Tailscale admin console**

- **Disable key expiry** for the car (Machines → your car → ⋯ → *Disable key expiry*). Otherwise it
  silently drops off your network after about six months, and only a trip to the car can fix it.
- **Do not set an exit node** on the car — that would route its ABRP, MQTT and Telegram traffic
  through someone else's internet connection.
- **Do not enable Funnel** — that would publish the web companion on the public internet, behind
  nothing but its PIN.

**DiLink-5:** the car force-stops every app when you switch off, so remote access stops when the car
does and comes back when the car next wakes. While the car is on it works normally.

---

## External Data: What Leaves the Car

By default, **nothing leaves the car**. The following are opt-in only:

- **Telegram backup** — a compressed (not encrypted) database file sent to your own private Telegram bot when you configure it and trigger a backup
- **Telegram notifications** — a short text card (trip summary, charge finished, battery alert) sent to that same bot, only for the events you switch on
- **MQTT** — live telemetry JSON published to a broker you specify, at the interval you set, and a summary of each finished trip and charging session
- **ABRP** — live telemetry snapshot sent to ABRP using the token you provide
- **Tailscale** — once you sign the car in, it joins your own private network; traffic goes to your devices (end-to-end encrypted) and sign-in to Tailscale's servers, and nothing is exposed publicly
- **Lyrics** — once you allow them, and only while you have them open: the title, artist and length of the track that's playing, with the app's name and version, sent to the free community service LRCLIB. No trip or car data
- **Email via QR code** — when you tap it on Vehicle Compatibility or App Diagnostics, that report or log is uploaded to a temporary file host so you can email its link; the link expires after 24 hours
- **Update checks** — the app can check for new APK releases; this is the only network call made without explicit user setup

The **web companion** is on by default, but it only *answers* browsers on your own network (or your
tailnet) that know its PIN — it never sends anything out.

---

## Autostart / Survival

The car's **Disable Autostart** app lists apps the car won't let start by themselves. While BYD Trip Stats is switched on there, the car blocks the app from starting by itself whenever it isn't already running, so it only runs once you open it. To fix it:

1. Open the car's **Disable Autostart** app
2. Find **BYD Trip Stats**
3. Switch its entry **OFF**
4. Open BYD Trip Stats once

No reboot is needed. The change works straight away.

**Important:** on DiLink 3, every install and update switches the app back on in that list. After each update the app reminds you and opens the screen for you.

The app uses a foreground telemetry service, wake lock, Wi-Fi lock, boot receiver, and a watchdog worker — but survival still depends on the OEM system behaviour. With the one-time ADB authorisation, a small background helper also brings the app back after the car has stopped it.

**DiLink 3, Always On: restarts while parked.** BYD restarts the head unit of a parked, switched-off car about once a day. A head unit that starts with the car off won't let the usual start-up signal start any app, so the app (and remote access over Tailscale) used to stay down until you next switched the car on. In **Always On** the app now holds *Notification access* (granted through its ADB connection), because Android starts an app with a notification listener at every boot — so it comes back within about a minute. The app never reads, stores or sends notifications: the listener exists to be started, and the same access lets the dashboard's music controls see which player is playing. Deep Sleep withdraws the access, since that mode is meant to stay dark while parked. This also needs BYD Trip Stats switched **off** in *Disable Autostart*, as above.

---

## What Is Direct and What Is Derived

### Read directly from the car

- SoC
- Charging power
- Speed
- Gear
- Odometer
- HV / 12V voltage
- Motor RPM (front / rear)
- Cell voltage min/max
- Tyre pressures
- Battery temperatures
- Most trip and charging telemetry

### Calculated by the app

- Estimated SoH
- Range projection
- Trip costs
- Energy breakdown (rolling, aero, gradient, other losses)
- Battery temperature midpoint when only cell min/max exists
- Analytics, averages, goals, seasonal summary

---

## Known Caveats

- **Estimated SoH** is not yet confirmed as a direct BMS SoH source on all firmware builds
- **Cabin temperature** may be blank — the app avoids showing HVAC setpoints as if they were real cabin air readings
- **HVAC power** is not quantified separately in the energy breakdown — DiLink does not broadcast reliable real-time compressor power
- **Overnight charging capture** depends on whether DiLink keeps the app alive during sleep

---

## Tips

- Re-check Autostart after every app update
- The range estimate's window (tap the **Range** tile, or Settings → Preferences → Battery and range estimate) trades reaction for steadiness: **10 km** follows the road you're on (a motorway stretch shows within minutes), **500 km** barely moves within a drive and reflects the season you're driving in
- Use the **SoC x-axis** mode in the charging Power + SoC chart for DC taper analysis
- Use **Heatmaps** to spot correlations — e.g. speed vs consumption to find your car's efficiency sweet spot
- Use the **Seasonal Analysis** view after your first winter to see the real cold-weather efficiency penalty
- Use **Trip Comparison** on your regular commute routes to track consistency over time
