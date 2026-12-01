# Loot boxes

Loot boxes are chest items with a surprise: a right click opens them and you get random items from their pool. There are three boxes – **tier 1** (common) to **tier 3** (epic) – and they are there all year, not only at Christmas. Everything is set in the browser under **Content → Loot boxes** (permission `mradmin.lootbox`, in `mradmin.groups.admin`).

## For players

- **Opening:** take the box in your hand and **right click**. The items roll through a small menu for a moment and stop on the prize – the prize is in your inventory right away, you can also close the menu at once.
- **What can be inside:** shown on the box (hover), with the chance in percent.
- **Space:** the box only opens when enough slots are free (as many as it gives items).
- **Not in creative mode:** no box can be opened in creative or spectator mode or in admin mode.
- **Every box only once:** every box has a serial number. A copied box is not valid – it is removed when opened, and the team hears about it.
- **Where from:** from the Advent calendar or from the team. Loot boxes cannot be placed.

## For admins

### Tab Boxes

At the top you choose one of the three boxes, below you set it up:

| Field | Meaning |
|---|---|
| Name | Empty = default name (Common / Rare / Epic loot box). Colours with MiniMessage, e.g. `<gold>Winter box`. |
| Description | Shown on the item above the possible prizes. |
| Items per opening | 1-9 items are drawn. |
| Can be opened | Off = this box stays closed (it stays in the inventory though). |
| Picture in the resource pack | Own pixel art per tier (wooden, iron and golden chest); an own picture can be uploaded as for the [Christmas items](events.md#tab-items). |
| Pool | Up to 45 items from the item editor (as in the kit editor of MRpvp), each with a **weight**. |

**How drawing works:** chance = weight ÷ sum of all weights of the pool. Example: bread 70, iron 25, diamond 5 → 70 %, 25 %, 5 %. With several items per opening each one is drawn on its own, so an item can come more than once. For tier 3 take more valuable items or give the good items more weight.

Changes apply at once – boxes players already have show the new name and chances after saving or the next time they join.

### Giving out

- **Command:** `/mradmin lootbox give <player> <1|2|3> [amount]` (permission `mradmin.lootbox.give`, in `mradmin.groups.admin`), at most 36 at once.
- **Advent calendar:** under Content → Festive events → Advent calendar the three boxes are in the quick choice.
- A box can also be in the pool of another box.

A box only gets its **serial number** when it is given out – boxes in the Advent calendar or in a pool are templates.

### Protection against abuse

- **Serial number:** every box given out has a unique number that MRadmin writes down. A number **opens only once**.
- **Copies:** a box with an unknown or already opened number (copied in creative mode, duplicated through a bug) is **refused and removed** when opened. The team gets a notice (kind "Loot boxes" under Account → Notifications).
- **No creative or admin mode:** whoever takes boxes from the creative inventory cannot open them.
- **Log:** handing out (who, to whom), opening (with the prize) and refused copies are in MRadmin's **log** and – as set – in the Discord admin log (events `lootbox-given`, `lootbox-opened` (Discord off by default), `lootbox-copy`).
- **Many openings:** when a player opens `lootbox.burst-count` (10) boxes within `lootbox.burst-minutes` (10) minutes, the team gets a notice.

### Tab Evaluation

Everything of the last time with filters by time, box, kind (Given, Opened, Copy, **Conspicuous**) and a search for a player or serial number. At the top per tier: given, opened, not opened yet, copies. **Conspicuous** are: many openings of one player in a short time, refused copies and boxes a team member gave to themselves. The evaluation keeps entries `lootbox.log-days` (90) days.

### Settings

| Key | Default | Meaning |
|---|---|---|
| `lootbox.enabled` | `true` | Off = no box can be opened |
| `lootbox.animation` | `true` | Short animation when opening |
| `lootbox.burst-count` | `10` | This many openings of one player … (0 = never report) |
| `lootbox.burst-minutes` | `10` | … within this many minutes are reported to the team |
| `lootbox.log-days` | `90` | How long the evaluation is kept |

Permissions: `mradmin.lootbox` (boxes and evaluation in the browser), `mradmin.lootbox.give` (command), `mradmin.lootbox.open` (opening, in `mradmin.player`).
