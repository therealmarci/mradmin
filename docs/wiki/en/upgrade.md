# New Minecraft version

When a new Minecraft version comes out, MRadmin moves your server over at the push of a button: Paper, all MRtechnology plugins and - if you have one - the waiting room. Before that the whole server folder is copied, so you can always go back.

> [!NOTE]
> **Nothing happens by itself.** You decide if and when. If you want to stay on your version, you stay on it - MRadmin does not push.

## What you see
Under **Server → Main server → Control** a tile **New Minecraft version** shows up as soon as there is something to say (MRadmin looks 2 minutes after the start and then every 6 hours, **Check again** looks right away):

| State | Meaning |
|---|---|
| **In the works** | Paper has the new version already, but not everything is ready. The tile lists what is missing: Paper still alpha, a plugin does not exist for the new version yet, MRtechnology has not released it yet, Java too old. Nothing to do for you. |
| **Ready** | Paper and all your MRtechnology plugins exist for the new version and MRtechnology released it. The button **Upgrade to …** shows up. |
| **Beta upgrade** | Like "ready", but Paper or a plugin exists only as beta so far. Bugs are possible - to be safe, wait until it becomes a normal upgrade. |
| **End of support** | Paper no longer updates your Minecraft version. Your server keeps running but gets no Paper updates (not even security fixes). |

When an upgrade is in the works or ready and when Paper's support ends, admins get **one** message in the inbox (kind "New Minecraft version" under Account → Notifications); the end of support also goes to the Discord admin log.

## The upgrade
The button opens a wizard in four steps:
1. **What happens** - explained briefly, for a beta upgrade also what is still beta, and a note from MRtechnology if there is one.
2. **Checks** - the starter runs, Java is enough, enough space for the copy (folder size + 10 %), the Velocity version (if set), the waiting room and your other plugins: if there is no version of a foreign plugin for the new Minecraft version, you see a warning - it does not stop anything. Red dots (e.g. no space) block the upgrade.
3. **When** - right away or with a countdown (like a restart), and **where the copy goes**. Empty = next to the server folder (`Server-mc26.3-<date>`); another folder, e.g. on another drive, works too - it must not exist yet and must not be inside the server folder.
4. **Confirm** - tick the box and sign in once more (2FA code, passkey or password).

Then MRadmin downloads everything (only from the official sources, every file with a checksum). The countdown starts only when everything is there. On the restart the [starter](starter.md) stops the server, **copies the whole folder** (without MRadmin's backup folders and Paper's `cache/`), swaps Paper and the plugins and starts on the new version. Minecraft converts the worlds on the first start - this can take a while.

> [!WARNING]
> Players then need a client of the new version, with the MRtoolbar or MRwaypoints mod also its new version.

## Waiting room and Velocity
- **Velocity** you update yourself - before the upgrade. Enter the proxy's address under **Configuration → Starter & planned restarts** (`server.upgrade.proxy-address`, e.g. `10.0.0.5:25565`), then MRadmin checks up to which Minecraft version it goes. This only works if Velocity reports its own version (`ping-passthrough` not set to `all`).
- **The waiting room** follows by itself as soon as the main server runs the new version: it downloads its files itself, asks waiting players to reconnect with the new version and switches over once nobody waits - also with a copy. It has to run under the starter for that.

## Going back
As long as the copy is there, the tile shows **Back to …**: after signing in again and a countdown, the copy becomes the server again. Everything that happened since the upgrade is lost; the upgraded server stays next to it as the folder `…-discarded-<time>`.

If the server does not start at all after the upgrade, do it on the machine: `./mrserver.sh rollback --yes` (Windows `mrserver rollback --yes`). The same on the waiting room.

The copy stays until you remove it with **Delete copy** - MRadmin does not remind you.

## Without the starter
Without the [starter](starter.md) MRadmin only shows the state. Then by hand: stop the server, copy the folder, get Paper and all MRtechnology plugins for the new version from the [downloads](https://mrtechnology.marcelr.at/download/mradmin/), start.

## Permission and settings
- `mradmin.server.upgrade` (in `mradmin.groups.admin`): see the tile, check, upgrade, go back, delete the copy.
- `server.upgrade.enabled` (default on): off = no checks, no tile, no messages.
- `server.upgrade.proxy-address`: address of the Velocity proxy for the version check (empty = do not check).
