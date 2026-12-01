# Festive events

At Christmas time your server gets a winter look – in the browser and in game. Everything is set up in the browser under **Content → Festive events** (permission `mradmin.events`, in `mradmin.groups.admin`). More events (e.g. Easter) will be added there later.

## For players

- **Advent calendar:** `/adventkalender` (also `/advent`) opens the calendar with 24 doors. From the 1st of December one door opens every day; a click puts the gifts into your inventory. Missed doors can be **collected until the 6th of January**, each door once. If your inventory is too full, the door stays open – nothing is dropped. If you have doors you have not collected yet, the server reminds you on every join and at midnight (when the next door opens) with a chat line – a click opens the calendar. On the start page in the browser you see the doors too, but collecting only works in game.
- **Greeting:** On Sundays of Advent, from the 24th to the 27th of December, on New Year's Eve and New Year the server greets you with a short chat line when you join (e.g. "Happy 2nd Sunday of Advent") and for half a minute with a small boss bar – in Advent with the days until Christmas.
- **Snow:** From the 23rd of December to the 2nd of January snow lies in the whole overworld, and it snows about 20 minutes an hour. Water does not freeze, and at most a thin layer stays. Afterwards the server removes this snow again.
- **Snow at a chunk loader:** During that time the settings of your chunk loader (MRchunks) have the button **❄ Remove snow** – it removes the event snow in the loader's area and keeps it free until January. Normal snow (snowy biomes, placed by players) is never touched.
- **Christmas items:** gingerbread, candy cane, Christmas cookie, chocolate Santa, mandarins and peanuts can be eaten (they fill you up like a golden carrot), the punch is drunk – it does you good (e.g. regeneration and speed), the empty bottle stays; the Christmas decoration with server name and year can be placed and is a collectible. You get them from the Advent calendar or from the team.
- **Fireworks:** On the 31st of December and the 1st of January fireworks light up the sky again and again at night in game - to be seen, but without a bang.

## For admins

### Tab Winter

| Setting | Key | Meaning |
|---|---|---|
| Winter look | `events.winter.mode` | **Off** (`none`) · **Automatic** (`auto`, from the 1st Sunday of Advent to the 6th of January) · **Always** (`winter`). "Off" also switches off everything in game. |
| Greeting on join | `events.winter.greeting` | Chat line and briefly a boss bar on special days, only for the player, once a day |
| Snow | `events.winter.snow` | Real snow from the 23rd of December to the 2nd of January (see below) |
| Fireworks | `events.winter.fireworks` | Particle fireworks on the 31st of December and the 1st of January, only at Minecraft night, silent |

What the winter look shows in the browser is described in the guide of the [web interface](https://mrtechnology.marcelr.at/wiki/mradmin/web/#winter-look).

### Tab Advent calendar

24 doors, each with a **text** (Markdown, up to 600 characters) and up to **9 items** from the item editor (as in MRpvp's kit editor). The widget **Advent calendar** on the start page shows the texts and items of open doors; the content of doors that are still closed is not even sent. Items are collected in game only (`/adventkalender`, permission `mradmin.advent`, in `mradmin.player`). MRadmin remembers who collected what per Christmas time – next year everything starts again.

### Tab Items

The Christmas items have **their own pictures** (16×16 pixel art by MRadmin) from a small **resource pack** that MRadmin builds and serves itself:

| Item | `give` name | What it does |
|---|---|---|
| Gingerbread | `lebkuchen` | eat (like a golden carrot) |
| Candy cane | `zuckerstange` | eat (like a golden carrot) |
| Christmas cookie | `weihnachtskeks` | eat (like a golden carrot) |
| Chocolate Santa | `schokonikolaus` | eat (like a golden carrot) |
| Mandarin | `mandarine` | eat (like a golden carrot) |
| Peanuts | `erdnuesse` | eat (like a golden carrot) |
| Punch | `punsch` | drink – you set the effects in the Items tab (default: regeneration I 10 s + speed I 60 s), fills little, always possible, the empty glass bottle stays |
| Christmas decoration <server> <year> | `deko` | place – breaking it gives exactly this item back, the year stays (collectible) |

- Foods and punch cannot be placed (they would turn into a plain head).
- **Effects of the punch:** for the punch in the Items tab up to 6 effects with level (1-10) and duration (1-600 seconds); **Default** brings regeneration + speed back. Punch players already have changes too.
- **Giving out:** in the Advent calendar (at the top of the item editor, there also the [loot boxes](lootboxen.md)) or with `/mradmin events give <player> <item> [amount]` (permission `mradmin.events.give`).
- **The resource pack is required:** every player gets it on join and must accept it – whoever declines is disconnected. Players' own resource packs stay active: the pack only brings the pictures of the Christmas items and [loot boxes](lootboxen.md) (namespace `mradmin`) and replaces nothing of vanilla. It is only a few KB and gets cached.
- **Requirement:** web interface on (`web.enabled`) and `web.public-url` set – the game downloads the pack from this address (`/api/festive/pack/…`), it must be reachable for the players. Switch it off with `events.resource-pack: false`; then the items are player heads with a picture. Whether it works is shown at the top of the Items tab.
- **Own pictures:** per item **Upload picture** – a square PNG of 16, 32, 64, 128 or 256 pixels, at most 64 KB. Players get the new pack right away. **Picture of MRadmin** brings the pixel art back.
- **Head picture:** the placed decoration is a player head – its look as a block is set under "Head picture" (paste a texture link `http://textures.minecraft.net/texture/…` or the "value" of a head). The same picture is used for all items when the resource pack is off. Items players already have change the next time they join.
- Names and lines are in the server language (`general.server-language`), the server name comes from **Appearance**.

### How the snow works

> [!WARNING]
> The snow starts and ends with a **restart**. Minecraft only lets it snow in cold biomes – a data pack sets that, and the server only reads data packs when it starts.

- **From the 23rd of December** MRadmin puts the data pack `mradmin-winter` into the `datapacks` folder of the main world while shutting down. It makes all warm overworld biomes cold (the server's original data, only temperature, precipitation and the freezing of the world generation changed). From the next start on it snows.
- **Snow lies at once:** every chunk gets its layer of snow the first time it loads in the snow time – nobody waits for snowfall. This happens once per chunk, so snow that was cleared does not come back.
- **While it is active:** it snows **in phases** so building stays possible – `events.winter.snowing-minutes` (20) minutes of snowfall, then `events.winter.clear-minutes` (40) minutes clear, so 20 minutes of snow an hour (`clear-minutes: 0` = without a break). Snow on the ground stays the whole time. No thunder, at most one layer, water does not freeze. Where it would snow without the event too (snowy biomes, high mountains), everything stays as in vanilla.
- **Only event snow is ever removed:** MRadmin writes down every layer that only forms because of the event (`plugins/MRadmin/festive-snow/`). If a player places snow on such a position, it is theirs.
- **From the 3rd of January** the data pack is removed while shutting down; after the next start the weather is as before and the event snow disappears bit by bit when the chunks load.
- Only in the overworld, not in worlds of other plugins (e.g. MRpvp's arena world).

> [!NOTE]
> **What else the snow changes:** water never freezes, not even in farms. Because the data pack makes the biomes cold, during the snow time grass and leaves are a little bluer (Minecraft colours them by temperature), fields only watered by rain get no rain, cauldrons fill with powder snow instead of water when it snows, and snow golems do not melt in warm biomes. From the 3rd of January everything is as before.

### Trying it out

In the tab **Winter** you set a day under **Test date**: all festive events – in game and in the browser, for every player – then act as if it were this day (kept across restarts; the snow follows with the next restart). **Real date** ends it. `/mradmin events` shows the state (date, snow active, open doors, greeting and fireworks today), `/mradmin events fixgrass` repairs grass, mycelium and podzol in all loaded chunks that still look snowy although no snow lies on them.
