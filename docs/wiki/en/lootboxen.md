# Loot boxes

Loot boxes are chest items with a surprise: a right click opens them and you get random items from their pool. They are there all year, not only at Christmas. Everything is set up in the browser under **Content → Loot boxes** (permission `mradmin.lootbox`, in `mradmin.groups.admin`).

## For players

- **Opening:** take the box in your hand and **right click**. The items roll through a small menu for a moment and stop on the prize. Then the prize goes into your inventory; if you close the menu before, you get it at once.
- **What can be inside:** shown on the box (hover), with the chance in percent.
- **Space:** the box only opens when enough slots are free (as many as it gives items).
- **Not in creative mode:** no box can be opened in creative or spectator mode or in admin mode.
- **Every box only once:** every box has a serial number. A copied box is not valid – it is removed when opened, and the team hears about it.
- **Lost?** Dropped boxes take no damage (fire, lava, cactus, explosions) and do not vanish. If one is lost anyway (e.g. fell into the void), you get it back as a new box with **`/lootbox`**. The old one stops working.
- **Where from:** from the Advent calendar, from other loot boxes or from the team. Loot boxes cannot be placed.

## For admins

### Tab Loot boxes

Here **every loot box given out has its own row** – one row per serial number: box, owner, when and by whom it was given, and its status (**Open**, **Opened** with the prizes, **Lost**, **Replaced**, plus a note when someone tried to open a copy of it). A click on the row unfolds its **whole history** (given, lost, replaced, opened, copy attempts) with links to the player and to the old or new box of a replacement.

The search finds **everything**: serial number, player name, UUID, who gave the box, prizes, box name. The buttons above filter by time and status (**With copies** shows boxes someone tried to open a copy of). The numbers of all boxes are at the top.

### Tab Boxes

The **kinds** of loot boxes as tiles: name, rarity, on/off, numbers (open, opened, lost, copies), size of the pool. **+ New loot box** creates a box with a name and rarity; then you fill it. New boxes start switched off until you switch them on.

A click on the tile opens the box with two tabs: **Loot boxes** (all boxes of this kind given out, as above) and **Settings**:

| Field | Meaning |
|---|---|
| Picture | Upload an own picture (square PNG, 16-256 pixels); otherwise the picture of the rarity. |
| Name | Empty = default name of the rarity. Colours with MiniMessage, e.g. `<gold>Winter box`. |
| Description | Shown on the item above the possible prizes. |
| Rarity | Common, rare or epic – sets colour and default picture (wooden, iron, golden chest). You decide the contents. |
| Items per opening | 1-9 items are drawn. |
| Can be opened | Off = this box stays closed (it stays in the inventory though). |
| Pool | Up to 45 items, each with a **weight**. At the top of the item editor the **Christmas items** and the **other loot boxes** are ready to pick. |

**How drawing works:** chance = weight ÷ sum of all weights of the pool. Example: bread 70, iron 25, diamond 5 → 70 %, 25 %, 5 %. With several items per opening each one is drawn on its own, so an item can come more than once. Changes apply at once, also for boxes players already have.

**Deleting:** own boxes yes; boxes of it players still have can no longer be opened afterwards. The three standard boxes can be edited, but not deleted.

### The standard boxes

| Box | Items per opening | Contents |
|---|---|---|
| Common loot box | 2 | steak, bread, coal, torches, iron, bottles o' enchanting, arrows, redstone, golden carrots, rarely a diamond or a rare loot box |
| Rare loot box | 2 | diamonds, gold, emeralds, golden apples, ender pearls, bottles o' enchanting, books (Efficiency IV, Unbreaking III, Protection IV), name tag, rarely an epic loot box |
| Epic loot box | 1 | netherite ingot, diamonds, enchanted golden apple, totem of undying, Mending book, shulker box, netherite upgrade template, heart of the sea, nether star, rarely elytra |

Everything can be changed.

### Giving out

- **Command:** `/mradmin lootbox give <player> <box> [amount]` (permission `mradmin.lootbox.give`, in `mradmin.groups.admin`), at most 36 at once. `<box>` is the id of the box (standard boxes `1`, `2`, `3`; own boxes e.g. `winterbox` – shown in the settings of the box).
- **Advent calendar:** at the top of the item editor of the Advent calendar the loot boxes and Christmas items are ready to pick.
- **Box from box:** a loot box can be in the pool of another one.

A box only gets its **serial number** when it is given out – boxes in the Advent calendar or in a pool are templates.

### Protection against abuse

- **Serial number:** every box given out has a unique number that MRadmin writes down with its owner. A number **opens only once**.
- **Copies:** a box with an unknown, already opened or replaced number (copied in creative mode, duplicated through a bug) is **refused and removed** when opened. The team gets a notice (kind "Loot boxes" under Account → Notifications).
- **No creative or admin mode:** whoever takes boxes from the creative inventory cannot open them.
- **Loss:** dropped boxes are indestructible and do not vanish. If one is gone anyway (void, removed), it shows as **lost** in the history; the player who dropped it gets it back with `/lootbox` as a new box with a new number (they are reminded when they join). The old number counts as a copy afterwards.
- **Log:** handing out, opening (with prize), replacing and refused copies are in MRadmin's **log** and – as set – in the Discord admin log (events `lootbox-given`, `lootbox-opened` (Discord off by default), `lootbox-copy`).
- **Many openings:** when a player opens `lootbox.burst-count` (10) boxes within `lootbox.burst-minutes` (10) minutes, the team gets a notice.

### Ticket "loot box"

Players report problems with a loot box through the ticket category **loot box** (`/report`). The [log of the ticket](tickets.md) gets the tab **Loot boxes** with all boxes of the player, their status and whole history – for loot box tickets the log opens right there. This part stays on the server and does not go along when you forward a ticket to MRtechnology.

### Settings

| Key | Default | Meaning |
|---|---|---|
| `lootbox.enabled` | `true` | Off = no box can be opened |
| `lootbox.animation` | `true` | Short animation when opening |
| `lootbox.burst-count` | `10` | This many openings of one player … (0 = never report) |
| `lootbox.burst-minutes` | `10` | … within this many minutes are reported to the team |
| `lootbox.log-days` | `90` | How long the history is kept |

Permissions: `mradmin.lootbox` (loot boxes in the browser), `mradmin.lootbox.give` (command), `mradmin.lootbox.open` (opening and `/lootbox`, in `mradmin.player`).
