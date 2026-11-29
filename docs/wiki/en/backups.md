# Backups

MRadmin backs up your **worlds**, the **plugin folders** and the **server files** - at fixed times, before updates or at the push of a button. Each backup is **one complete ZIP file**, like with Backuper. Everything is set up in the browser under **Server → Backups**.

> [!NOTE]
> Planned backups are **off** at first. Switch them on: **Server → Configuration → Backups → Planned backups** (`backup.enabled: true`). Backing up by hand works without.

## The page
- **On top** the key figures: planned backups on/off, next and last backup, space used. While a backup runs, its progress shows below (with **Cancel**).
- **Backup browser:** on top a **time line** with one dot per day that has backups (ring = a pinned one among them, red = a damaged one; range 7, 14, 30 or 90 days). Days without a backup can be clicked too - then it says "No backup available". The **Date** button next to it opens a calendar where days with backups have a blue dot; a click jumps to that day. Below on the left the backups of the chosen day (job, size and coloured **bubbles** with one letter: green **F** planned and complete, green **I** planned and only changes, orange **M** started by hand (manual), red **X** pinned, violet **A** made automatically, **D** damaged - the legend is below them), on the right the chosen backup: occasion, files, where it lies, kind, the actions and its **content** - world data, worlds, plugins, server files with their size. If the backup lies on this machine, the content opens down to single folders and files. **Jobs** and **targets** are below the browser.
- **Jobs** (▶ = back up now, click = edit) and **targets** (fill level, test connection) are tiles of their own below the browser.

## At a glance
- **Jobs** decide *what* is backed up, *when* and *where to*. You can have several, e.g. "worlds hourly" and "everything daily". They are made with a **three-page assistant**: **Selection** (tiles worlds, plugins, server files - each on/off and "Everything" or "Choose"), **Target** (one or more targets) and **Planning** (tiles When, How, How long). A sentence at the bottom always sums up the job.
- **Targets** are the places backups go: a folder, an SFTP server (e.g. Hetzner Storage Box), S3 storage, Google Drive, OneDrive or Dropbox. A job can go to several targets at once.
- **Retention:** MRadmin cleans up old backups itself - by rules like "the newest per day for 7 days", plus a size limit per target. Backups **started by hand** and **pinned** ones always stay.
- **Restoring** works in the browser - everything or only single worlds, plugins or server files. The [starter](starter.md) puts the files back on the restart.

## What is backed up?
| Part | Content |
|---|---|
| **World data** | `level.dat`, player data (`players/`), `data/`, datapacks - belong to all worlds and come along as soon as a world is backed up |
| **Worlds** | "Everything" (also worlds added later) or a choice. Default: all except the arena world of MRpvp (MRpvp builds it again itself) |
| **Plugins** | "Everything" = all folders in `plugins/` with configs and data (also ones added later), or a choice of single plugin folders. The plugin **JARs** only if you switch them on |
| **Server files** | "Everything" or a choice of `server.properties`, `bukkit.yml`, `spigot.yml`, `config/` (Paper), whitelist, ops, bans, `mrserver.properties` |

Each of the three tiles can also be switched off completely - a job "only worlds" switches plugins and server files off.

**Never backed up:** the starter's folder (`plugins/MRadmin/starter/`), `session.lock` and the backup folders themselves.

**Exceptions** (per job, one pattern per line, relative to the server folder):

| Pattern | Meaning |
|---|---|
| `logs/` | the folder and everything in it |
| `*.lck` | wherever a file has this name |
| `plugins/squaremap/web/` | the rendered map pictures (squaremap makes them again) |
| `plugins/x/**/cache/` | `**` = any number of folders in between |

New jobs come with sensible exceptions already (logs, map pictures, caches).

> [!TIP]
> So that no world ends up "half saved" in the backup, MRadmin saves all worlds before packing and switches automatic saving off until their files are packed - right after that it is on again. Packing runs beside the server thread. If the server still runs noticeably worse, slow down reading with **Read at most (MB/s)**.

## When is a backup made?
Per job:
- **Fixed times** (e.g. 04:00 and 16:00, time zone `general.timezone`) **or every n hours** - or **only by hand**.
- **Only if someone was online since the last backup** (default on): saves space on quiet nights.
- **Before plugin and Paper updates** (default on): as soon as an update is downloaded that is installed on the next restart - at most once an hour.
- **Before planned restarts** (default off): when the countdown starts.
- **Back up now** in the browser or `/mradmin backup run <job>`.

Only one backup runs at a time, more wait. If a restart countdown ends while a backup runs, the restart waits up to `backup.restart-wait-minutes` (default 10) for it - then the backup is stopped.

## Saving space
- **What is compressed already is not packed again:** JARs, pictures and archives go into the ZIP without compressing them again - packing them a second time saves nothing but costs time. Everything else, also the world files (they hold a lot of empty space), is packed with `backup.compression-level`.
- **Save space** (per job, page "Planning", tile "How"): between two full backups a backup only holds the files that changed since the last full backup (bubble **I** in the list). When a complete backup is made again, MRadmin decides itself: once a week, more often when the retention is shorter than two weeks (about after half of it). With hourly backups this mostly saves the bigger part of the space. When restoring, MRadmin puts full backup and changes together itself; a full backup stays as long as backups of changes build on it, and if it is deleted, they go with it.

> [!NOTE]
> A backup of changes on its own (e.g. downloaded) only holds the changed files - to unpack it by hand you first need the full backup it builds on.

## How long do backups stay?
You set the retention per job on the page **Planning** in the tile **How long**. There are three choices:

| Choice | What stays |
|---|---|
| **Custom rules** (default) | What one of the ticked rules keeps (see below) |
| **Only the last** | The newest *n* backups |
| **Keep all** | All - only the size limit of a target cleans up |

The **custom rules** - each with a tick and a number, they apply together:
- **All backups of the last** *n* days
- **Newest per hour / day / week / month / year for** *n* hours / days / weeks / months / years - the time counts back from now
- **Also always the newest** *n* backups

Default for new jobs: the newest per day for 7 days, per week for 4 weeks and per month for 3 months - about 13 backups for a quarter of a year. Below the rules, **What stays** shows on a time line which backups are left, how many and roughly how much space they need. With **Save space** full backups are drawn big and backups of changes small.

The very newest backup always stays. Outside the rules are:
- **Started by hand** (orange bubble **M**, "Back up now" or `/mradmin backup run`, whatever the job): MRadmin never deletes it by itself.
- **Pinned** (red bubble **X**) with a note like "before the update to 26.4": never either.
- **Before an update** (bubble **A**, backup before plugin or Paper updates): deleted after **48 hours**.
- **Before a restore** (bubble **A**): deleted after **3 days**.

To keep a backup made automatically, pin it.

Each target also has **At most (GB)**: when it is exceeded, the oldest backups go until it fits - never pinned ones, ones started by hand or the newest.

## Setting up targets
New targets are made under **Targets → + New** with an assistant built like the one for jobs: on top name and ID, then three pages **Kind** (folder, SFTP, S3 or a cloud), **Access** (path, server and sign-in, or for a cloud a guide and the data of your app) and **Space** (no limit or at most n GB). For a cloud the sign-in opens right after creating it.

### Folder
A folder on this machine, relative to the server folder (default `backups`) or absolute - also a mounted NAS. It must not be the server folder itself and not lie inside a world or `plugins/`.

### SFTP (e.g. Hetzner Storage Box)
Server, port, user and password **or** private SSH key, plus the folder on the server. On the first **Test connection** MRadmin shows the **server's key** (`SHA256:…`). Compare it with the one of your provider and confirm it - from then on MRadmin only connects to exactly this server. If the key changes, every connection fails before the password is sent.

> [!TIP]
> Hetzner Storage Box: server `uXXXXX.your-storagebox.de`, user `uXXXXX`, port 23 (or 22). SFTP has to be switched on in the Storage Box's Robot interface.

### S3
Endpoint, region, bucket, optionally a folder, access key and secret key. Fits Amazon S3, Backblaze B2, Wasabi, Cloudflare R2, MinIO, Hetzner Object Storage and other S3-compatible storage. Some providers (e.g. MinIO) need **path-style addresses**.

### Google Drive, OneDrive, Dropbox
Each server uses **its own app** at the provider - MRtechnology has no access to your data. The guide is in the browser right in the target's window; in short:

| Provider | Make the app | Enter |
|---|---|---|
| **Google Drive** | [Google Cloud Console](https://console.cloud.google.com/apis/credentials): project, enable the Google Drive API, consent screen "External" and **"In production"** (otherwise the sign-in expires after 7 days), OAuth client id of the type "TVs and Limited Input devices" | Client id and client secret |
| **OneDrive** | [Microsoft Entra](https://entra.microsoft.com/#view/Microsoft_AAD_RegisteredApps/ApplicationsListBlade): app registration for all account types, "Allow public client flows" = Yes, permissions Files.ReadWrite.AppFolder, User.Read, offline_access | Application (client) ID, tenant `common` |
| **Dropbox** | [App Console](https://www.dropbox.com/developers/apps): "Scoped access" + "App folder", permissions files.content.write, files.content.read, account_info.read | App key |

Then click **Connect** at the target:
- **Google Drive, OneDrive:** MRadmin shows a code - enter it on the provider's page and confirm, the window closes by itself.
- **Dropbox:** open the link, allow the access, copy the code shown into the window.

MRadmin only sees its own area: with Google Drive the files it makes itself (folder "MRadmin Backups"), with OneDrive and Dropbox the app folder (`Apps/<name of the app>`).

### Storage space
When the page opens MRadmin measures the free space of every target. The tile shows **Free: …** - with a size limit as **Free: 164 GB / 200 GB** (what is left up to the limit or until the storage is full). **Details** opens a window with a **pie chart** of the whole storage (backups of MRadmin, other data, free) and an **estimate**: how much is still usable, roughly how big the next backup will be, how many complete backups still fit and whether the retention of the jobs that back up to this target has room when it is full (**Fits**, **Tight** from 90 %, **Does not fit**). S3 does not report a total size - there you only get the numbers without the chart.

Once a day MRadmin also checks whether every target has room for the next backup. If not, a **team notice of the level high** ("Little space for backups") comes; it resolves itself once there is enough room again.

## Restoring
1. Click **Restore** at the backup - or, in the content, **↺** next to a part, folder or file when hovering (then exactly that is chosen).
2. Choose the parts: everything or single worlds, plugins, world data, plugin JARs, server files (or the chosen folder or file).
3. Choose when the server restarts for it (now or with a countdown) and confirm with a 2FA code, passkey or password.

Then this happens:
- MRadmin backs up **the state now** (automatic backup, bubble **A**, "before restore of …", stays 3 days), so you can go back.
- If the backup is not on this machine (SFTP, S3, cloud), MRadmin fetches it into the temporary folder (`backup.temp-folder`).
- The server restarts. The **starter** replaces the chosen parts while Paper is down - the chosen folder is emptied first, so no newer files are left over.
- The result shows afterwards in the console, the log and the Discord log. If it does not work (e.g. damaged file), the server starts with the state it had.

A waiting restore can be **taken back** until the restart (notice at the top of the page).

> [!WARNING]
> Restoring needs the [starter](starter.md). Without it: **download** the backup, stop the server, unpack the ZIP in the server folder (the paths in the ZIP are the paths below the server folder) and start the server again.

## Checking and downloading
- **Check**: reads the whole backup, compares the checksum and every file in the ZIP. The result shows as "checked" or "damaged" at the backup.
- **Download**: the ZIP right from the browser, also from SFTP, S3 or the cloud. Backups hold all plugin configs with their passwords and webhooks - so only those with `mradmin.backup.download` may.
- "**n missing**" at a backup: these files were locked or unreadable while backing up (e.g. open in another program). Which ones, the console says.

## Commands
| Command | What | Permission |
|---|---|---|
| `/mradmin backup` | state: on/off, running backup, last and next backups per job | `mradmin.backup.view` |
| `/mradmin backup list` | the newest 10 backups | `mradmin.backup.view` |
| `/mradmin backup run <job>` | start a job now | `mradmin.backup.run` |
| `/mradmin backup cancel` | stop the running backup | `mradmin.backup.run` |

## Permissions
| Permission | Group | May |
|---|---|---|
| `mradmin.backup.view` | support | see the page Backups and `/mradmin backup` |
| `mradmin.backup.run` | staff | start jobs now, stop the running backup |
| `mradmin.backup.manage` | admin | create and change jobs and targets, pin, check and delete backups |
| `mradmin.backup.download` | admin | download backups |
| `mradmin.backup.restore` | admin | restore backups |

## Settings
General values are in `config.yml` (section `backup`, in the browser under **Configuration → Backups**): `enabled`, `compression-level` (0-9, default 6), `max-mb-per-second`, `upload-mb-per-second`, `restart-wait-minutes`, `temp-folder`.

Jobs and targets are in `plugins/MRadmin/backups.yml`. The page in the browser writes it; by hand works too (then `/mradmin reload`). The file holds passwords and access keys - keep it private.

## Notices
- **Discord log** (events `backup-done`, `backup-failed`, `backup-broken`, `backup-restore-planned`, `backup-restored`, `backup-restore-failed`) and the **log** in the browser.
- **Team notices** in the inbox, as push and as a chat line (also "Little space for backups" from the daily check, level high). Under **Account → Notifications** you choose a **level** per column for "Backups":

| Level | You get |
|---|---|
| **High** | only failures: backup failed or only partly worked, check "damaged", restore failed |
| **Medium** | also: backup done, restore planned and done |
| **Low** | everything: also backup started, skipped (nobody online), check fine, old backups cleaned up |
| **Off** | nothing |

Default: inbox **Medium**, push and game **High**. A failure notice about a job is done as soon as its next backup works.
