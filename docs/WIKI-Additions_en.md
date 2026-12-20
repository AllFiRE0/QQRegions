# QQRegions - Wiki additions (English)

> Sections missing from the current Wiki / README, collected from the development log.
> Paste each section into the matching place (suggested location is in the heading).

---

## NEW PAGE: Diorama map integration  *(suggested: new section 12)*

QQRegions can show regions on the map of players who have the **Diorama** mod
(Fabric / NeoForge / Forge, Diorama 0.14+). It is built into the plugin: no bridge
plugin and no DioramaBridge dependency. It talks to the client directly over the
`diorama:share` plugin channel, namespace `qqregions`.

Without Diorama clients the module sends nothing. `diorama.enabled: false` disables it
completely; `/region reload` applies the change (overlays are removed, the channel is released).

### What is drawn

| Item | Details |
|---|---|
| Region overlays | Rectangles for cuboid regions, polygons for polygonal ones (up to 256 corners; more complex shapes fall back to the bounding rectangle). `global`, non-physical and banned regions are skipped. Up to 256 overlays per player. |
| Visibility rule | Same as `/region visible`: flag `territory-visible: allow` **and** its region group (`all/owners/members/nonmembers/nonowners`). |
| Colours | By the viewer's role: `owner` / `member` / `foreign` (configurable). |
| Hover label | One line, built **per player** at send time (so PAPI and role fields are correct for every viewer). |
| Manual highlight | The info-menu button and `/region visible` also show the region on the player's own map for `highlight.region-hide-seconds`, ignoring the flag group. Visible only to that player. |
| GPS target | The active QQRegions GPS target is drawn as a separate map marker. |
| Radar | Optional NPC filter (see below). Real players are always kept visible. |

### Configuration (`config.yml` → `diorama`)

```yaml
diorama:
  enabled: true
  refresh-seconds: 3        # minimum interval between updates per player
  max-regions: 256
  show-labels: true
  label-format: '%region% | %owners_short% | %members_short% | %size% | %pvp%'
  label-values:             # empty, separator, pvp-on, pvp-off, pvp-inherit, short-names
    short-names: 2
  worlds: []                # world filter
  colors:
    owner:   { fill: ..., fill-alpha: ..., outline: ..., outline-alpha: ..., priority: ... }
    member:  { ... }
    foreign: { ... }
  region-filter:
    enabled: true
    type: blacklist         # blacklist = hide listed | whitelist = show only listed
    regions: [global, spawn, jail, pvp, ...]   # IDs, case-insensitive
  npc-filter:
    enabled: true
    type: whitelist         # whitelist = only listed NPCs | blacklist = hide listed
    names: []               # empty whitelist = hide ALL NPCs
  highlight:
    shape: terrain          # terrain | markers
    # markers: spacing, y (auto|number), icon, color (auto|#RRGGBB), max (256), keep-fill
  gps-marker:
    enabled: true           # icon, color, text
```

(Exact defaults are in the `config.yml` shipped in the jar.)

### Label fields

One line, **64 characters max** (a Diorama protocol limit - no line breaks or colours).
Anything left in `%...%` after QQRegions' own fields is passed to PlaceholderAPI.

`%region% %world% %owners% %members% %owners_short% %members_short% %owner_count%
%member_count% %width% %length% %height% %size% %area% %volume% %pvp% %priority%
%type% %player% %uuid%`

- `%size%` - width x length in blocks (point 1 to point 2);
- `%area%` - horizontal area (polygons: shoelace formula);
- `%volume%` - total blocks inside the region (WorldGuard volume);
- `%pvp%` - the region's PvP flag (texts from `label-values`);
- `*_short` - first N names plus "+N" (`label-values.short-names`, default 2).

### Straight borders (`highlight.shape`)

- `terrain` - fill and outline follow the ground; because of the map's tilted camera
  the edges can look rounded.
- `markers` - a straight dotted line of point markers at one height (4 lines for a cuboid,
  the vertices for a polygon). Limited to 256 markers per player; if there are more, the
  step grows automatically.

### NPC filter

Builds a Diorama radar rule (`kind 13`, "only listed") from all **real online players**
plus the allowed names, so Citizens NPCs / fake players disappear from the map and radar.
The first time it runs, the plugin logs the NPCs it found - handy for copying names into
`names`. A packet-only NPC cannot be whitelisted (its UUID is unknown to the server).
Names are matched ignoring case and colour codes (`&`, `§`, hex).

### Known limits (need a Diorama client change, not QQRegions)

Multi-line / coloured labels, flat region outlines and fill, clickable buttons
("Teleport to region") and server-driven windows are not possible with the current protocol.
See `DIORAMA-FEATURE-REQUEST.md` for the upstream request. The server-side teleport check
(owner + bought and enabled `teleport-owners` flag) is already in place.

---

## ADD TO §3.2a GPS - extra options

```text
/region gps <territory|x y z [world]> [player] [time] [-s] [-c:<#RRGGBB|NAME>] [-msg[:text_with_underscores]]
/region gps stop [player] [-s]
```

| Option | Meaning |
|---|---|
| `-c:<#RRGGBB\|NAME>` | colour of the marker |
| `-msg[:text]` | your own action-bar text (underscores = spaces) |
| `stop [player] [-s]` | stop GPS (alias of `off`) |

Config (`gps`):

- `type: LOCATOR` - the target is a marker on the locator bar (client 1.21.6+). Needs
  **PacketEvents** (soft dependency, used via reflection; if its API is incompatible the
  locator disables itself with one warning and GPS keeps working). `gps.locator.{enabled,color,style,debug}`.
- `gps.arrived.{actionbar,title,chat,bossbar}` - arrival notifications (`enabled`, `text`, ...),
  independent of `type`.
- `gps.actionbar.{enabled,text}` - a permanent action bar ("distance to target").
- `{target}` - region name, or `gps.coords-symbol` for coordinates.
- `gps.arrive-radius` - arrival counts when the player is within a chunk (16) of the target
  (for territories - of its border).

Permissions: `qqregions.gps` - own territories and coordinates; `qqregions.gps.regions` -
other players' territories (tab-completion and command); `qqregions.gps.other` - GPS for another player.
Banned regions are never suggested.

---

## ADD TO §3.4 Highlighting - new settings

- **`highlight.manual-type`** (`PARTICLES` | `BLOCKS` | `TERRITORY` | `AUTO`, default `PARTICLES`):
  the type used by the info-menu "Highlight" button and by `/region view` without an
  explicit type. `PARTICLES`/`BLOCKS` draw a volumetric outline (visible for regions in the air);
  `TERRITORY` follows the terrain; `AUTO` = the player's own `/region visible type`.
- **`PARTICLES` now looks like `LINE`**: 12 edges on the **outer faces** of the border blocks,
  coloured by role (`fence.owner/member/foreign.line-color`), density/size/pulse/glow from
  `highlight.territory.fence.line.*`, drawn only within `fence.line.radius` of the player.
- **`LINE`** (`display: LINE`): follows the terrain surface, never below the region's lowest
  Y. If the region has no terrain inside (floor is air), the line is drawn on the region's
  bottom plane.
- **Selection conflicts** (`interactive.conflict-view`): `enabled: true`, `color: '#FF0000'`,
  `block: RED_CONCRETE`. Parts of the selection outline that lie inside another region turn
  red (BLOCKS mode). The action bar's `{conflict-*}` placeholders list **all** regions that
  block creation (own, member and foreign, including `banned-regions`). Admins may still
  create over them; they only see the warning.

---

## ADD TO §8 Advanced setup

### 8.5 Selection-session protection (`interactive.damage`)

While a player is in an interactive selection session their real inventory is stored, so
damage and teleports are handled explicitly. Old keys (`protect-from-damage`,
`cancel-session`) still work.

| Key | Effect |
|---|---|
| `cancel-causes` | Bukkit `DamageCause` list that **ends** the session. Empty = any cause. |
| `block-causes` | Causes that are **not applied** to a player in a session (`FALL`, `LAVA`, `FIRE`, `DROWNING`, `CACTUS`, `HOT_FLOOR`, `STARVATION`, `VOID`, ...). |
| `block-mob-damage` / `block-player-damage` | Incoming damage from mobs / players (projectiles included). Missing key = `protect-from-damage`. |
| `block-deal-player-damage` / `block-deal-mob-damage` | The player in a session cannot hurt players / mobs. |
| `mobs-ignore-player`, `mobs-ignore-radius` | Mobs stop targeting the player (re-checked once a second; targets are not "frozen" after the session). |
| `cancel-on-teleport` | A teleport ends the session **before** moving the player (inventory restored). The plugin's own delayed teleports are ignored. |
| `block-teleport` | Forbids ender pearls and chorus fruit during a session. Portals, `/spawn`, `/home`, plugin teleports are not blocked - use `interactive.blocked-commands` for commands. |

A session also ends on region creation, `/region select cancel`, repeated `/region select`,
death, kick, quit, world change, a disabled world, damage from `cancel-causes` and teleport.
Ending a session returns inventory/armor/off-hand and clears highlights and the WorldEdit selection.

New message key: `select.teleport-blocked`.

### 8.6 Automatic flags on creation (`region-flags-on-create`)

```yaml
region-flags-on-create:
  enabled: true
  flags:                       # flag:value[:group]
    - "creeper-explosion:deny"
    - "tnt:deny"
    - "other-explosion:deny"
    - "monsters-spawning:deny"
    - "territory-visible:allow:members"
```

Applied in one save when a region is created. Group: `all|members|owners|nonmembers|nonowners`.
Only state/boolean flags are supported; unknown names are skipped (a warning with `debug: true`).

### 8.7 `monsters-spawning` flag

A QQRegions flag (StateFlag, default `allow`, permission `qqregions.flags.use.monsters-spawning`).
`monsters-spawning-control` in `config.yml`:

| Key | Default | Meaning |
|---|---|---|
| `include-monsters` | `true` | apply to regular `Monster` entities |
| `deny-reasons` | `[NATURAL]` | `SpawnReason`s blocked when the flag is `deny` |
| `allow-reasons` | spawner, trial spawner, spawn egg, dispenser egg, command | never blocked |
| `extra-entity-types` | `[]` | extra `EntityType` names (e.g. `PHANTOM`) blocked by this flag |

### 8.8 Raids - clan currency, thief bar, timers

- `raid.clan-currency` (symbol and number format): with `raid.economy.source: CLAN` the clan's
  own currency is used for every raid/clan amount (including `{raid-balance}` /
  `{raid-balance-symbol}` in the info menu). With `source: PLAYER` the thief's Vault balance is used.
  Market and rent always use Vault.
- `raid.display.thief-bar` (`enabled`, `color`, `style`, `text`): a personal boss bar only for
  the thief, independent of `display.mode` (works with `ACTIONBAR` too); the bar drains from 1 to 0 over
  `thief-time`. Placeholders `{thief}`, `{time}`.
- `raid.notify.thief-end`: a **private** message/actions for the thief when the timer ends
  (`message` goes only to the thief; `commands` run as the thief).
- `raid.notify.thief` context also has `{cost}`, `{cost-symbol}`, `{currency}` (amount charged).
- `time-format.units: TWO | ONE` (global): compact timers everywhere (months→days→hours→minutes→seconds;
  two largest non-zero units or only the largest). Unit names come from `lang.yml` (`menu.time-*`).
  `{time}` in raid texts is now text, not a number - remove the old "sec" suffix from
  `display.text` / `thief-text` when upgrading (otherwise "5 min sec").
- Default `thief-time` is 300 s. The `%qqregions_raid_time%` family still returns plain seconds.

### 8.9 Menus: your own open commands

Any `menus/*.yml` may declare `open-commands: [ myshop, ts ]`; `/myshop` and `/ts` then open that
menu. Registered on `/region reload`. See `menus/MENU_EDITOR.md`.

---

## REPLACE §7.2 text about "charge, then refund" (outdated)

Paid products now check "already owned" **before** the money is taken.

New product keys (`custom-items`, `area-packs`, `region-packs`):

| Key | Meaning |
|---|---|
| `already-if` | list of conditions (AND): if true the purchase is cancelled **before** any charge, no purchase is recorded |
| `already-cmds` | actions run when the purchase is cancelled (message, sound, ...); without them `shop.already-pack` is shown |

An `already-if` product is shown as bought (`RED_GLASS`/`HIDE`) before the click, so after buying a
500k pack the 150k/200k/300k buttons disappear too.

```yaml
custom-items:
  area-big-500k:
    name: "Huge territory"
    price: 5000
    max-purchases: 1
    already-if:
      - "%qqregions_selection_max_blocks%>=500000"   # current effective limit
    already-cmds:
      - "message! &7You already have this or a bigger pack."
    commands:
      - "asConsole! lp user {player} permission set qqregions.template.donate4 true"
  flag-tnt:
    already-if:
      - "%luckperms_check_permission_qqregions.flags.use.tnt%"
    already-cmds:
      - "message! &7Already available - purchase cancelled, no coins charged."
      - "sound! ENTITY_VILLAGER_NO"
    commands:
      - "asConsole! lp user {player} permission set qqregions.flags.use.tnt true"
      - "sound! ENTITY_PLAYER_LEVELUP"
```

Notes:

- `allow-cmds` / `deny-cmds` + `conditions` are legacy: old files keep working, `conditions` are
  now checked **before** the charge, and `allow-cmds` are not run.
- `max-purchases` counts only purchases made in this shop. It does not know about permissions
  granted by a rank or by hand, so use `already-if` for anything that can be obtained elsewhere.
- `already-if` with `%luckperms_check_permission_...%` needs **PlaceholderAPI + the LuckPerms
  expansion**. If the placeholder stays unresolved, a non-empty string counts as true and every
  item will look "already bought".
- `qqregions.template.donate1..4` are ordinary LuckPerms nodes used in
  `config.yml → selection-templates.<name>.permission` (not declared in `plugin.yml`). The template with
  the highest `priority` wins. Check with `/papi parse me %qqregions_selection_max_blocks%`.
- `mergeDefaults` never re-adds products to `area-packs` / `region-packs` / `custom-items`
  if the section already exists in your `shop.yml`, so deleted products stay deleted.
- If players already bought old `area-packs` and you remove them from `shop.yml`, they no longer
  count - grant the matching `qqregions.template.donateN` permission instead.
- Flag products are named by the flag (`flag-monsters-spawning` = flag `monsters-spawning`). After
  buying, the owner must still switch the flag to `allow` in the flags menu.

---

## ADD TO §6.1 / §6.4 small items

- Market: `market.teleport-enabled: true` - the "view in person" teleport from listings; set
  `false` to stop listings from acting as free warps. Rent term limits: `market.rent.min-duration-minutes`
  (60) and `market.rent.max-duration-days` (365).
- You can add **yourself** in "Players → Add players" (the search no longer hides the viewer).
