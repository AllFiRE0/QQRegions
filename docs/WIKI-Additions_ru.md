# QQRegions - дополнения к Вики (русский)

> Разделы, которых не хватает в текущей Вики / README. Собраны из журнала разработки.
> Вставьте каждый раздел в указанное место (подсказка - в заголовке).

---

## НОВАЯ СТРАНИЦА: Интеграция с картой Diorama  *(предлагаю: новый раздел 12)*

QQRegions умеет показывать территории на карте у игроков с модом **Diorama**
(Fabric / NeoForge / Forge, Diorama 0.14+). Модуль встроен в плагин: отдельный плагин-мост
и DioramaBridge не нужны. Работа идёт напрямую по каналу `diorama:share`, namespace `qqregions`.

Если у игроков нет Diorama, модуль ничего не отправляет. `diorama.enabled: false` отключает его
полностью; `/region reload` применяет изменение (оверлеи снимаются, канал освобождается).

### Что рисуется

| Что | Подробности |
|---|---|
| Оверлеи территорий | Прямоугольники для кубоидных регионов, полигоны для полигональных (до 256 углов; сложнее - прямоугольник по границам). `global`, нефизические и забаненные регионы пропускаются. До 256 оверлеев на игрока. |
| Правило видимости | Как у `/region visible`: флаг `territory-visible: allow` **и** его группа (`all/owners/members/nonmembers/nonowners`). |
| Цвета | По роли зрителя: `owner` / `member` / `foreign` (настраивается). |
| Подпись при наведении | Одна строка, строится **на каждого игрока** в момент отправки (PAPI и поля роли верны для каждого зрителя). |
| Ручная подсветка | Кнопка в инфо-меню и `/region visible` показывают территорию и на личной карте игрока на `highlight.region-hide-seconds`, игнорируя группу флага. Видна только ему. |
| Цель GPS | Активная цель GPS QQRegions рисуется отдельной меткой. |
| Радар | Необязательный фильтр NPC (ниже). Настоящие игроки видны всегда. |

### Настройка (`config.yml` → `diorama`)

```yaml
diorama:
  enabled: true
  refresh-seconds: 3        # минимальный интервал обновления на игрока
  max-regions: 256
  show-labels: true
  label-format: '%region% | %owners_short% | %members_short% | %size% | %pvp%'
  label-values:             # empty, separator, pvp-on, pvp-off, pvp-inherit, short-names
    short-names: 2
  worlds: []                # фильтр миров
  colors:
    owner:   { fill: ..., fill-alpha: ..., outline: ..., outline-alpha: ..., priority: ... }
    member:  { ... }
    foreign: { ... }
  region-filter:
    enabled: true
    type: blacklist         # blacklist = скрыть перечисленные | whitelist = только они
    regions: [global, spawn, jail, pvp, ...]   # ID без учёта регистра
  npc-filter:
    enabled: true
    type: whitelist         # whitelist = только перечисленные NPC | blacklist = скрыть их
    names: []               # пустой whitelist = скрыть ВСЕХ NPC
  highlight:
    shape: terrain          # terrain | markers
    # markers: spacing, y (auto|число), icon, color (auto|#RRGGBB), max (256), keep-fill
  gps-marker:
    enabled: true           # icon, color, text
```

(Точные значения по умолчанию - в `config.yml` внутри jar.)

### Поля подписи

Одна строка, **не больше 64 символов** (ограничение протокола Diorama: без переносов и цветов).
Всё, что осталось в `%...%` после подстановки полей QQRegions, уходит в PlaceholderAPI.

`%region% %world% %owners% %members% %owners_short% %members_short% %owner_count%
%member_count% %width% %length% %height% %size% %area% %volume% %pvp% %priority%
%type% %player% %uuid%`

- `%size%` - ширина x длина в блоках (от точки 1 до точки 2);
- `%area%` - площадь по горизонтали (для полигона - формула шнурков);
- `%volume%` - общее число блоков внутри региона (объём WorldGuard);
- `%pvp%` - флаг PvP региона (тексты - в `label-values`);
- `*_short` - первые N имён и «+N» (`label-values.short-names`, по умолчанию 2).

### Ровные границы (`highlight.shape`)

- `terrain` - заливка и контур идут по рельефу; из-за наклона камеры карты края могут выглядеть скруглёнными.
- `markers` - ровный пунктир из точек-маркеров на одной высоте (4 линии у кубоида, вершины у полигона).
  Лимит - 256 маркеров на игрока; если точек больше, шаг увеличивается автоматически.

### Фильтр NPC

Строит правило радара Diorama (`kind 13`, «только перечисленные») из всех **настоящих онлайн-игроков**
плюс разрешённых имён, поэтому NPC Citizens и «фейковые игроки» пропадают с карты и радара.
При первом построении плагин пишет в лог найденных NPC - удобно копировать имена в `names`.
Пакетного NPC (без серверной сущности) показать по имени нельзя - его UUID серверу неизвестен.
Имена сравниваются без учёта регистра и цветовых кодов (`&`, `§`, hex).

### Известные ограничения (нужна правка клиента Diorama, а не QQRegions)

Многострочные и цветные подписи, плоский контур и заливка региона, кликабельные кнопки
(«Телепортироваться к региону») и окна от сервера в текущем протоколе невозможны.
Запрос разработчикам Diorama - в `DIORAMA-FEATURE-REQUEST.md`. Серверная проверка телепорта
(владелец + купленный и включённый флаг `teleport-owners`) уже готова.

---

## ДОПОЛНИТЬ §3.2а GPS - новые опции

```text
/region gps <территория|x y z [мир]> [игрок] [время] [-s] [-c:<#RRGGBB|ИМЯ>] [-msg[:текст_с_подчёркиваниями]]
/region gps stop [игрок] [-s]
```

| Опция | Значение |
|---|---|
| `-c:<#RRGGBB\|ИМЯ>` | цвет метки |
| `-msg[:текст]` | свой текст в экшнбаре (подчёркивания = пробелы) |
| `stop [игрок] [-s]` | остановить GPS (то же, что `off`) |

Настройки (`gps`):

- `type: LOCATOR` - цель показывается меткой в locator bar (клиент 1.21.6+). Нужен **PacketEvents**
  (мягкая зависимость, подключается через рефлексию; при несовместимом API локатор отключается с одним
  предупреждением, GPS продолжает работать). `gps.locator.{enabled,color,style,debug}`.
- `gps.arrived.{actionbar,title,chat,bossbar}` - уведомления о прибытии (`enabled`, `text`, ...),
  не зависят от `type`.
- `gps.actionbar.{enabled,text}` - постоянный экшнбар «до цели».
- `{target}` - имя территории, для координат - `gps.coords-symbol`.
- `gps.arrive-radius` - прибытие засчитывается в пределах чанка (16) от цели (для территории - от её границы).

Права: `qqregions.gps` - свои территории и координаты; `qqregions.gps.regions` - чужие территории
(подсказки и команда); `qqregions.gps.other` - GPS для другого игрока. Забаненные территории не подсказываются.

---

## ДОПОЛНИТЬ §3.4 Подсветка - новые настройки

- **`highlight.manual-type`** (`PARTICLES` | `BLOCKS` | `TERRITORY` | `AUTO`, по умолчанию `PARTICLES`):
  тип для кнопки «Подсветка» в инфо-меню и для `/region view` без явного типа.
  `PARTICLES`/`BLOCKS` рисуют объёмный контур (виден у региона в воздухе); `TERRITORY` идёт по рельефу;
  `AUTO` - личный `/region visible type` игрока.
- **`PARTICLES` теперь выглядит как `LINE`**: 12 рёбер на **внешних гранях** пограничных блоков,
  цвет по роли (`fence.owner/member/foreign.line-color`), плотность/размер/пульсация/свечение из
  `highlight.territory.fence.line.*`, рисуется только в радиусе `fence.line.radius` вокруг игрока.
- **`LINE`** (`display: LINE`): идёт по поверхности рельефа и никогда не опускается ниже нижней границы региона.
  Если внутри региона рельефа нет (пол - воздух), линия рисуется по нижней плоскости региона.
- **Конфликты выделения** (`interactive.conflict-view`): `enabled: true`, `color: '#FF0000'`,
  `block: RED_CONCRETE`. Части контура выделения, попавшие внутрь другой территории, краснеют (режим BLOCKS).
  Заполнители `{conflict-*}` в экшнбаре перечисляют **все** территории, которые блокируют создание
  (свои, участника и чужие, включая `banned-regions`). Админ всё равно может создать территорию поверх -
  он лишь видит предупреждение.

---

## ДОПОЛНИТЬ §8 Продвинутая настройка

### 8.5 Защита сессии выделения (`interactive.damage`)

Пока игрок в интерактивной сессии выделения, его настоящий инвентарь сохранён, поэтому урон и телепорты
обрабатываются отдельно. Старые ключи (`protect-from-damage`, `cancel-session`) работают как раньше.

| Ключ | Действие |
|---|---|
| `cancel-causes` | Список Bukkit `DamageCause`, который **прерывает** сессию. Пусто = любые причины. |
| `block-causes` | Причины, которые **не наносятся** игроку в сессии (`FALL`, `LAVA`, `FIRE`, `DROWNING`, `CACTUS`, `HOT_FLOOR`, `STARVATION`, `VOID` и т.п.). |
| `block-mob-damage` / `block-player-damage` | Входящий урон от мобов / игроков (включая снаряды). Нет ключа - берётся `protect-from-damage`. |
| `block-deal-player-damage` / `block-deal-mob-damage` | Игрок в сессии не наносит урон игрокам / мобам. |
| `mobs-ignore-player`, `mobs-ignore-radius` | Мобы перестают целиться в игрока (проверка раз в секунду; после сессии цель не «замораживается»). |
| `cancel-on-teleport` | Телепорт завершает сессию **до** перемещения (инвентарь возвращается). Отложенные телепорты самого плагина игнорируются. |
| `block-teleport` | Запрещает эндер-жемчуг и хорус в сессии. Порталы, `/spawn`, `/home` и телепорты плагинов не блокируются - для команд есть `interactive.blocked-commands`. |

Сессия также завершается при создании территории, `/region select cancel`, повторном `/region select`,
смерти, кике, выходе, смене мира, запрещённом мире, уроне из `cancel-causes` и телепорте.
При завершении возвращаются инвентарь/броня/вторая рука, чистятся подсветка и выделение WorldEdit.

Новый ключ сообщений: `select.teleport-blocked`.

### 8.6 Автофлаги при создании (`region-flags-on-create`)

```yaml
region-flags-on-create:
  enabled: true
  flags:                       # флаг:значение[:группа]
    - "creeper-explosion:deny"
    - "tnt:deny"
    - "other-explosion:deny"
    - "monsters-spawning:deny"
    - "territory-visible:allow:members"
```

Применяются одним сохранением при создании территории. Группа: `all|members|owners|nonmembers|nonowners`.
Поддерживаются только state/boolean-флаги; неизвестные имена пропускаются (предупреждение при `debug: true`).

### 8.7 Флаг `monsters-spawning`

Собственный флаг QQRegions (StateFlag, по умолчанию `allow`, право `qqregions.flags.use.monsters-spawning`).
Секция `monsters-spawning-control` в `config.yml`:

| Ключ | По умолчанию | Значение |
|---|---|---|
| `include-monsters` | `true` | применять к обычным `Monster` |
| `deny-reasons` | `[NATURAL]` | `SpawnReason`, которые блокируются при `deny` |
| `allow-reasons` | спавнер, trial-спавнер, яйцо, яйцо из раздатчика, команда | никогда не блокируются |
| `extra-entity-types` | `[]` | дополнительные `EntityType` (например `PHANTOM`), которые блокирует этот флаг |

### 8.8 Рейды - валюта клана, боссбар вора, таймеры

- `raid.clan-currency` (символ и формат числа): при `raid.economy.source: CLAN` везде, где рейд и кланы,
  используется собственная валюта клана (включая `{raid-balance}` / `{raid-balance-symbol}` в инфо-меню).
  При `source: PLAYER` берётся личный баланс вора (Vault). Рынок и аренда всегда используют Vault.
- `raid.display.thief-bar` (`enabled`, `color`, `style`, `text`): персональный боссбар только для вора,
  не зависит от `display.mode` (работает и при `ACTIONBAR`); полоса убывает от 1 до 0 за `thief-time`.
  Заполнители `{thief}`, `{time}`.
- `raid.notify.thief-end`: **приватное** уведомление/действия для вора по окончании таймера
  (`message` получает только вор; `commands` выполняются от его имени).
- В контексте `raid.notify.thief` есть `{cost}`, `{cost-symbol}`, `{currency}` (списанная сумма).
- `time-format.units: TWO | ONE` (глобально): компактные таймеры везде (месяцы→дни→часы→минуты→секунды;
  две старшие ненулевые единицы или только старшая). Названия единиц - из `lang.yml` (`menu.time-*`).
  `{time}` в текстах рейда теперь текст, а не число - при обновлении уберите старую подпись «сек» из
  `display.text` / `thief-text` (иначе получится «5 мин сек»).
- `thief-time` по умолчанию 300 с. Заполнители семейства `%qqregions_raid_time%` по-прежнему отдают секунды числом.

### 8.9 Меню: собственные команды открытия

В любом `menus/*.yml` можно указать `open-commands: [ myshop, ts ]` - тогда `/myshop` и `/ts` откроют это меню.
Регистрируется при `/region reload`. Подробнее - `menus/MENU_EDITOR.md`.

---

## ЗАМЕНИТЬ текст §7.2 про «списать, потом вернуть» (устарел)

Платные товары теперь проверяют «уже есть» **до** списания денег.

Новые ключи товаров (`custom-items`, `area-packs`, `region-packs`):

| Ключ | Значение |
|---|---|
| `already-if` | список условий (И): если истинно, покупка отменяется **до** списания, покупка не записывается |
| `already-cmds` | действия при отменённой покупке (сообщение, звук, ...); без них показывается `shop.already-pack` |

Товар с `already-if` показывается как купленный (`RED_GLASS`/`HIDE`) ещё до клика, поэтому после покупки
пакета 500k кнопки 150k/200k/300k тоже гаснут.

```yaml
custom-items:
  area-big-500k:
    name: "Огромная территория"
    price: 5000
    max-purchases: 1
    already-if:
      - "%qqregions_selection_max_blocks%>=500000"   # текущий эффективный лимит
    already-cmds:
      - "message! &7У вас уже есть этот или больший пакет."
    commands:
      - "asConsole! lp user {player} permission set qqregions.template.donate4 true"
  flag-tnt:
    already-if:
      - "%luckperms_check_permission_qqregions.flags.use.tnt%"
    already-cmds:
      - "message! &7Уже доступно - покупка отменена, монеты не списаны."
      - "sound! ENTITY_VILLAGER_NO"
    commands:
      - "asConsole! lp user {player} permission set qqregions.flags.use.tnt true"
      - "sound! ENTITY_PLAYER_LEVELUP"
```

Примечания:

- `allow-cmds` / `deny-cmds` + `conditions` - устаревшая схема: старые файлы работают, `conditions` теперь
  проверяются **до** списания, а `allow-cmds` не выполняются.
- `max-purchases` считает только покупки в этом магазине. Он не знает о правах, выданных рангом или вручную,
  поэтому для всего, что можно получить иначе, используйте `already-if`.
- `already-if` с `%luckperms_check_permission_...%` требует **PlaceholderAPI + расширение LuckPerms**.
  Если заполнитель не раскрылся, непустая строка считается истиной, и все товары будут выглядеть «уже купленными».
- `qqregions.template.donate1..4` - обычные узлы LuckPerms, которые указываются в
  `config.yml → selection-templates.<имя>.permission` (в `plugin.yml` не объявлены). Побеждает шаблон
  с наибольшим `priority`. Проверка: `/papi parse me %qqregions_selection_max_blocks%`.
- `mergeDefaults` не возвращает товары в `area-packs` / `region-packs` / `custom-items`, если секция уже есть
  в вашем `shop.yml`, поэтому удалённые товары остаются удалёнными.
- Если игроки уже покупали старые `area-packs`, а вы убрали их из `shop.yml`, они больше не учитываются -
  выдайте соответствующее право `qqregions.template.donateN`.
- Товар-флаг называется по флагу (`flag-monsters-spawning` = флаг `monsters-spawning`). После покупки владелец
  всё равно должен включить флаг (`allow`) в меню флагов.

---

## ДОПОЛНИТЬ §6.1 / §6.4 - мелочи

- Рынок: `market.teleport-enabled: true` - телепорт «посмотреть вживую» из объявлений; `false` - чтобы объявления
  не работали как бесплатные варпы. Лимиты срока аренды: `market.rent.min-duration-minutes` (60) и
  `market.rent.max-duration-days` (365).
- В «Игроки → Добавить игроков» можно найти и **себя** (поиск больше не скрывает смотрящего).
