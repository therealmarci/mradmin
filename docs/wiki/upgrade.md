# Neue Minecraft-Version

Kommt eine neue Minecraft-Version, stellt MRadmin deinen Server auf Knopfdruck um: Paper, alle MRtechnology-Plugins und - wenn du einen hast - den Warteraum. Vorher wird der ganze Server-Ordner kopiert, damit du jederzeit zurück kannst.

> [!NOTE]
> **Nichts passiert von selbst.** Du entscheidest, ob und wann. Willst du auf deiner Version bleiben, bleibst du darauf - MRadmin drängt nicht.

## Was du siehst
Unter **Server → Hauptserver → Steuerung** erscheint eine Kachel **Neue Minecraft-Version**, sobald es etwas zu sagen gibt (MRadmin schaut 2 Minuten nach dem Start und dann alle 6 Stunden nach, **Neu prüfen** geht sofort):

| Zustand | Bedeutung |
|---|---|
| **In Arbeit** | Paper hat die neue Version schon, aber noch nicht alles ist bereit. Die Kachel zählt auf, was fehlt: Paper erst Alpha, ein Plugin gibt es noch nicht für die neue Version, MRtechnology hat sie noch nicht freigegeben, Java zu alt. Du musst nichts tun. |
| **Bereit** | Paper und alle deine MRtechnology-Plugins gibt es für die neue Version, MRtechnology hat sie freigegeben. Der Knopf **Upgrade auf …** erscheint. |
| **Beta-Upgrade** | Wie „Bereit“, aber Paper oder ein Plugin gibt es erst als Beta. Fehler sind möglich - wer sicher gehen will, wartet, bis daraus ein normales Upgrade wird. |
| **Supportende** | Paper aktualisiert deine Minecraft-Version nicht mehr. Dein Server läuft weiter, bekommt aber keine Paper-Updates (auch keine Sicherheits-Fixes). |

Wenn ein Upgrade in Arbeit oder bereit ist und wenn Papers Support endet, bekommen Admins **einmal** eine Meldung im Posteingang (Art „Neue Minecraft-Version“ unter Konto → Benachrichtigungen); das Supportende steht zusätzlich im Discord-Admin-Log.

## Das Upgrade
Der Knopf öffnet einen Assistenten in vier Schritten:
1. **Was passiert** - kurz erklärt, dazu bei einem Beta-Upgrade, was noch Beta ist, und ggf. ein Hinweis von MRtechnology.
2. **Prüfung** - Starter läuft, Java reicht, genug Platz für die Kopie (Ordnergröße + 10 %), die Velocity-Version (falls eingetragen), der Warteraum und deine anderen Plugins: Gibt es für ein fremdes Plugin keine Version für die neue Minecraft-Version, siehst du eine Warnung - aufhalten tut sie nichts. Rote Punkte (z.B. kein Platz) sperren das Upgrade.
3. **Wann** - sofort oder mit Countdown (wie ein Neustart), und **wohin die Kopie** kommt. Leer = neben dem Server-Ordner (`Server-mc26.3-<datum>`); ein anderer Ordner, z.B. auf einer anderen Platte, geht auch - er darf nur noch nicht existieren und nicht im Server-Ordner liegen.
4. **Bestätigen** - Häkchen setzen und noch einmal anmelden (2FA-Code, Passkey oder Passwort).

Dann lädt MRadmin alles herunter (nur aus den offiziellen Quellen, jede Datei mit Prüfsumme). Erst wenn alles da ist, startet der Countdown. Beim Neustart stoppt der [Starter](starter.md) den Server, **kopiert den ganzen Ordner** (ohne MRadmins Backup-Ordner und Papers `cache/`), tauscht Paper und die Plugins aus und startet auf der neuen Version. Minecraft wandelt die Welten beim ersten Start um - das kann dauern.

> [!WARNING]
> Spieler brauchen danach einen Client der neuen Version, mit MRtoolbar- oder MRwaypoints-Mod auch deren neue Version.

## Warteraum und Velocity
- **Velocity** aktualisierst du selbst - vor dem Upgrade. Trag unter **Konfiguration → Starter & geplante Neustarts** die Adresse des Proxys ein (`server.upgrade.proxy-address`, z.B. `10.0.0.5:25565`), dann prüft MRadmin, bis zu welcher Minecraft-Version er reicht. Das geht nur, wenn Velocity seine eigene Version meldet (`ping-passthrough` nicht auf `all`).
- **Der Warteraum** folgt von selbst, sobald der Hauptserver auf der neuen Version läuft: Er lädt seine Dateien selbst, bittet Wartende, sich mit der neuen Version neu zu verbinden, und stellt um, wenn niemand mehr wartet - ebenfalls mit Kopie. Dafür muss er unter dem Starter laufen.

## Zurück
Solange die Kopie da ist, steht in der Kachel **Zurück auf …**: Nach erneuter Anmeldung und Countdown wird die Kopie wieder zum Server. Alles, was seit dem Upgrade passiert ist, geht dabei verloren; der umgestellte Server bleibt als Ordner `…-discarded-<zeit>` daneben liegen.

Startet der Server nach dem Upgrade gar nicht, geht es auf dem Rechner: `./mrserver.sh rollback --yes` (Windows `mrserver rollback --yes`). Auf dem Warteraum genauso.

Die Kopie bleibt, bis du sie mit **Kopie löschen** entfernst - MRadmin erinnert nicht daran.

## Ohne Starter
Ohne den [Starter](starter.md) zeigt MRadmin nur den Zustand. Dann von Hand: Server stoppen, Ordner kopieren, Paper und alle MRtechnology-Plugins für die neue Version aus den [Downloads](https://mrtechnology.marcelr.at/download/mradmin/) holen, starten.

## Permission und Einstellungen
- `mradmin.server.upgrade` (in `mradmin.groups.admin`): Kachel sehen, prüfen, upgraden, zurück, Kopie löschen.
- `server.upgrade.enabled` (Standard an): aus = keine Prüfung, keine Kachel, keine Meldungen.
- `server.upgrade.proxy-address`: Adresse des Velocity-Proxys für die Versionsprüfung (leer = nicht prüfen).
