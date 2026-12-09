# QQRegions — Wiki

> ### Язык / Language
>
> | [Русский](README.md) | [**English**](README.en.md) | [Português](README.pt.md) | [Deutsch](README.de.md) | [中文](README.zh.md) | [한국어](README.ko.md) |
> |:-:|:-:|:-:|:-:|:-:|:-:|

> Powerful region management on top of **WorldGuard** for **Paper / Leaf (api 26.2)** servers.

```
/region ...   /territory ...   /tr ...   /rg ...   /private ...   /zone ...
```

The plugin covers the entire land-claiming cycle on a server: interactive
selection, creating and deleting regions, a flags menu, border highlighting,
member management, a sell/rent market, a flags and extensions shop,
clan raids — and the whole localization in a single file.

---

## Table of Contents

- [1. Requirements and installation](#1-requirements-and-installation)
- [2. Quick start](#2-quick-start)
- [3. Commands](#3-commands)
- [4. Permissions](#4-permissions)
- [5. Placeholders](#5-placeholders)
- [6. Menus](#6-menus)
- [7. Configuration](#7-configuration)
- [8. Advanced setup](#8-advanced-setup)
- [9. FAQ and troubleshooting](#9-faq-and-troubleshooting)
- [10. Screenshot map](#10-screenshot-map)
- [11. GIF animation map](#11-gif-animation-map)

---

## 1. Requirements and installation

### 1.1 Requirements

| Dependency | Type | What for |
|---|---|---|
| [WorldGuard](https://dev.bukkit.org/projects/worldguard) | **required** | the regions core |
| Vault + an economy plugin (EssentialsX, CMI…) | soft | market and shop |
| PlaceholderAPI | soft | `%qqregions_*%` and any `%…%` inside menus |
| JustTeams | soft | clan raids |
| LuckPerms | soft | selection permission templates |
| WorldGuardExtraFlagsPlus | soft | extra flags / placeholders |

The plugin works without the soft dependencies: an unavailable mechanic
simply replies to the player with the corresponding message from `lang.yml`.

### 1.2 Installation

1. Install **WorldGuard** (required).
2. Drop `QQRegions.jar` into `plugins/`.
3. Restart the server — `config.yml`, `lang.yml`, `replace.yml`, `shop.yml`,
   `menus/*.yml` are created (and `data.yml` on the first action).
4. Configure the plugin and run `/region reload`.

### 1.3 First run

After the first run, in the plugin's folder:

| File | Purpose |
|---|---|
| `config.yml` | all plugin settings |
| `lang.yml` | all text for player/admin/console (a single plugin language) |
| `replace.yml` | translation of "raw" flag values (yes/no, allow/deny) |
| `shop.yml` | the shop: flag prices, "+area" and "+region" packs |
| `data.yml` | player purchases, offers, rentals (created automatically) |
| `menus/*.yml` | all GUIs: info, flags, players, playerconfirm, market, marketconfirm, flagshop, blocks, myflags, help, etc. |

### 1.4 Aliases

The command name and aliases are set in `config.yml`:

```yaml
command:
  name: "region"
  aliases:
    - "territory"
    - "tr"
    - "rg"
    - "private"
    - "zone"
```

Aliases are picked up on `/region reload` without restarting the server.
Everywhere below, `/region` means any alias.

---

## 2. Quick start

### Step 1. Selection

```text
/region select
```

The player is given hotbar buttons: **"Create region"**, **"Points (LMB=1,
RMB=2)"**, **"Axe (//pos1|2)"**, **"Select area"**, **"Cancel"**.
Button slots are configured in `config.yml`
(`interactive.buttons.<id>.slot`; `slot: -1` hides a button). The session
saves the player's inventory and restores it on exit.

![Interactive selection](docs/screenshots/02.png)

- **LMB / RMB** with the button item in hand — run the button's action
  (both in the air and on a block);
- **"Points" button** — quickly set both points via the crosshair (up to
  1000 blocks, `interactive.select-point-max-distance`), otherwise at the
  player's position; **LMB — point 1, RMB — point 2** (like `//hpos1|2`);
- **"Axe" button** — set a point on the block clicked (a block adjacent to
  the player); **LMB — point 1, RMB — point 2** (like `//pos1|2`);
- **LMB / RMB** with an empty hand — switch the active point (1 or 2);
- **mouse wheel or keys 4/6** — move the point (in select mode the selected
  slot is always held at the center — `interactive.select-center-slot`, so
  hotbar key switching works just like the wheel);
- **Shift + wheel** — movement at ×`wheel-shift-speed`;
- **Shift + LMB** — confirm the selection.

During the session, commands from `interactive.blocked-commands` are
blocked (by default `ah`, `sell`, `shop`, `baltop`) — protection against
"throwing out" the buttons via an auction/shop.

Names and descriptions of buttons, panels and any items support
**MiniMessage**: gradients (`<gradient:#55ffff:#ff55ff>`), `<rainbow>`,
`<color:#RRGGBB>`; a bare `#RRGGBB` directly in text is also colored.

### Step 2. Creating a region

```text
/region create <name>
```

After confirming the selection, the plugin will ask for a name in chat
(`cancel` — cancel, the selection is kept). The name is validated:

- against `region-name.regex` (default `[A-Za-zА-Яа-я0-9_-]{3,32}`);
- against banned regions from `restrictions.banned-regions`;
- against the `regions.max-regions` limit + purchased "+region" packs.

![Entering a region name](docs/screenshots/04.png)

### Selecting via WorldEdit/FAWE (for admins)

An admin with `qqregions.admin` (or `qqregions.bypass.external-tools`)
permission can select an area with a regular WorldEdit/FAWE axe — and
QQRegions picks up that selection:

- **points** — the first axe click = point 1, the second = point 2 (exactly
  like the "Points" LMB/RMB button in `/region select`);
- **highlighting** — the area outline and markers for both points are drawn
  immediately, just like with `/region select pos1|pos2`;
- **commands** `//pos1`, `//pos2`, `//hpos1`, `//hpos2`, `//chunk`,
  `//expand`, `//contract`, `//outset`, `//inset`, `//shift` — after each of
  these the selection and highlight in QQRegions are updated;
- **`/region create <name>`** — creates a region from the WorldEdit/FAWE
  selection, no separate `/wg rg claim` command needed.

Synchronization is instant: an axe click or a command is processed on the
next tick. Additionally, once every `compat.worldedit.import-interval-ticks`
ticks (default 20 = one second), the plugin re-checks the selection, in
case it changed outside of events.

Regular players (without bypass) cannot use WE commands: they are
intercepted and get a "Try `/rg select …`" hint.

**What exactly gets intercepted** is configured in `config.yml`, section
`compat.worldedit`:

| Key | What it does |
|---|---|
| `override-commands` | `false` — intercept nothing |
| `command-overrides` | your own list of commands (`//wand`, `//w`, `/wand`, …); write them with any number of slashes — `//expand`, `/expand` and `expand` are equivalent |
| `built-in-overrides` | `true` (default) — additionally intercept the built-in WE/FAWE list: `//expand`, `//contract`, `//outset`, `//inset`, `//shift`, `//chunk`, `//pos1`, `//pos2`, `//hpos1`, `//hpos2`, `//sel`, `//deselect`, `//gsel`, `//set`, `//replace`, `//walls`, `//outline`, `//smooth`, `//move`, `//stack`, `//regen`, `//undo`, `//redo`, `//copy`, `//cut`, `//paste`, `//rotate`, `//flip`; `false` — intercept **only** your own list |

Admins (`qqregions.admin`, `qqregions.bypass.external-tools`) run these
commands as usual — interception doesn't touch them.

### Step 3. Flags and members

```text
/region flags <region>     — flags menu (LMB — on/off/default, RMB — group)
/region add <nick> <region> — grant a member
/region add owner <nick> <region>
```

A flag is shown to a player only with the `qqregions.flags.use.<flag>`
permission (an admin sees everything; the legacy `qqregions.flags.<flag>`
permission is also accepted). A flag bought in the shop is shown to the
owner without needing the permission.

### Step 4. Border highlighting

```text
/region visible <region> [particles|blocks|territory]
/region visible off        — hide all highlights
```

Highlighting can be bound to a region through the `territory-visible` flag
(in the flags menu): when a player enters the region the borders light up
by themselves and fade after `highlight.region-hide-seconds`. The region
timeout is independent from selections (`interactive.view-hide-after`).
A player's own regions (owner/member) within `highlight.auto-show-radius`
are highlighted the same way — **only** with the `territory-visible: allow`
flag.

![Region border highlighting](docs/screenshots/07.png)

### Step 5. Market and shop

```text
/region market                — market menu
/region market flags          — flags shop
/region market blocks         — extensions (area, "+region")
/region sell <amount> [region] — list a region for sale (public listing)
/region rent <amount> <time> [region] — list for rent (public listing)
/region buy [region]          — buy a region from a public listing
/region tenant [region]       — rent from a public listing
```

---

## 3. Commands

The full list is also available in-game: `/region help` (text output) or
the **"Help"** button in the menu (all templates).

### 3.1 Selection

| Command | Description |
|---|---|
| `/region select` | Interactive mode (hotbar buttons) |
| `/region select pos <1\|2>` | Set a point at the player's position |
| `/region select point <1\|2>` | Synonym for `pos` |
| `/region select max` | The maximum area allowed by the template, around the player |
| `/region select chunk [N]` | Select an area of N chunks (default — the template's limit) |
| `/region select expand [side] <N>` | Expand by N blocks (or `-N` — shrink) |
| `/region select outset <N> [h\|v]` | Expand in all directions (h — horizontal, v — vertical) |
| `/region select view <nick>` | View another player's selection |

**Sides** for `expand`: `north`, `south`, `east`, `west`, `up`, `down`.

The result of command-based selections is visible: a status bar at the end
of `select`, plus `interactive.command-selection-view` highlighting and
auto-hide via `command-selection-hide-after`.

### 3.2 Regions

| Command | Description |
|---|---|
| `/region create <name>` | Create a region from the current selection |
| `/region delete [name]` | Delete your region (or the one you're standing in) |
| `/region info [name]` | Open the region info menu |
| `/region flags [name]` | Open the region flags menu |
| `/region gps <territory> [player] [1s\|1m\|1h\|1d\|1w] [-s]` | GPS to a territory (boss bar/compass with an arrow), with a timer; `-s` — no chat messages |
| `/region gps <x> <y> <z> [world] [player] [time] [-s]` | GPS to given coordinates |
| `/region gps off [player]` | Turn off GPS |
| `/region reload` | Reload all configs (+ aliases, + language) |
| `/region open <shop\|market> [player] -s` | **Hidden** admin command (see below) |

### 3.1a Hidden `/region open` command (for DeluxeMenus etc.)

`/region open <shop|market> [player] -s` opens the flag/block shop menu
(`shop`) or the market menu (`market`) for a player (yourself, if no name is
given) — with **zero** feedback in chat or console, whatever happens
(success, player offline, no permission, etc.). The `-s` flag is
**mandatory** — without it the command does nothing and says nothing. It
works from both console and in-game, and requires `qqregions.admin`.

The command is deliberately **not advertised**: it's absent from
`/region help` and from tab-completion (`/region <Tab>` won't suggest it).
This is intentional — the command exists purely so a DeluxeMenus (or any
other menu plugin) button can silently open QQRegions' shop/market for a
player, without the command's own existence hinting to players that such a
button exists. If you want to expose this to players, don't mention the
command itself — just wire a DeluxeMenus button to run
`[console] region open shop %player_name% -s`.

### 3.2a GPS to a territory

```text
/region gps <territory>                 — navigate yourself (qqregions.gps permission)
/region gps <territory> 10m             — same, but GPS turns off by itself after 10 minutes
/region gps 100 64 -200 [world]         — GPS to coordinates (world defaults to the player's)
/region gps <territory> <player> [1h]   — set GPS for another player (qqregions.gps.other or qqregions.admin)
/region gps <territory> [player] 1h -s  — silent mode: no chat messages (for scripts); -s goes last
/region gps off [player]                — turn off GPS (yourself / a player)
```

Time: `30s`, `5m`, `2h`, `1d`, `1w`, can be combined (`1h30m`). Without a
time value, `gps.default-duration` from `config.yml` is used. The console
can run the variant with a player nickname. GPS leads to the nearest point
of the territory's border (or to the given coordinates) and stops when the
player is closer than `gps.arrive-radius` (16 blocks = one chunk, by
default; instantly if already inside the territory). Distance is measured
horizontally (X/Z), so "arrival" works for tall territories too.

The whole setting lives in `config.yml` → `gps`:

| Key | Value |
|---|---|
| `enabled` | enable/disable GPS |
| `type` | `BOSSBAR` — a boss bar; `COMPASS` — no boss bar, arrow text comes from `%qqregions_gps%` |
| `default-duration` | how long to show GPS if no time is given in the command (`30s`/`5m`/`2h`/`1d`/`1w`); `0` = unlimited |
| `arrive-radius` / `arrived-hold` | "arrival" radius to the target (16 blocks = a chunk, by default; for a territory — to its border) and how long to hold "You've arrived" before auto-turning-off (`4s`) |
| `block-flag` | the region flag that blocks GPS (`allow` = GPS disabled) — `gps-blocked` |
| `compass.text` / `compass.arrived-text` | text for `%qqregions_gps%` (COMPASS mode) |
| `bossbar.title` / `bossbar.arrived-title` | boss bar title (**fully configurable**) |
| `bossbar.color` / `bossbar.style` | color (`PINK`…`WHITE`) and style (`SOLID`, `SEGMENTED_10`…) |
| `bossbar.update-ticks` | how often to update the boss bar |
| `arrows.*` | arrow symbols: `forward`, `forward-right`, `right`, `back-right`, `back`, `back-left`, `left`, `forward-left`, `arrived` (⬆ ⬈ ⮕ ⬊ ⬇ ⬋ ⬅ ⬉ by default) |

Substitutions in texts: `{arrow}` `{distance}` `{distance-chunks}` `{chunks}`
`{blocks}` `{auto}` `{time}` `{region}` `{world}` `{x}` `{y}` `{z}` `{player}`
`{player_x}` `{player_y}` `{player_z}` `{player_world}`.

### 3.3 Members and owners

| Command | Description |
|---|---|
| `/region add <nick> [region]` | Add a player as a member |
| `/region add member <nick> [region]` | Same, explicitly |
| `/region add owner <nick> [region]` | Add as an owner |
| `/region remove <nick> [region]` | Remove a member |
| `/region remove owner <nick> [region]` | Remove an owner (the last one can't be removed) |

### 3.4 Highlighting

| Command | Description |
|---|---|
| `/region visible [name] [type]` | Show a region's borders |
| `/region visible off` | Hide all active highlights |
| `/region visible type [type]` | Default type (no argument — show the current one) |
| `/region visible self on\|off` | Personal "for me" highlighting: affects only the `territory-visible` flag (the command and menu always show it) |
| `/region visible true\|allow\|false\|deny [type] [region]` | The region's highlight flag |
| `/region view [name] [type]` | Temporarily show borders (without changing the flag) |

**Types:** `particles`, `blocks` (glowing displays), `territory` (an
outline following the terrain). For `particles`/`blocks` regions the
internal `outline.grid` works — squares on **all 6 faces** (top, bottom
and the four sides); a player's selection draws **only 12 edges** (exactly
as before, no rings or grid — see `outline.rings`/`grid`, which only apply
to region highlighting). `territory` + `blocks` — only a fence made of the
specified blocks.

### 3.5 Market (Vault)

| Command | Description |
|---|---|
| `/region market` | Market menu: listings, search, sorting |
| `/region market flags` | Flags shop |
| `/region market blocks` | Extensions: area packs and "+region" |
| `/region sell <amount> [region]` | List a region for sale — **public listing** (anyone buys instantly) |
| `/region sell <nick> <amount> [region]` | Offer a purchase to a specific player (private offer) |
| `/region rent <amount> <time> [region]` | List a region for rent — **public listing** (anyone rents instantly) |
| `/region rent <nick> <amount> <time> [region]` | Offer a rental to a specific player |
| `/region rent dur <minutes> [region]` | How long the rental listing lasts (default — `market.list-duration-minutes`) |
| `/region buy [region]` | Buy a region from a public listing |
| `/region tenant [region]` | Rent a region from a public listing |
| `/region sell\|rent\|buy\|tenant accept\|decline\|cancel <id>` | Accept/decline/cancel an offer or a listing |
| `/region market myflags` | Purchased flags menu |

**Rental time:** `30` (minutes), `2h` (hours), `7d` (days), `1w` (weeks),
`1m` (months), `1y` (years). Default — 1 week.

**Public listings** are accepted by any player except the seller/owner.
If auto-renew is enabled (`market.rent.auto-rent`, the auto-renew button in
the market menu), once the rental ends the listing reappears on the market
for `list-duration-minutes`.

### 3.6 Clan raids (JustTeams)

| Command | Description |
|---|---|
| `/region raid [region]` | Start a raid (the "Raid" button in the info menu is only available to outsiders) |

---

## 4. Permissions

Basic permissions are granted to everyone automatically; service and
`bypass` ones — to operators only.

| Permission | Default | Description |
|---|---|---|
| `qqregions.use` | `true` | Basic access to commands |
| `qqregions.create` | `true` | Creating regions |
| `qqregions.delete` | `true` | Deleting regions |
| `qqregions.select` | `true` | Selection |
| `qqregions.info` | `true` | Region information |
| `qqregions.manage` | `true` | Managing members/owners |
| `qqregions.flags` | `true` | Flags menu |
| `qqregions.visible` | `true` | Border highlighting |
| `qqregions.market` | `true` | Market (sell/rent/buy/tenant/market) |
| `qqregions.raid` | `true` | Clan raids (JustTeams) |
| `qqregions.reload` | `op` | Reloading configs |
| `qqregions.admin` | `op` | Full access, including other players' regions |
| `qqregions.bypass.selection-limits` | `op` | Ignore template `max-blocks`/`min-blocks` |
| `qqregions.bypass.disabled-worlds` | `op` | Works in worlds from `disabled-worlds` |
| `qqregions.bypass.banned-regions` | `op` | Works with `banned-regions` |
| `qqregions.region.view` | `op` | Permission to view regions (checked by `%qqregions_region_viewing%`; the node changes in `placeholders.viewing-permission`) |
| `qqregions.gps` | `true` | GPS to a territory (`/region gps`) |
| `qqregions.gps.other` | `op` | GPS for another player (`/region gps <region> <player>`) |

`qqregions.admin` includes: `reload`, `create`, `delete`, `select`,
`info`, `manage`, `flags`, `visible`, `market`, `raid`.

Additionally, the flags menu uses a dynamic permission
**`qqregions.flags.use.<flag>`** (e.g. `qqregions.flags.use.pvp`): it
shows the flag in the flags menu **and in the flags shop** and allows
changing/buying it. The `qqregions.admin` permission sees/changes/buys
everything. The simple approach — grant the `qqregions.flags.use.*`
privilege (e.g. to a LuckPerms player group): the player then gets access
to all flags. The legacy `qqregions.flags.<flag>` permission is also
accepted (for compatibility).

An example of such a paid flag is **`teleport-owners`** (shop, §6.6):
purchasing it grants the `qqregions.flags.use.teleport-owners` permission
automatically, but the flag itself on the region stays `deny` until the
owner manually turns it on (allow) in the flags menu (§6.2) — without
that, the "Teleport" button in the info menu (§6.1) won't let a regular
owner teleport.

**Template groups (`config.yml` → `flag-groups`)** — granting flags in a
"bundle": a player with the `qqregions.flags.group.<name>` permission
automatically gets all the flags listed in that group (see/change/buy).
Multiple groups are combined; `["*"]` in the list = all flags. Works
alongside individual `qqregions.flags.use.<flag>` grants.

> Example with groups: give the "newcomers" group `qqregions.flags.group.newbie`
> (configured as `pvp`, `build`), and the "veterans" group
> `qqregions.flags.group.veteran` (a wider list) — newcomers will only see
> their own set in the shop and flags menu, veterans — theirs; a shared
> permission can be added individually via `qqregions.flags.use.<flag>`.

> Note: the `bypass.*` and `admin` pairs are handy to grant to specific
> LuckPerms groups (see the templates section).

---

## 5. Placeholders

The plugin supports two kinds of placeholders:

1. **Internal** — `{name}` — substituted by the plugin in `lang.yml`,
   `menus/*.yml`, `config.yml` texts and raid notifications.
2. **External PAPI** — `%qqregions_*%` — from QQRegions' own expansion, as
   well as any public ones (e.g. `%vault_eco_balance%`).

### 5.1 Common to menus

`{region}` `{world}` `{player}` `{role}` `{page}` `{pages}`

### 5.2 By context

| Context | Placeholders |
|---|---|
| Info menu | `{owners}` `{members}` `{type}` `{area}` `{volume}` `{priority}` `{status}` `{my-regions}` `{max-regions}` `{max-blocks}` |
| Flags menu | `{flag}` `{flag-name}` `{flag-value}` `{flag-value-label}` `{flag-raw}` `{group}` `{group-label}` `{groups-list}` `{flag-group}` `{flag-group-label}` `{flag-with-group}` `{next-state}` |
| Players menu | `{player}` `{role}` `{role-ru}` `{player-id}` |
| Player search | `{ps-group}` `{ps-balance}` `{ps-balance-symbol}` `{ps-regions}` `{ps-max}` `{ps-clan}` `{ps-sort-list}` |
| Confirmation (playerconfirm) | `{pc-player}` `{pc-role}` `{pc-action}` `{pc-balance}` `{pc-balance-symbol}` `{pc-clan}` `{pc-regions}` `{pc-reg-owner}` `{pc-reg-member}` `{pc-max}` |
| Territory picker | `{rp-world}` `{rp-type}` `{rp-people}` `{rp-area}` `{rp-dist}` `{rp-sort-list}` |
| Market menu | `{market-type}` `{market-region}` `{market-world}` `{market-price}` `{market-price-symbol}` `{market-who}` `{market-owner}` `{market-status}` |
| Market hologram (market-holo) | `{owner}` (seller/owner nick) `{price}` `{price-symbol}` `{nick}` `{time}` `{region}` |
| Flags shop | `{flag-name}` `{flag}` `{price}` `{price-symbol}` |
| Extensions shop | `{pack-name}` `{name}` `{pack-amount}` `{price}` `{price-symbol}` |
| Info menu (raid button) | `{raid-clan}` `{raid-balance}` `{raid-balance-symbol}` `{raid-online}` `{raid-total}` `{raid-in-region}` `{raid-needed}` |
| Selection boss bar | `{current}` `{max}` `{percent}` `{player}` `{value-color}` |
| Extra info action bar | `{height-top}` `{height-bottom}` `{conflict}` `{conflict-regions}` `{conflict-count}` `{current}` `{max}` `{percent}` `{player}` |
| Raid (bars/notifications) | `{region}` `{world}` `{clan}` `{count}` `{total}` `{thief}` `{time}` `{percent}` `{player}` |

> All money placeholders (`{price}`, `{market-price}`, `{raid-balance}`,
> `{ps-balance}`, `{pc-balance}`) return **a number only** (formatted per
> `market.economy`). Add the currency symbol separately — each one has a
> `-symbol` sibling: `{price} {price-symbol}`, etc. If `-symbol` is absent
> from the template, the number is shown without a symbol.

### 5.3 External PAPI placeholders `%qqregions_*%`

The expansion registers itself automatically if PlaceholderAPI is
installed. It can be fully disabled via `placeholders.enabled` in
`config.yml`; list separators (`owners-separator`, `members-separator`,
`owned-separator`, `membered-separator`) are in the same `placeholders`
section. Also there: `placeholders.parse-nested` (expand nested PAPI
placeholders `{...}`/`%...%` inside arguments, `true` by default) and
`placeholders.viewing-permission` (the permission for
`%qqregions_region_viewing%`, default `qqregions.region.view`).

**Selection**

| Placeholder | Value |
|---|---|
| `%qqregions_selection_active%` | `yes`/`no` — whether a selection exists |
| `%qqregions_selection_blocks%` | blocks in the selection |
| `%qqregions_selection_max_blocks%` | the template limit (or ∞ with bypass) |
| `%qqregions_selection_min_blocks%` | the minimum size |
| `%qqregions_selection_chunks%` | the template's chunk limit |
| `%qqregions_selection_percent%` | percent of the limit (0–100) |
| `%qqregions_selection_over_limit%` | `yes`/`no` |
| `%qqregions_selection_below_min%` | `yes`/`no` |
| `%qqregions_selection_conflict%` | `yes`/`no` — overlaps another player's regions |
| `%qqregions_selection_conflict_count%` | number of other players' regions |
| `%qqregions_selection_conflict_regions%` | their ids, comma-separated |
| `%qqregions_selection_height_top%` | blocks to the upper border |
| `%qqregions_selection_height_bottom%` | blocks to the lower border |
| `%qqregions_selection_pos1_x/y/z%` | coordinates of the first point (as set) |
| `%qqregions_selection_pos2_x/y/z%` | coordinates of the second point |
| `%qqregions_selection_size%` | alias of `selection_blocks` — blocks in the selection |
| `%qqregions_selection_pos1%` / `%qqregions_selection_pos2%` | the whole point: `100, 64, 200` |
| `%qqregions_selection_pos1_x,y,z%` | the point in its own format: comma |
| `%qqregions_selection_pos1_x;y;z%` | same — semicolon |
| `%qqregions_selection_pos1_x.y.z%` | same — dot |
| `%qqregions_selection_pos1_x y z%` | same — space |
| `%qqregions_selection_pos2_x,y,z%` | the second point in any of the formats above |
| `%qqregions_selection_pos2_<region>_x,y,z%` | region corners: `pos1` — the minimum one, `pos2` — the maximum one |

**Region context**

Any "regional" placeholder can be targeted at a specific territory:
`%qqregions_region_<context>_<field>%`, where the context is
`world:territory` (`world:spawn`), just a name (`spawn` — the player's
world) or a nested placeholder (`{worldguard_region_name}`). Nested
placeholders are expanded if `placeholders.parse-nested` is enabled in
`config.yml`.

| Placeholder | Value |
|---|---|
| `%qqregions_region_<region>_flags%` | all of the region's flags: `flag:value, ...` |
| `%qqregions_region_<region>_flag_<number>%` | the Nth flag alphabetically: `pvp:deny` |
| `%qqregions_region_<region>_flags_<number>%` | same (alias) |
| `%qqregions_region_<region>_flag_name_<number>%` | only the name of the Nth flag |
| `%qqregions_region_<region>_flag_value_<number>%` | only the value of the Nth flag |
| `%qqregions_region_<region>_flag_count%` | how many flags are set |
| `%qqregions_region_<region>_flag_<number>_r:pvp,build-allow%` | the Nth flag from the list, **excluding** the listed ones (comma-separated) |
| `%qqregions_region_<region>_flags_r:pvp,build-allow%` | the whole flag list excluding the listed ones |
| `%qqregions_region_<region>_owners%` | the region's owners |
| `%qqregions_region_<region>_owner_<number>%` | the Nth owner |
| `%qqregions_region_<region>_owners_count%` | number of owners |
| `%qqregions_region_<region>_members%` | the region's members |
| `%qqregions_region_<region>_member_<number>%` | the Nth member |
| `%qqregions_region_<region>_members_count%` | number of members |
| `%qqregions_region_<region>_size%` | region volume in blocks |
| `%qqregions_region_<region>_role%` | the player's role in this region: `OWNER`/`MEMBER`/`NONE` |
| `%qqregions_region_<region>_owner_is%` | `yes`/`no` — the player is an owner of this region |
| `%qqregions_region_<region>_owner_is_<nick>%` | `yes`/`no` — the given player is an owner |
| `%qqregions_region_<region>_member_is%` | `yes`/`no` — the player is a member of this region |
| `%qqregions_region_<region>_member_is_<nick>%` | `yes`/`no` — the given player is a member |
| `%qqregions_region_<region>_has_player%` | `yes`/`no` — the player is standing inside the region |
| `%qqregions_region_<region>_has_player_<nick>%` | `yes`/`no` — the given player is inside the region |
| `%qqregions_region_<region>_role_<nick>%` | the given player's role in the region |
| `%qqregions_region_<region>_players_count%` | how many players are online inside the region |
| `%qqregions_region_<region>_players%` | names of players online inside the region |
| `%qqregions_region_<region>_expelled%` | who was last expelled from the region |
| `%qqregions_region_<region>_name%` / `_world%` | the region's id and world |
| `%qqregions_region_<region>_for_sale%` / `_for_rent%` | `yes`/`no` — is for sale/rent |
| `%qqregions_region_<region>_price%` | the active offer's price |

Examples for DeluxeMenus/MythicMobs/CMI:

```
%qqregions_region_{worldguard_region_name}_flags%
%qqregions_region_spawn_flag_1_r:pvp,build-allow%
%qqregions_region_world:spawn_has_player_AllF1RE%
%qqregions_selection_pos2_{region_name}_x,y,z%
```

**Regions and economy**

| Placeholder | Value |
|---|---|
| `%qqregions_region_current%` | id of the region the player is standing in |
| `%qqregions_region_flags%` | flags set on the region: `flag:value, ...` |
| `%qqregions_region_flag_<flag>%` | the value of a specific flag (empty if not set) |
| `%qqregions_region_flag_<number>%` | the Nth flag of the current region: `pvp:deny` |
| `%qqregions_region_flags_<number>%` | same (alias) |
| `%qqregions_region_owners%` | names of the current region's owners |
| `%qqregions_region_members%` | names of members (excluding owners) of the current region |
| `%qqregions_region_owner_is%` | `yes`/`no` — the player owns the current region |
| `%qqregions_region_member_is%` | `yes`/`no` — the player is a member (owners count too) of the current region |
| `%qqregions_region_role%` | role in the current region: `OWNER` / `MEMBER` / `NONE` |
| `%qqregions_region_size%` | the current region's volume in blocks |
| `%qqregions_region_viewing%` | `yes`/`no` — whether the player has view permission (`placeholders.viewing-permission`) |
| `%qqregions_region_expelled%` | who was last expelled from the current region |
| `%qqregions_region_players_count%` | how many players are online inside the current region |
| `%qqregions_region_owners_count%` / `%qqregions_region_members_count%` | number of owners / members |
| `%qqregions_region_owned%` | regions where the player is an owner (alias `player_owned_regions`) |
| `%qqregions_region_owned_<number>%` | the Nth such region |
| `%qqregions_region_membed%` / `%qqregions_region_membered%` | regions where the player is a member (alias `player_membered_regions`) |
| `%qqregions_region_membed_<number>%` / `%qqregions_region_membered_<number>%` | the Nth such region |
| `%qqregions_region_price_<world:region>%` | the active offer's price (`0` if none); number only, no currency symbol |
| `%qqregions_region_for_sale_<world:region>%` | `yes`/`no` — is for sale |
| `%qqregions_region_for_rent_<world:region>%` | `yes`/`no` — is for rent |
| `%qqregions_region_owner_<world:region>%` | the region's owner |
| `%qqregions_region_rent_time_<world:region>%` | the region's rental term |
| `%qqregions_player_owned_regions%` | regions where the player is an owner (an admin — all of them), comma-separated |
| `%qqregions_player_owned_count%` | their count |
| `%qqregions_player_owned_regions_<number>%` | the Nth such region |
| `%qqregions_player_membered_regions%` | regions where the player is a member (not an owner), comma-separated |
| `%qqregions_player_membered_count%` | their count |
| `%qqregions_player_membered_regions_<number>%` | the Nth such region |
| `%qqregions_eco_balance%` | formatted balance — **a number only** (no currency symbol) |
| `%qqregions_eco_balance_symbol%` | the currency symbol from `market.economy.symbol` (empty if it's disabled) |
| `%qqregions_eco_balance_raw%` | the "raw" balance |
| `%qqregions_eco_has_<amount>%` | `yes`/`no` — whether the player has enough funds |
| `%qqregions_market_listings%` | number of active listings |

**Nearby regions**

Horizontal (2D) distance from the player's point to the region's border;
0 if the player is standing inside. Regions from
`restrictions.banned-regions` are not counted in the lists and totals.

| Placeholder | Value |
|---|---|
| `%qqregions_nearby_region%` | id of the nearest region (empty if none) |
| `%qqregions_nearby_region_distance%` | distance to the nearest region, in blocks |
| `%qqregions_nearby_region_count%` | number of regions within a 100-block radius |
| `%qqregions_nearby_region_count_<radius>%` | same, with an explicit radius |

**Raids**

| Placeholder | Value |
|---|---|
| `%qqregions_raid_active%` | `yes`/`no` — whether a raid is in progress |
| `%qqregions_raid_state%` | `idle` / `capturing` / `thief` / `cooldown` |
| `%qqregions_raid_region%` / `%qqregions_raid_world%` | the raid's region and world |
| `%qqregions_raid_clan%` / `%qqregions_raid_thief%` | the clan and the "thief" |
| `%qqregions_raid_count%` / `%qqregions_raid_players%` / `%qqregions_raid_total%` | number of attackers |
| `%qqregions_raid_remaining%` / `%qqregions_raid_time%` | seconds left in the phase |
| `%qqregions_raid_cooldown%` | the region's cooldown in seconds |

> Any third-party `%…%` can be written into menu texts — they're resolved
> for the specific player (an example with each player's balance is in
> `menus/players.yml`). In an owner's menu, the owner player's buttons are
> resolved against that specific player, not the one who opened the menu.

---

## 6. Menus

GUIs are built from `menus/*.yml`. Each menu can have several **templates**
by player role (`role-required`) and priority:

| Role | Who it fits |
|---|---|
| `owner` | the region's owner |
| `member` | the region's member |
| `other` | an outsider |
| (empty) | anyone |

Each template defines: a title, size, fill panels, static buttons (with
`lore`, a click command, an optional `permission` and `tooltip: false` —
hides the hover tooltip for a specific button; on `fill`, the
`tooltip: false` key hides the tooltip for the background too), dynamic
slots and pagination. Dynamic buttons are built in code (WorldGuard flags,
region players, market offers, purchases) and laid out according to
`slots`/`menu-slots`.

**Button pseudo-commands:**

| Pseudo-command | Action |
|---|---|
| `@page:prev` / `@page:next` | page navigation |
| `@menu:<name>` | open another menu (info, flags, players, market, flagshop, blocks, myflags, help) |
| `@back` | return to the previous menu |
| `@teleport` | teleport to the center of the region |
| `@highlight` | highlight the region's borders |
| `@flag:<name>:<allow\|deny\|default>` | toggle a flag (`default` = unset, like `/rg flag -r`) |
| `@flag-search` / `@market-search` | search flags / search the market |
| `@region-filter` | search by territory name right in the "Territory" menu (filters the list) |
| `@mrsort` / `@mrrole` | sorting / filtering by role in the "Territory" menu |
| `@sort` | change the market sorting |
| `@add:owner` / `@add:member` | add a player (nick input in chat) |
| `@player-del:<uuid\|nick>:owner\|member` | remove a player |
| `@pf:all\|owners\|members` | filter the players list |
| `@raid:start` | start a raid |
| `@region-info-or-pick` | "My territory": info if inside a region, otherwise — territory picker |
| `@region-delete` | confirmed territory deletion (WG) |
| `@select` | start interactive selection ("Create territory" from the main menu) |
| `@ps-sort` | cycle the player search sort (A-Z/Z-A/balance/regions±/distance±) |
| `@rpsort` | cycle the territory picker sort (closest/farthest/A-Z/Z-A/people±/area±) |
| `@rinfo:<world>:<region>` | open info for a specific region |
| `@menu:help` | open help |
| `@menu:main` | return to the main menu (the "Return to main menu" button in the info menu, slot 0) |
| `message!<text>` | a message to the player without the plugin prefix |
| `gMessage!<text>` | a message to everyone on the server |
| `title:<stay>:<substay>:<fade>!<text>` | a title with timings in ticks (without `:…!` — defaults to 20/40/20) |
| `title!<text>` | a title (20/40/20) |
| `actionbar:<ticks>!<text>` | an action bar for N ticks (no number — 60 ticks) |
| `sound!<sound> [volume] [pitch]` / `gSound!…` | a sound for the player / for everyone |
| `asConsole!<command>` / `asPlayer!<command>` | run as console / as the player |
| `delay:<ticks>!<action>` | run an action after a delay |
| `close` | close the menu |

All action types (except `close`) are available not only to menu buttons,
but also to `commands`/`allow-cmds`/`deny-cmds` of shop products
(`shop.yml`) and raid notifications (`config.yml` →
`raid.notify.*.commands`).

### 6.0a "Territory" menu

Opened by `/region list` and the "Territory" button in the main menu.
Shows territories of the player's **current world** (except banned ones
from `restrictions.banned-regions`), one button per region, colored by
role (`region-list.owner-color/member-color/other-color`).

Top-row buttons:

- **"Role"** (`@mrrole`) — all / owned only / membership only;
- **"Sort"** (`@mrsort`) — closest → farthest → **A-Z** → **Z-A** →
  **А-Я** → **Я-А** → "digits/symbols first" → biggest (by area);
- **"Search"** (`@region-filter`) — click and enter a query in chat: the
  list is filtered **by name** in place. Searches by Latin letters, digits
  and symbols (`_ -` etc.), case-insensitive, a space = any number of
  spaces. Cyrillic search is **off by default** (`config.yml` →
  `search.cyrillic`, because territory names follow `region-name.regex` =
  `[A-Za-z0-9_-]`). An empty query or `cancel` clears the filter.

### 6.1 Region info menu
Opened by `/region info`. Merged info buttons: **Region** (world, type,
status, area, volume, priority, role + for owner/member, the player's
limits `{my-regions}/{max-regions}` and `{max-blocks}`; `∞` with no
limit/admin permission) and **Players** (owners + members). Slot 0 has the
**"Return to main menu"** button (`@menu:main`): it's added automatically
to the default `menus/info.yml` on install, and inserted automatically by
the code into customized files too (only if slot 0 is free). The owner
gets a row of buttons: **Flags**, **Players**, **Teleport**,
**Highlight**, **Market**, **Delete**
(goes to the confirmation menu), and **Raid** — only for an outsider
(`role-required: other`, the `qqregions.raid` permission), with clan lore
`{raid-clan}` `{raid-balance}` `{raid-online}/{raid-total}`
`{raid-in-region}/{raid-needed}`. With `raid.enabled: false` the raid
button is fully hidden.

**Teleport.** Visible to all owners and admins (`qqregions.admin`), but
only teleports a regular owner if the paid `teleport-owners` flag has been
bought **and** manually turned on (allow) on the region (see §6.2 and
§6.6) — otherwise the player gets a refusal in the action bar
(`lang.menu.teleport-flag-required`). Admins always teleport, regardless
of the flag. The teleport itself isn't instant: with
`teleport-delay.enabled: true` (default) the player waits
`teleport-delay.seconds` seconds (10 by default) with a countdown shown in
the action bar, and this wait is cancelled on taking damage, hitting
someone, moving, dying, leaving the server, or being teleported by
something else — each reason is enabled/disabled separately in
`config.yml` → `teleport-delay.cancel.*` (see §7.1 and §8.2a). The landing
spot is a safe point near the center of the region (not in the air, not
in lava/water, not inside a block).

![Region info menu](docs/screenshots/01.png)

### 6.1a Delete confirmation

Opened by the "Delete territory" button from the owner's info menu.
**Yes, delete** (`@menu:confirmdelete` → `@region-delete`, deletes the
region via WG) / **Cancel** (`@back` — back to info).

### 6.1b Territory picker menu

The "My territory" button in the main menu: if the player is inside a
region — straight to info; otherwise — a picker across all regions in all
worlds. Each region has lore (world/type/players/area/distance), clicking
it opens info. The `@rpsort` sort cycles: closest → farthest → A-Z → Z-A →
by people count (asc/desc) → by area (asc/desc); the current mode is
highlighted green in the "Sort" button's lore.

The **"Create territory"** button (slot 31 of the main menu, `@select`)
starts interactive selection — like `/region select` with no arguments:
the menu closes, and the "Points" (LMB — point 1, RMB — point 2), "Axe"
(on a block, like `//pos1|2`), "Select with wheel", "Create" (name input)
and "Cancel" buttons are placed on the hotbar.

### 6.2 Flags menu

Opened by `/region flags`. Dynamic buttons — one per WorldGuard flag
(excluding those in `ignore-flags`). Names come from `config.yml`
(`flags-names`), values — from `replace.yml`. LMB cycles values: on → off
→ **default** (unset, falls back to the WorldGuard default, like
`/rg flag -r`) → on; RMB — change the **group**
(all/members/owners/nonmembers/nonowners). When a flag is shown without
its own value, the button shows "not set" and a 3rd click removes the
flag.

A flag is shown to a player only with permission for it:
`qqregions.flags.use.<flag>` (via LuckPerms or granted individually to the
player), legacy `qqregions.flags.<flag>`, or a template group
`qqregions.flags.group.<name>` from `config.yml` → `flag-groups`. An
admin/op sees everything. Flags bought in the shop are always visible.

**Search and sorting** (buttons in the top row of the flags menu):

- **"Search flags"** (a book, slot 4) — click, then a query in chat.
  Searches by the English name (`pvp`, `teleport-on-exit`) and by the
  Russian translation from `replace.yml`/`config.yml` (`флаги` →
  `flags-names`), case-insensitive; a space in the query = any number of
  spaces. An empty query or `cancel` clears the filter and returns to the
  menu.
- **"Sort"** (slot 5) — cycles through modes: **A-Z** (by English name) →
  **А-Я** (by translation) → **Z-A** → **Я-А**. The current mode and the
  list of modes are shown in the button's tooltip.

**Flags with a value (input).** Not all flags are simple on/off: string,
set, and numeric flags (`allowed-cmds`, `deny-message`, `spawn`, etc.) have
their value entered by the player. For such flags, **LMB** opens a chat
input — WorldGuard itself parses the value (just like
`/rg flag <flag> <value>`), so set-type flags accept several
comma-separated values (`/gamemode creative, /time set day`), and an
invalid value is rejected with an error. **RMB** still changes the flag's
group, as before.

**Groups (region groups)** work exactly as in WorldGuard: the group is
written to the region separately (`<flag>-group`), the value — next to it
(`<flag>`); if the flag's default group is selected, the group entry is
**removed** (as WG does), so no stray line appears in `regions.yml`. The
default group for `entry`/`exit` is `nonmembers`, for `spawn` — `members`
(also as in WG).

**Distance to a territory/coordinates**

| Placeholder | Value |
|---|---|
| `%qqregions_distance_<territory>_blocks%` | distance in blocks (integer) |
| `%qqregions_distance_<territory>_chunks%` | distance in chunks (integer) |
| `%qqregions_distance_<territory>_auto%` | in chunks if over 16 blocks, otherwise in blocks |
| `%qqregions_distance_<territory>_<player>_auto/blocks/chunks%` | same, but to the given player |
| `%qqregions_distance_<x,y,z[,world]>_auto/blocks/chunks%` | distance to coordinates |
| `%qqregions_nearby_region_count_<radius>%` | number of regions within the radius (blocks) |

Nested placeholders can be used:
`%qqregions_distance_{worldguard_region_name}_AllF1RE_auto%`,
`%qqregions_distance_testregion_{player_name}_blocks%`.

The output format is set right in the placeholder:

| Placeholder | Result |
|---|---|
| `..._auto` | an integer (blocks/chunks) |
| `..._auto_##.##` | a number formatted with `DecimalFormat` (e.g. `12.34`) |
| `..._auto_##.##_&dYou're here` | same + a suffix |
| `..._auto_default_&dYou're here` | an integer (or the suffix if the player is already there) |

Coordinates can come from nested placeholders:
`%qqregions_distance_{player_x},{player_y},{player_z},{player_world}_auto%`
(the plugin's own `{player_x}`/`{player_y}`/`{player_z}`/`{player_world}`
are supported out of the box, as are `{player_name}` and `{region_name}`).

**GPS**

| Placeholder | Value |
|---|---|
| `%qqregions_gps%` | arrow text (`compass.text`); empty if GPS isn't active |
| `%qqregions_gps_active%` | `yes`/`no` — whether GPS is running |
| `%qqregions_gps_time%` | seconds left on a timed GPS (empty without a timer) |
| `%qqregions_gps_distance%` | distance to the GPS target |
| `%qqregions_gps_region%` | the GPS target's name |
| `%qqregions_gps_target_x/y/z%` | the GPS target's coordinates |
| `%qqregions_gps_target_world%` | the GPS target's world |

![Flags menu](docs/screenshots/05.png)

### 6.3 Players menu

Dynamic buttons — owners (DIAMOND) and members (GOLD_INGOT). The
**+ Owner / + Member** buttons, "Remove members / remove owners" filters,
**Add players** (opens the player search menu). Managed by owners and
admins only.

### 6.3a Player search menu

The "Add players" button in the players menu. All players on the server:
online first, then offline, excluding yourself; player-skin heads. Each
head shows the selected add-group, balance (Vault), number of regions
(owner+member) and the player's maximum, and clan (JustTeams). LMB — add
to the selected group (with confirmation), RMB — remove (with
confirmation), Shift+LMB — change the add-group. Sorting via the "Sort"
button (slot 4): A-Z/Z-A/by balance/by region count (asc/desc)/by distance
(farther/closer). The last owner can't be removed. Adding/removing is
confirmed via the playerconfirm.yml menu.

![Players menu](docs/screenshots/06.png)

### 6.4 Market menu

A list of active listings (search, sorting: name → price → default).
Buttons: **Extensions**, **Flags shop**, **My flags**, **Help**. For each
listing:

- **yours** — LMB "auto-renew" (for rentals) / cancel, RMB — cancel;
  your own public rentals additionally get a **listing duration** button
  (`rent dur`);
- **someone else's** — LMB — instantly buy/rent (public) or accept
  (private offer).

![Market menu](docs/screenshots/08.png)

### 6.5 Flags shop

Flags for sale (every flag from the WorldGuard registry — including flags
from any other plugin, e.g. WGEFP — except those in `flags-menu.whitelist`
and `flags-menu.shop-ignore`), with prices from `shop.yml`. A player
**sees and can buy** a flag only with permission for it:
`qqregions.flags.use.<flag>` (individually or via a LuckPerms group) **or**
a template group `qqregions.flags.group.<name>` from `config.yml` →
`flag-groups` — without the permission, the flag isn't in the shop and
can't be bought; after it's granted, it appears. The legacy
`qqregions.flags.<flag>` permission is also accepted. An admin/op sees and
buys everything. Search works by name or by translation.

![Flags shop](docs/screenshots/09.png)

### 6.6 Extensions shop

Buttons are built from `shop.yml` and sorted by the `priority` field
(lower — earlier). **"+area"** packs (increase `max-blocks`, one-time) and
**"+region"** packs (increase the region limit, repeatable or capped by
`max-purchases`), plus custom `custom-items` products — a one-time grant
of permissions/commands after purchase (conditions, `allow-cmds`/
`deny-cmds`, see §7.2).

Every product has **`max-purchases`** (purchase limit; `<=0` = unlimited)
and **`bought-display`**: `HIDE` (default) — a bought, limit-exhausted
product disappears, and the remaining buttons shift forward; `RED_GLASS` —
it's replaced with red glass "&cname" with the lore "&7Already purchased".
The overall switch for flags is `shop.yml` → `flags.bought-display`
(HIDE | RED_GLASS).

Among the default `custom-items`: flag "hacks" (deny creeper explosion,
other explosions, TNT, fire spread, enderman griefing, lava/water flow,
mob spawning — each one charges money and, if the permission has already
been granted (through a LuckPerms rank), refunds it via `allow-cmds`,
otherwise grants the permission via `deny-cmds` — see §7.2 for this
scheme), and **"Teleport to Property"** (`flag-teleport-owners`, 200,000
coins, `max-purchases: 1`, `ENDER_PEARL` icon, bought = red glass): it
grants the `qqregions.flags.use.teleport-owners` permission, which the
owner then enables (allow) themselves on their region in the flags menu
(§6.2), so the "Teleport" button in the info menu (§6.1) works for them
too, not just for admins. For this product, `max-purchases: 1` by itself
already prevents charging twice (the purchase counter is checked BEFORE
the charge), so it doesn't need the charge-then-refund scheme — one
unconditional `commands` block.

![Extensions shop](docs/screenshots/10.png)

### 6.7 My flags

Only flags purchased by the player. Opening it with no purchases replies
with a message (in `lang.yml` → `shop.none-owned`).

![My flags](docs/screenshots/11.png)

### 6.8 Help menu

Static buttons with the plugin's commands, grouped by section (templates
`default` and `compact`).

![Help menu](docs/screenshots/13.png)

---

## 7. Configuration

### 7.1 config.yml

Main sections:

| Section | What it configures |
|---|---|
| `command` | command name and aliases |
| `restrictions` | `disabled-worlds`, `banned-regions` |
| `region-name` | validation `regex` and forced lowercase |
| `selection-templates` | selection permission templates (see section 8.1) |
| `interactive` | interactive select: wheel speed, buttons (material + hotbar slot), select-center-slot, blocked commands, `sync-worldedit`, `rebind-radius` (rebinding points on mode switch, farther — a full reset), view mode and auto-hide |
| `highlight` | region highlighting: type, `region-hide-seconds` (auto-hide timeout for a region's outline, independent of selections; legacy `auto-hide-seconds`/`show-seconds` as a fallback), cooldown, `hide-on-exit`/`show-on-exit`, `auto-show-radius` (own/foreign regions — only with the `territory-visible` flag), `territory` (fence + `ignore-blocks` + `fence-support` — support blocks for the fence, ice by default), `particles` |
| `outline` | common outline dotting: `max-gap` (point spacing of any line, e.g. 5), `max-points`, `rings` (rings by height), `grid` (squares on all 6 faces — regions only; a player's selection: 12 edges in the old style) |
| `particles` | selection particles |
| `bossbar` / `select-status` | selection status: boss bar/action bar, `normal/full/conflict` texts, extra info (`info.text`) |
| `guard` | protection from lag/high ping |
| `regions` | `max-regions` limit (0 = unlimited) |
| `flags-menu` | `whitelist` (free flags) and `shop-ignore` (not for sale) |
| `flags-names` | custom flag names |
| `flag-groups` | permission template groups for flags: the `qqregions.flags.group.<name>` permission unlocks the whole flag list at once (see section 4) |
| `menu-update` | menu auto-refresh: `ticks` (global redraw interval for open menus, default 20) and `debounce-after-click` (anti-autoclicker, OFF BY DEFAULT: when true, a button click delays the redraw by the menu's `update_interval`) |
| `placeholders` | PlaceholderAPI integration: `enabled` (toggle the `%qqregions_*%` expansion on/off), `owners-separator` / `members-separator` / `owned-separator` / `membered-separator` — separators for owner, member and player-region lists, `parse-nested` (expand nested `{...}`/`%...%` in arguments), `viewing-permission` (permission for `%qqregions_region_viewing%`) |
| `compat` | WorldEdit/FAWE compatibility: `block-worldedit-tools` (disarm WE tools for regular players), `command-overrides` (intercepted WE commands), `import-selection` / `import-permission` — importing an admin's WE selection, `import-interval-ticks` (how often to re-check the selection) |
| `search` | search in the "Territory" menu: `cyrillic` (search by Cyrillic text; off by default — territory names consist of Latin letters/digits/symbols) |
| `gps` | GPS to a territory: `enabled`, `type` (`BOSSBAR`/`COMPASS`), `block-flag` (the region flag that blocks GPS), compass and boss bar texts, boss bar color/style, arrow symbols |
| `market` | the market: `enabled`, `multiowner` (single/split), `commission` (server %), `offer-timeout-minutes` (private offer lifetime) and `offer-timeout-action` (RELIST — list publicly / CANCEL — withdraw), economy (symbol/grouping), rentals (`grant`, `charge`, `period-minutes`, `list-duration-minutes`, `auto-rent`), the listing sign hologram (`market-holo` — ONE floating hologram near the perimeter that "orbits" the region around the player and always faces them) |
| `raid` | raids: phases, charges, display, notify |

A highlighting example (outline + territory):

```yaml
highlight:
  type: PARTICLES            # PARTICLES | BLOCKS | TERRITORY
  region-hide-seconds: 60    # auto-hide timeout for a REGION's outline
  territory:
    ignore-blocks:           # blocks that TERRITORY treats as empty
      - BROWN_MUSHROOM
      - RED_MUSHROOM
      - TALL_GRASS
      - SHORT_GRASS
    display: BLOCKS          # PARTICLES | BLOCKS | LINE
    fence:                   # the "fence" (display: BLOCKS) and the line (display: LINE)
      material: OAK_PLANKS
      height: 1.0
      width: 0.3
      thickness: 0.3
      step: 1                # 1 = every border block, 2 = every other one...; corners always included
      radius-horizontal: 48  # only highlighted around the player (up to 128 = 8 chunks)
      radius-vertical: 32    # and by height (up to 128)
      move-recalc-blocks: 6  # recalculate when the player moves N blocks
      recalc-seconds: 10     # and at least once every N seconds
      along-offset: 0.0      # 0/0 = post sits exactly on the block
      across-offset: 0.0
      offset: 0.0
      glow: true
      line:                  # display: LINE — a line of DUST particles along the outer edge
        density: 2           # particles per block
        size: 0.8            # a bigger size = a longer-lived particle = less flicker
        lift: 0.05
        inset: 0.1           # shift inward into the region
        radius: 24
        max-particles: 800
        update-ticks: 5
        mode: STEADY         # STEADY — constant, PULSE — smooth fade in/out
        pulse-seconds: 3.0
        glow: { enabled: false, particle: GLOW, every: 3 }
        auto-seconds: 10     # after entering/leaving the region
        force-seconds: 30    # forced highlighting (menu, /region visible)
      owner:    { material: YELLOW_STAINED_GLASS, line-color: '#ffd700' }
      member:   { material: LIME_STAINED_GLASS,   line-color: '#32cd32' }
      foreign:  { material: WHITE_STAINED_GLASS,  line-color: '#ffffff' }

outline:                     # the common dotted outline (selection + regions)
  max-gap: 5                 # point spacing of any line (no more than 5 blocks)
  max-points: 3000           # the outline's point cap
  rings:
    enabled: true
    step: 8                  # a ring every 8 blocks of height
  grid:                      # squares on the top/bottom — regions ONLY
    enabled: true
    step: 25
```

### 7.2 shop.yml

```yaml
enabled: true
economy-enabled: true

flags:
  default-price: 1000
  # Whether to show bought flags as red glass (RED_GLASS) or hide them (HIDE).
  bought-display: HIDE
  prices:
    pvp: 500
    build: 800
    entry: 600

area-packs:
  big:
    name: "Large territory"
    blocks: 20000            # amount (also read as "amount"/"regions")
    price: 5000
    material: GOLD_INGOT
    priority: 0              # button order (lower — earlier)
    max-purchases: 1         # purchase limit (<=0 = repeatable)
    bought-display: HIDE     # RED_GLASS | HIDE

region-packs:
  extra1:
    name: "+1 region"
    regions: 1
    price: 1000
    priority: 10
    max-purchases: 0         # 0 = repeatable

custom-items:                # custom products (grant permissions/commands)
  vip:
    name: "VIP privilege"
    material: NETHER_STAR
    lore:
      - "&7Grants the VIP privilege"
    price: 5000
    max-purchases: 1
    bought-display: RED_GLASS
    priority: 20
    conditions:              # AND: all true -> allow-cmds, otherwise deny-cmds
      - "%vault_rank%==Default"
    commands:                # without conditions: commands run
      - "asConsole! lp user {player} parent add vip"
      - "message! &aVIP privilege activated!"
      - "sound! ENTITY_PLAYER_LEVELUP 1 1"
    allow-cmds:              # actions when the conditions are met
      - "message! &aPermissions granted"
    deny-cmds:
      - "message! &cCan't buy VIP twice."
```

**Common product fields** (`area-packs` / `region-packs` / `custom-items`):
`name`, `price` (0/negative = not for sale), `material`, `amount` (blocks/
regions/a number for the lore; `area` also reads `blocks`, `region` reads
`regions`), `max-purchases`, `bought-display`, `priority`, `conditions`,
`commands`, `allow-cmds`, `deny-cmds`, `lore` (custom-items only).

**Conditions** (`conditions`) — `placeholder operator value`: operators
`=` `!=` `>` `<` `>=` `<=` (numbers), string ones `<-` (contains), `!<-`,
`|-` (starts with), `!|-`, `-|` (ends with), `!-|`. Placeholders are
resolved by PlaceholderAPI for the buyer.

**Actions** (`commands`/`allow-cmds`/`deny-cmds`) support all the action
types (see the pseudo-command table in §6): `message!`, `gMessage!`,
`title!`/`title:…!`, `actionbar!`/`actionbar:N!`, `sound!`, `gSound!`,
`asConsole!`, `asPlayer!`, `delay:N!`. `{player}` → the buyer's nick.

**Why do the "hack" flags (creeper-explosion, mob-spawning, etc.) charge
the player first and only refund afterwards via `conditions` +
`allow-cmds`/`deny-cmds`, instead of simply checking ownership *before*
charging?** Because the `qqregions.flags.use.<flag>` permission these
items grant can also come from somewhere other than this shop — bundled
into a donor rank via LuckPerms, or granted by hand by an admin.
`max-purchases` only counts purchases made *in this shop*, so it can't see
those "external" sources and wouldn't protect a player who already has the
permission through a rank from being charged again. The "charge → check
`%luckperms_check_permission_...%` → refund via `allow-cmds` if it turns
out they already had it" pattern exists precisely for that case: the check
has to happen *after* the charge, because there was no other way to learn
"is this permission already granted from somewhere else" beforehand.

For items that are **never** granted any way except through this shop
(like the new `teleport-owners`, §6.6), this isn't needed:
`max-purchases: 1` is checked **before** the money is withdrawn (see
`ShopManager`), so the correct and sufficient approach for those is a
plain `commands` block with no `conditions`/`allow-cmds`/`deny-cmds` at
all — no risk of a double charge, ever. The existing 8 "hack" items were
deliberately left as-is (not migrated to `max-purchases`) so behavior
doesn't change for players who already hold those permissions via a
rank/manual grant; if on your server these specific permissions are
*only* ever granted through this shop, they can safely be simplified to
the same pattern used for `teleport-owners`.

Separately: `conditions` already support rich placeholder comparisons
(`%worldguard_region_name%==Spawn`, `%vault_balance%>=1000`,
`%player_name%!=AllF1RE`, etc. — via PlaceholderAPI and the operators
listed above), so the condition language itself didn't need extending.

### 7.3 replace.yml

Translates raw WorldGuard / WGEFP flag values into readable text:

```yaml
'%worldguard_region_has_flag_pvp%':
  - placeholder: 'yes'
    replacement: 'enabled'
  - placeholder: 'no'
    replacement: '&7disabled'
  - placeholder: 'ELSE'
    replacement: ''

flag-groups:
  - placeholder: 'all'
    replacement: 'everyone'
  - placeholder: 'ELSE'
    replacement: '{value}'

flag-values:
  - placeholder: 'allow'
    replacement: '&aenabled'
  - placeholder: 'deny'
    replacement: '&cdisabled'
  - placeholder: 'ELSE'
    replacement: '{value}'
```

`{value}` in `replacement` substitutes the original value.

### 7.4 lang.yml

All text shown to players. `&` colors, `&#RRGGBB`, a bare `#RRGGBB`
directly in text, and `{name}` placeholders are all supported.
**MiniMessage** is also supported: gradients
(`<gradient:#55ffff:#ff55ff>`), `<rainbow>`, `<color:#RRGGBB>`,
`<hover:...>`, `<click:...>`, etc. — in any item names/descriptions and in
messages. Strings with mini-markup are parsed by MiniMessage (legacy `&`
codes inside them are converted automatically), broken mini-strings don't
crash anything and fall back to plain legacy parsing.

**All color formats work the same way** — in `lang.yml`, in `menus/*.yml`
(button names/lore, window titles), in `config.yml`, and in GPS/boss bar
texts:

| Format | Example | Works |
|---|---|---|
| Legacy code | `&f`, `&c`, `&l` | yes |
| Legacy HEX | `&#FFFFFF`, `&x&F&F&F&F&F&F` | yes |
| Bare HEX in text | `#FFFFFFText` | yes |
| CMI wrapper | `{#FFFFFF}`, `{#FFFFFF>}` | yes |
| Square brackets | `[#FFFFFF]`, `[#lime]` | yes |
| Angle brackets | `<#FFFFFF>`, `<#lime>` | yes |
| MiniMessage | `<color:#FFFFFF>`, `<#FFFFFF>` | yes |
| Gradient | `<gradient:#55ffff:#ff55ff>Text</gradient>` | yes |
| Rainbow | `<rainbow>Text</rainbow>` | yes |

Colors from `config.yml` (e.g. `region-list.owner-color`) understand the
same formats as texts.

The special prefix **`actionbar:N!`** at the start of a translation sends
the text to the action bar for N seconds (with updates, without the
plugin prefix):

```yaml
prefix: "&8[&bQQRegions&8] "

guard:
  blocked: "actionbar:3!&cServer is under load — please wait."
```

The prefix works for **any** message the plugin outputs (commands, chat
prompts, menu click results, raid notifications): if the string starts
with `actionbar:N!`, the text goes to the action bar, otherwise — to chat.
The console always gets plain text.

In money templates, use the "number + symbol" placeholder pair
(`{price} {price-symbol}`, `{raid-balance} {raid-balance-symbol}`, etc.).
Detailed command syntax templates live in the `usage:` section (e.g. for
`/region help`), compact time keys are `menu.time-short-*`, "yes/no"
values in the selection status are `select-status.yes/no`. The file's
version is `config-version: 6`; when upgrading from an older version the
plugin only fills in **empty** values — templates missing from the old
`lang.yml` need to be approved manually (e.g. add `{price-symbol}` to
money messages, otherwise older versions keep showing the number without
a symbol).

### 7.5 data.yml

Automatic; don't edit it live:

```text
players.<UUID>.flags       — purchased flags
players.<UUID>.area-packs  — area packs
players.<UUID>.region-packs.<id> — number of "+region" packs
players.<UUID>.custom-items.<id> — number of custom product purchases
offers.*                   — market and rental offers
```

### 7.6 menus/*.yml

GUI layouts. Edits to buttons/texts/slots apply on `/region reload`.
Footer slots (45–53) of a menu never overlap `menu-slots` (10–43), so
duplicate buttons are impossible.

Every menu has `update_interval` (ticks) — how often an open menu
redraws (lore/prices/flags update live); `0` = disable that menu's
auto-refresh. The global default is `menu-update.ticks` in config.yml.
Button clicks redraw the menu immediately; the optional anti-autoclicker
`menu-update.debounce-after-click: true` (off by default) delays the
redraw of an open menu after a click by `update_interval` ticks —
navigation and button actions stay instant regardless.
Details are in `menus/MENU_EDITOR.md` §8.

---

## 8. Advanced setup

### 8.1 Selection permission templates

For each player, the template with the highest `priority` whose
`permission` **or** `placeholder` matches is selected:

```yaml
selection-templates:
  default:
    permission: ""            # empty = don't check
    placeholder: ""           # "%plasma_skill_power%>=60" or "true"/"false"
    priority: 1
    max-blocks: 10000
    min-blocks: 100
    chunks: 16
  vip:
    permission: "luckperms.vip"
    priority: 10
    max-blocks: 50000
    min-blocks: 200
    chunks: 32
```

The `placeholder` mechanism lets you grant limits based on any numeric
PAPI placeholder (`>=`, `>`, `<=`, `<`, `==`, or simply `true`/`false`).

### 8.2 Lag protection (guard)

Menu button clicks (and other mechanics) are cancelled if the server is
under load or the player's ping is high — protection against item
"duping" during lag:

```yaml
guard:
  enabled: true
  min-tps: 15.0
  max-ping: 5000
```

### 8.2a Teleport delay (teleport-delay)

Applies to the "Teleport" button in the info menu (§6.1) and to any other
delayed teleport in the plugin. If disabled (`enabled: false`), the
teleport is instant as before; all the settings below have no effect
then.

```yaml
teleport-delay:
  enabled: true
  seconds: 10                # how many seconds to wait before the teleport
  actionbar: '&eTeleporting in &f{seconds} &esec...'
  cancel-message: '&cTeleport cancelled.'
  cancel:
    on-damage: true        # took damage
    on-deal-damage: true   # hit someone
    on-move: true          # moved (a block X/Y/Z change; turning the camera doesn't count)
    on-quit: true          # left the server
    on-death: true         # died
    on-teleport: true      # teleported by something else (a warp, /tp, a plugin, etc.)
```

During the countdown the player sees an updating action bar
(`{seconds}` — how many seconds remain), and if any enabled cancel reason
triggers, they get the `cancel-message` and the teleport doesn't happen.
`/region reload` genuinely cancels every pending teleport (with a
message) rather than silently cutting the countdown off.

### 8.3 Raids (JustTeams)

```yaml
raid:
  enabled: false
  min-attackers: 2
  online-percent: 50
  capture-time: 60
  thief-time: 60
  cooldown-time: 300
  blacklist: []
  owners-offline-required: true
  abort-on-owner-online: true
  economy:
    enabled: false
    source: CLAN            # PLAYER — from the thief's balance (Vault), CLAN — from the clan bank
    percent: 10
  display:
    mode: ACTIONBAR         # BOSSBAR | ACTIONBAR | NONE
    text: "&cCapturing {region}: &f{time}&c sec • attackers &f{count}&c/&f{total}"
    thief-text: "&2Thief &f{thief}&2: &f{time}&2 sec"
  notify:
    start:
      message: "&8[&cClan&8] &f{clan} &cis attacking region &f{region}&7!"
      commands: []
```

Notifications support `asConsole!...` and `asPlayer!...` commands with
`{placeholder}` substitution.

### 8.4 Economy

Number formatting is configured in `market.economy`:

```yaml
market:
  economy:
    symbol: "$"
    symbol-position: AFTER     # AFTER = "1000 $", BEFORE = "$ 1000"
    decimal-places: 0
    grouping: true
    group-separator: ","
    decimal-separator: "."
  rent:
    grant: MEMBER              # MEMBER | OWNER
    charge: PERIOD             # ONCE | PERIOD (periodic charge)
    period-minutes: 1440
  list-duration-minutes: 10080 # public rental listing lifetime (7 days by default)
  auto-rent: true              # auto-renewal with auto-extension after the rental ends
  multiowner: single           # single — whole amount to the initiator; split — split evenly among all owners
  commission:
    enable: false              # server commission on sales/rentals
    rate: 0.01                 # share of the amount (0.01 = 1%, 0.05 = 5%). Deducted from the recipient
  offer-timeout-minutes: 60    # private offer lifetime (0 = unlimited)
  offer-timeout-action: RELIST # what to do when it expires: RELIST — list publicly; CANCEL — withdraw from the market
  market-holo:
    enabled: true              # ONE listing-sign hologram near the region's perimeter for the duration of the listing
    view-distance: 24          # radius (X/Z) within which the hologram guides the player along the border
    y-offset: 1.5              # offset relative to the PLAYER's Y level (0 — exactly at the player's Y, 1.5 ≈ face height)
    scale: 1.0                 # text size multiplier
    line-width: 200            # max line length in blocks
```

---

## 9. FAQ and troubleshooting

**The menu doesn't open / the command replies "menu not configured".**
Check the files in `menus/` and run `/region reload`. Individual menus can
be disabled by removing their `dynamic-*` / `purchased-*` sections — the
plugin will then offer a fallback.

**The market doesn't work.**
`market.enabled: true` + Vault installed + an economy plugin. Without
Vault the commands reply "economy (Vault) unavailable".

**The flags shop is empty.**
Flags are only sold if they are **not** in `flags-menu.whitelist` (those
are free) and not in `flags-menu.shop-ignore`. An empty `whitelist` means
"all flags are for sale".

**A purchased flag isn't visible in the menu.**
If you're the region's owner, the flag will appear without needing the
permission. For outsiders, a purchased flag doesn't grant rights to other
players' regions.

**I don't see the selection points.**
Check `particles.enabled: true` (or `interactive.view-mode: BLOCKS`) and
whether the world is disabled in `restrictions.disabled-worlds`.

**Highlighting doesn't trigger from the flag.**
The `territory-visible` flag must be `allow`, and it won't trigger more
often than `highlight.cooldown-seconds`. With `territory-visible: false`
the flag is registered, but entering doesn't highlight (the
`/region visible` command still works). A player's own regions within
`auto-show-radius` also only light up with the `allow` flag — without the
flag they don't light up either nearby or when entering a neighboring
region that has the flag. The outline fades by itself after
`highlight.region-hide-seconds` (independent of selection timeouts).

**The raid doesn't start.**
Check JustTeams (all attackers need a clan), `min-attackers`,
`online-percent`, the blacklist, and whether the owners are offline (if
`owners-offline-required: true`).

---

## 10. Screenshot map

Put screenshots into the **`docs/screenshots/`** folder named `01.png`,
`02.png`, … — they're already inserted into the wiki text by number.

| # | File | What should be in the screenshot | Where it's used |
|---|---|---|---|
| 01 | `01.png` | Region info menu (owner): description, Flags/Players/Market/Teleport/Highlight/Delete/Help buttons | §6.1 |
| 02 | `02.png` | Interactive selection: particles around the area, hotbar buttons (Create/Select/Reset/Cancel), active point | §2 Step 1 |
| 03 | `03.png` | Three selection status states: normal (white), max (red), conflict (yellow) | §5.2 / boss bar |
| 04 | `04.png` | Region name prompt in chat ("Enter the region name…") | §2 Step 2 |
| 05 | `05.png` | Flags menu: a grid of flags with icons, groups, pagination, `@flag-search` search | §6.2 |
| 06 | `06.png` | Players menu: diamond owners, ingot members, "+Owner/+Member" buttons, filters | §6.3 |
| 07 | `07.png` | Region border highlighting: edges + rings + grid (squares), or a TERRITORY fence along the terrain | §2 Step 4 |
| 08 | `08.png` | Market menu: listings, search, sorting, Extensions/Shop/My Flags buttons | §6.4 |
| 09 | `09.png` | Flags shop: flags for sale with prices | §6.5 |
| 10 | `10.png` | Extensions shop: "+area" and "+region" packs with prices | §6.6 |
| 11 | `11.png` | "My flags": purchased flags | §6.7 |
| 12 | `12.png` | Raid: action bar/boss bar "Capturing …" or a chat notification about start/abort | §3.6 / §8.3 |
| 13 | `13.png` | Help menu: Selection/Regions/Flags/Highlighting/Market/Raid sections | §6.8 |

> Tip: for menus, capture frames with a **dark** interface theme — with
> `&#000000` titles (as in the default `menus/*.yml`) panels and icons
> look more contrasty.

---

## 11. GIF animation map

Put GIF files into the **`docs/gifs/`** folder named `01.gif`, `02.gif`, …
and update the link in the text below. The picture should show
**motion** — calm screenshots already exist in section 10.

| # | File | What the GIF should show | Where to insert |
|---|---|---|---|
| 01 | `01.gif` | **Moving the selection area/point**: mouse wheel and keys 4/6 move the area along the look direction, the selected hotbar slot "sticks" to the center, LMB with an empty hand switches point 1↔2 | §2 Step 1 |
| 02 | `02.gif` | **Creating a region**: confirmed the selection → entered a name in chat → outline lights up + `/region visible` | §2 Step 2 / Step 4 |
| 03 | `03.gif` | **Highlighting on enter and exit**: entering a region with the `territory-visible` flag lights up the outline, it fades by itself after `region-hide-seconds`; with `show-on-exit` leaving also highlights | §2 Step 4 |
| 04 | `04.gif` | **TERRITORY fence following the terrain**: the "fence" runs along the top of a hill and under a cave ceiling; under a tree canopy it follows the trunk, on a glass roof — along the edge of the ground | §3.4 |
| 05 | `05.gif` | **Market**: the listing-sign hologram "orbits" the region's perimeter and always faces the player; LMB instantly buys/rents | §6.4 |
| 06 | `06.gif` | **Menu tooltips**: `tooltip: false` on a button — the hover window doesn't pop up, same for a dark-glass background; the remaining buttons show theirs | §6 |
| 07 | `07.gif` | **Raid**: action bar/boss bar "Capturing …", the thief phase, an abort due to `online-percent` | §8.3 |

> Record GIFs with OBS/ScreenToGif, 5–8 seconds each. Compress to ~1–2 MB
> (lower the FPS to 15 and the width to 480–640 px). Aim the camera at
> what's moving — otherwise the wiki text just gets a screenshot.

---
## GPS: LOCATOR
`gps.type: LOCATOR` shows the target as a marker in the locator (client
1.21.6+, requires PacketEvents). Settings: `gps.locator.enabled`, `color`
(#RRGGBB or a name), `style` (DEFAULT/BOWTIE). Without LOCATOR,
PacketEvents isn't used.
