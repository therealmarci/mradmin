# Backups

MRadmin sichert deine **Welten**, die **Plugin-Ordner** und die **Server-Dateien** - zu festen Zeiten, vor Updates oder per Knopfdruck. Jedes Backup ist **eine vollständige ZIP-Datei**, wie bei Backuper. Eingestellt wird alles im Browser unter **Server → Backups**.

> [!NOTE]
> Geplante Backups sind anfangs **aus**. Einschalten: **Server → Konfiguration → Backups → Geplante Backups** (`backup.enabled: true`). Von Hand sichern geht auch ohne.

## Die Seite
- **Oben** die Kennzahlen: geplante Backups an/aus, nächstes und letztes Backup, belegter Platz. Läuft gerade ein Backup, steht darunter der Fortschritt (mit **Abbrechen**).
- **Backup-Browser:** oben eine **Zeitleiste** mit einem Punkt pro Tag, an dem es Backups gibt (Ring = ein angeheftetes dabei, rot = ein beschädigtes; Zeitraum 7, 14, 30 oder 90 Tage). Auch Tage ohne Backup lassen sich anklicken - dann steht dort „Kein Backup verfügbar“. Der Knopf **Datum** daneben öffnet einen Kalender, in dem Tage mit Backups einen blauen Punkt haben; ein Klick springt zu dem Tag. Darunter links die Backups des gewählten Tages (Auftrag, Größe und farbige **Blasen** mit einem Buchstaben: grün **V** geplant und vollständig, grün **I** geplant und nur Änderungen, orange **H** von Hand gestartet, rot **X** angeheftet, violett **A** automatisch erstellt, **B** beschädigt - die Legende steht darunter), rechts das gewählte Backup: Anlass, Dateien, wo es liegt, Art, die Aktionen und sein **Inhalt** - Weltdaten, Welten, Plugins, Server-Dateien mit ihrer Größe. Liegt das Backup auf diesem Rechner, lässt sich der Inhalt bis zu einzelnen Ordnern und Dateien aufklappen. **Aufträge** und **Ziele** stehen unter dem Browser.
- **Aufträge** (▶ = jetzt sichern, Klick = bearbeiten) und **Ziele** (Füllstand, Verbindung testen) stehen als eigene Kacheln unter dem Browser.

## Auf einen Blick
- **Aufträge** legen fest, *was* gesichert wird, *wann* und *wohin*. Du kannst mehrere haben, z.B. „Welten stündlich“ und „alles täglich“. Angelegt werden sie mit einem **Assistenten in drei Seiten**: **Auswahl** (Kacheln Welten, Plugins, Server-Dateien - je an/aus und „Alles“ oder „Auswahl“), **Ziel** (ein oder mehrere Ziele) und **Planung** (Kacheln Wann, Wie, Wie lange). Unten steht immer ein Satz, der den Auftrag zusammenfasst.
- **Ziele** sind die Orte, an denen Backups landen: ein Ordner, ein SFTP-Server (z.B. Hetzner Storage Box), ein S3-Speicher, Google Drive, OneDrive oder Dropbox. Ein Auftrag kann an mehrere Ziele gleichzeitig gehen.
- **Aufbewahrung:** Alte Backups räumt MRadmin selbst weg - nach Regeln wie „das neueste pro Tag für 7 Tage“, dazu eine Größengrenze pro Ziel. **Von Hand gestartete** und **angeheftete** Backups bleiben immer.
- **Wiederherstellen** geht im Browser - ganz oder nur einzelne Welten, Plugins oder Server-Dateien. Der [Starter](starter.md) spielt die Dateien beim Neustart ein.

## Was wird gesichert?
| Teil | Inhalt |
|---|---|
| **Weltdaten** | `level.dat`, Spielerdaten (`players/`), `data/`, Datapacks - gehören zu allen Welten und kommen mit, sobald eine Welt gesichert wird |
| **Welten** | „Alles“ (auch später neue Welten) oder eine Auswahl. Standard: alle außer der Arena-Welt von MRpvp (die baut MRpvp selbst wieder auf) |
| **Plugins** | „Alles“ = alle Ordner in `plugins/` mit Configs und Daten (auch später neue), oder eine Auswahl einzelner Plugin-Ordner. Die Plugin-**JARs** nur, wenn du sie zuschaltest |
| **Server-Dateien** | „Alles“ oder eine Auswahl aus `server.properties`, `bukkit.yml`, `spigot.yml`, `config/` (Paper), Whitelist, Ops, Bans, `mrserver.properties` |

Jede der drei Kacheln lässt sich auch ganz ausschalten - ein Auftrag „nur Welten“ schaltet Plugins und Server-Dateien aus.

**Nie gesichert:** der Ordner des Starters (`plugins/MRadmin/starter/`), `session.lock` und die Backup-Ordner selbst.

**Ausnahmen** (pro Auftrag, ein Muster pro Zeile, relativ zum Serverordner):

| Muster | Bedeutung |
|---|---|
| `logs/` | der Ordner und alles darin |
| `*.lck` | überall, wo eine Datei so heißt |
| `plugins/squaremap/web/` | die gerenderten Kartenbilder (macht squaremap neu) |
| `plugins/x/**/cache/` | `**` = beliebig viele Ordner dazwischen |

Neue Aufträge bringen sinnvolle Ausnahmen schon mit (Logs, Kartenbilder, Caches).

> [!TIP]
> Damit die Welt nicht „halb gespeichert“ im Backup landet, speichert MRadmin vor dem Packen alle Welten und schaltet das automatische Speichern aus, bis ihre Dateien gepackt sind - danach sofort wieder an. Das Packen läuft neben dem Server-Thread. Läuft der Server trotzdem spürbar schlechter, bremse das Lesen mit **Lesen höchstens (MB/s)**.

## Wann wird gesichert?
Pro Auftrag:
- **Feste Uhrzeiten** (z.B. 04:00 und 16:00, Zeitzone `general.timezone`) **oder alle n Stunden** - oder **nur von Hand**.
- **Nur wenn seit dem letzten Backup jemand online war** (Standard an): spart Platz in ruhigen Nächten.
- **Vor Plugin- und Paper-Updates** (Standard an): sobald ein Update heruntergeladen ist, das beim nächsten Neustart eingespielt wird - höchstens einmal pro Stunde.
- **Vor geplanten Neustarts** (Standard aus): beim Start des Countdowns.
- **Jetzt sichern** im Browser oder `/mradmin backup run <auftrag>`.

Es läuft immer nur ein Backup gleichzeitig, weitere warten. Endet ein Neustart-Countdown, während ein Backup läuft, wartet der Neustart bis zu `backup.restart-wait-minutes` (Standard 10) darauf - danach wird das Backup abgebrochen.

## Speicher sparen
- **Bereits Komprimiertes wird nicht noch einmal gepackt:** JARs, Bilder und Archive legt MRadmin ohne erneute Kompression ins ZIP - ein zweites Mal packen spart dort nichts, kostet aber Zeit. Alles andere, auch die Weltdateien (sie enthalten viel Leerraum), wird mit `backup.compression-level` gepackt.
- **Platz sparen** (pro Auftrag, Seite „Planung“, Kachel „Wie“): Zwischen zwei Voll-Backups enthält ein Backup nur die Dateien, die sich seit dem letzten Voll-Backup geändert haben (Blase **I** in der Liste). Wann wieder ein vollständiges Backup entsteht, legt MRadmin selbst fest: einmal pro Woche, bei einer Aufbewahrung unter zwei Wochen öfter (etwa nach der halben Aufbewahrungszeit). Bei stündlichen Backups spart das meist den Großteil des Platzes. Beim Wiederherstellen setzt MRadmin Voll-Backup und Änderungen selbst zusammen; ein Voll-Backup bleibt so lange liegen, wie Änderungs-Backups darauf aufbauen, und wird es gelöscht, gehen diese mit.

> [!NOTE]
> Ein Änderungs-Backup allein (z.B. heruntergeladen) enthält nur die geänderten Dateien - zum Entpacken von Hand brauchst du zuerst das Voll-Backup, auf dem es aufbaut.

## Wie lange bleiben Backups?
Die Aufbewahrung stellst du pro Auftrag auf der Seite **Planung** in der Kachel **Wie lange** ein. Es gibt drei Möglichkeiten:

| Auswahl | Was bleibt |
|---|---|
| **Eigene Regeln** (Standard) | Was eine der angehakten Regeln behält (siehe unten) |
| **Nur die letzten** | Die neuesten *n* Backups |
| **Alle behalten** | Alle - nur die Größengrenze eines Ziels räumt auf |

Die **eigenen Regeln** - jede mit Häkchen und Zahl, sie gelten zusammen:
- **Alle Backups der letzten** *n* Tage
- **Neuestes pro Stunde / Tag / Woche / Monat / Jahr für** *n* Stunden / Tage / Wochen / Monate / Jahre - die Zeit zählt ab jetzt zurück
- **Zusätzlich immer die neuesten** *n* Backups

Standard für neue Aufträge: das neueste pro Tag für 7 Tage, pro Woche für 4 Wochen und pro Monat für 3 Monate - etwa 13 Backups für ein Vierteljahr. Unter den Regeln zeigt **Was bleibt** auf einer Zeitachse, welche Stände übrig bleiben, wie viele es sind und wie viel Platz sie etwa brauchen. Mit **Platz sparen** sind dort volle Backups groß und Änderungs-Backups klein gezeichnet.

Das allerneueste Backup bleibt immer. Außerhalb der Regeln stehen:
- **Von Hand gestartet** (orange Blase **H**, „Jetzt sichern“ oder `/mradmin backup run`, egal welcher Auftrag): MRadmin löscht es nie von selbst.
- **Angeheftet** (rote Blase **X**) mit einer Notiz wie „vor dem Update auf 26.4“: ebenfalls nie.
- **Vor einem Update** (Blase **A**, Backup vor Plugin- oder Paper-Updates): wird nach **48 Stunden** gelöscht.
- **Vor einer Wiederherstellung** (Blase **A**): wird nach **3 Tagen** gelöscht.

Willst du ein automatisch erstelltes Backup behalten, hefte es an.

Pro Ziel gibt es zusätzlich **Höchstens (GB)**: Wird es überschritten, gehen die ältesten Backups, bis es passt - nie angeheftete, von Hand gestartete oder das neueste.

## Ziele einrichten
Neue Ziele legst du unter **Ziele → + Neu** mit einem Assistenten an, aufgebaut wie der für Aufträge: oben Name und Kennung, dann drei Seiten **Art** (Ordner, SFTP, S3 oder eine Cloud), **Zugang** (Pfad, Server und Anmeldung bzw. bei der Cloud eine Anleitung und die Daten deiner App) und **Platz** (ohne Grenze oder höchstens n GB). Bei einer Cloud öffnet sich nach dem Anlegen gleich die Anmeldung.

### Ordner
Ein Ordner auf diesem Rechner, relativ zum Serverordner (Standard `backups`) oder absolut - auch ein eingehängtes NAS. Er darf nicht der Serverordner selbst sein und nicht in einer Welt oder in `plugins/` liegen.

### SFTP (z.B. Hetzner Storage Box)
Server, Port, Benutzer und Passwort **oder** privater SSH-Schlüssel, dazu der Ordner auf dem Server. Beim ersten **Verbindung testen** zeigt MRadmin den **Schlüssel des Servers** (`SHA256:…`). Vergleiche ihn mit dem deines Anbieters und bestätige ihn - danach verbindet sich MRadmin nur noch mit genau diesem Server. Ändert sich der Schlüssel, schlägt jede Verbindung fehl, bevor das Passwort gesendet wird.

> [!TIP]
> Hetzner Storage Box: Server `uXXXXX.your-storagebox.de`, Benutzer `uXXXXX`, Port 23 (oder 22). SFTP muss in der Robot-Oberfläche der Storage Box eingeschaltet sein.

### S3
Endpunkt, Region, Bucket, optional ein Unterordner, Access Key und Secret Key. Passt zu Amazon S3, Backblaze B2, Wasabi, Cloudflare R2, MinIO, Hetzner Object Storage und anderen S3-kompatiblen Speichern. **Pfad-Adressen** brauchen manche Anbieter (z.B. MinIO).

### Google Drive, OneDrive, Dropbox
Jeder Server nutzt **seine eigene App** beim Anbieter - MRtechnology hat keinen Zugriff auf deine Daten. Die Anleitung steht im Browser direkt im Fenster des Ziels; kurz:

| Anbieter | App anlegen | Eintragen |
|---|---|---|
| **Google Drive** | [Google Cloud Console](https://console.cloud.google.com/apis/credentials): Projekt, Google Drive API aktivieren, Zustimmungsbildschirm „Extern“ und **„In Produktion“** (sonst läuft die Anmeldung nach 7 Tagen ab), OAuth-Client-ID vom Typ „Fernseher und Geräte mit begrenzter Eingabe“ | Client-ID und Client-Secret |
| **OneDrive** | [Microsoft Entra](https://entra.microsoft.com/#view/Microsoft_AAD_RegisteredApps/ApplicationsListBlade): App-Registrierung für alle Kontotypen, „Öffentliche Clientflows zulassen“ = Ja, Berechtigungen Files.ReadWrite.AppFolder, User.Read, offline_access | Anwendungs-(Client)-ID, Tenant `common` |
| **Dropbox** | [App Console](https://www.dropbox.com/developers/apps): „Scoped access“ + „App folder“, Berechtigungen files.content.write, files.content.read, account_info.read | App key |

Danach am Ziel auf **Verbinden** klicken:
- **Google Drive, OneDrive:** MRadmin zeigt einen Code - auf der Seite des Anbieters eingeben und bestätigen, das Fenster schließt sich von selbst.
- **Dropbox:** Link öffnen, Zugriff erlauben, den angezeigten Code ins Fenster kopieren.

MRadmin sieht nur seinen eigenen Bereich: bei Google Drive die Dateien, die es selbst anlegt (Ordner „MRadmin Backups“), bei OneDrive und Dropbox den App-Ordner (`Apps/<Name der App>`).

### Speicherplatz
Beim Öffnen der Seite misst MRadmin bei jedem Ziel den freien Platz. Die Kachel zeigt **Frei: …** - mit Größengrenze als **Frei: 164 GB / 200 GB** (was bis zur Grenze bzw. bis der Speicher voll ist noch geht). **Details** öffnet ein Fenster mit einem **Kuchendiagramm** des ganzen Speichers (Backups von MRadmin, andere Daten, frei) und einer **Einschätzung**: wie viel noch nutzbar ist, wie groß das nächste Backup etwa wird, wie viele volle Backups noch passen und ob die Aufbewahrung der Aufträge, die auf dieses Ziel sichern, voll ausgebaut Platz hat (**Passt**, **Knapp** ab 90 %, **Passt nicht**). S3 meldet keine Gesamtgröße - dort gibt es nur die Zahlen ohne Diagramm.

Einmal am Tag prüft MRadmin zusätzlich, ob auf jedem Ziel noch Platz für das nächste Backup ist. Wenn nicht, kommt eine **Team-Meldung der Stufe Hoch** („Wenig Platz für Backups“); sie erledigt sich, sobald wieder genug Platz ist.

## Wiederherstellen
1. Am Backup auf **Wiederherstellen** klicken - oder im Inhalt beim Drüberfahren auf **↺** neben einem Teil, Ordner oder einer Datei (dann ist genau das vorgewählt).
2. Teile wählen: alles oder einzelne Welten, Plugins, Weltdaten, Plugin-JARs, Server-Dateien (bzw. den gewählten Ordner oder die Datei).
3. Zeitpunkt für den Neustart wählen (sofort oder mit Countdown) und mit 2FA-Code, Passkey oder Passwort bestätigen.

Dann passiert Folgendes:
- MRadmin sichert **den jetzigen Stand** (automatisches Backup, Blase **A**, „before restore of …“, bleibt 3 Tage), damit du zurück kannst.
- Liegt das Backup nicht auf diesem Rechner (SFTP, S3, Cloud), holt MRadmin es in den Zwischenordner (`backup.temp-folder`).
- Der Server startet neu. Der **Starter** ersetzt die gewählten Teile, solange Paper aus ist - der gewählte Ordner wird dabei vorher geleert, damit keine neueren Dateien übrig bleiben.
- Das Ergebnis steht danach in der Konsole, im Protokoll und im Discord-Log. Klappt es nicht (z.B. Datei beschädigt), startet der Server mit dem bisherigen Stand.

Eine wartende Wiederherstellung lässt sich bis zum Neustart **zurücknehmen** (Hinweis oben auf der Seite).

> [!WARNING]
> Wiederherstellen braucht den [Starter](starter.md). Ohne ihn: Backup **herunterladen**, Server stoppen, die ZIP im Serverordner entpacken (die Pfade in der ZIP sind die Pfade unter dem Serverordner) und den Server wieder starten.

## Prüfen und herunterladen
- **Prüfen**: liest das ganze Backup, vergleicht die Prüfsumme und jede Datei in der ZIP. Das Ergebnis steht als „geprüft“ oder „beschädigt“ am Backup.
- **Herunterladen**: die ZIP direkt aus dem Browser, auch von SFTP, S3 oder der Cloud. Die Backups enthalten alle Plugin-Configs samt Passwörtern und Webhooks - deshalb darf das nur, wer `mradmin.backup.download` hat.
- „**n fehlen**“ am Backup: Diese Dateien waren beim Sichern gesperrt oder nicht lesbar (z.B. von einem anderen Programm geöffnet). Welche, steht in der Konsole.

## Befehle
| Befehl | Was | Permission |
|---|---|---|
| `/mradmin backup` | Zustand: an/aus, laufendes Backup, letzte und nächste Backups pro Auftrag | `mradmin.backup.view` |
| `/mradmin backup list` | die neuesten 10 Backups | `mradmin.backup.view` |
| `/mradmin backup run <auftrag>` | Auftrag jetzt starten | `mradmin.backup.run` |
| `/mradmin backup cancel` | laufendes Backup abbrechen | `mradmin.backup.run` |

## Permissions
| Permission | Gruppe | Darf |
|---|---|---|
| `mradmin.backup.view` | support | Seite Backups und `/mradmin backup` ansehen |
| `mradmin.backup.run` | staff | Aufträge jetzt starten, laufendes Backup abbrechen |
| `mradmin.backup.manage` | admin | Aufträge und Ziele anlegen und ändern, Backups anheften, prüfen und löschen |
| `mradmin.backup.download` | admin | Backups herunterladen |
| `mradmin.backup.restore` | admin | Backups wiederherstellen |

## Einstellungen
Allgemeine Werte stehen in der `config.yml` (Abschnitt `backup`, im Browser unter **Konfiguration → Backups**): `enabled`, `compression-level` (0-9, Standard 6), `max-mb-per-second`, `upload-mb-per-second`, `restart-wait-minutes`, `temp-folder`.

Aufträge und Ziele stehen in `plugins/MRadmin/backups.yml`. Die Seite im Browser schreibt sie; von Hand geht es auch (danach `/mradmin reload`). Die Datei enthält Passwörter und Zugangsschlüssel - halte sie privat.

## Meldungen
- **Discord-Log** (Ereignisse `backup-done`, `backup-failed`, `backup-broken`, `backup-restore-planned`, `backup-restored`, `backup-restore-failed`) und **Protokoll** im Browser.
- **Team-Meldungen** im Posteingang, als Push und als Chatzeile (auch „Wenig Platz für Backups“ aus der täglichen Prüfung, Stufe Hoch). Unter **Konto → Benachrichtigungen** wählst du für „Backups“ pro Spalte eine **Stufe**:

| Stufe | Du bekommst |
|---|---|
| **Hoch** | nur Fehler: Backup fehlgeschlagen oder nur teilweise geklappt, Prüfung „beschädigt“, Wiederherstellung fehlgeschlagen |
| **Mittel** | dazu: Backup fertig, Wiederherstellung geplant und fertig |
| **Niedrig** | alles: dazu Backup gestartet, übersprungen (niemand online), Prüfung in Ordnung, alte Backups aufgeräumt |
| **Aus** | nichts |

Standard: Posteingang **Mittel**, Push und Spiel **Hoch**. Eine Fehlermeldung zu einem Auftrag erledigt sich, sobald sein nächstes Backup klappt.
