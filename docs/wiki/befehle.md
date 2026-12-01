# Befehle

| Befehl | Was er tut | Permission |
|---|---|---|
| `/mradmin` (`/mra`) | Admin-Dashboard · `/mradmin help` zeigt alle Befehle | `mradmin.dashboard` |
| `/report [spieler]` (`/melden`, `/ticket`, `/support`) | Ticket-Menü: Spieler melden, Fehler melden, sonstige Anliegen, eigene Tickets | `mradmin.tickets.create` |
| `/adventkalender` (`/advent`) | Adventskalender: Items der Türchen abholen (ab dem Tag des Türchens, nachholen bis 6. Januar) | `mradmin.advent` |
| `/lootbox` (`/lootboxen`) | Verlorene [Lootboxen](lootboxen.md) als neue Boxen zurückholen | `mradmin.lootbox.open` |
| `/web [status\|devices\|logout\|reset]` (`/me`) | Link und 6-stelliger Code für die eigene Seite · eigenes Konto (Anmeldungen, Geräte) · alle Geräte abmelden · eigene Anmeldungen entfernen (mit Bestätigung) | `mradmin.web.self` oder `mradmin.web` |
| `/web link <Code>` | Stream Deck mit dem eigenen Konto verbinden - zeigt Name und Adresse des Stream Decks; Klick auf **[Nur anzeigen]** oder **[Anzeigen und schalten]** bestätigt | `mradmin.deck` |
| `/sc [nachricht]` | Staff-Chat (ohne Nachricht: an/aus) | `mradmin.staffchat` |
| `/mradmin mode [on\|off\|toggle] [spieler]` · `mode list` | Admin-Modus für dich · für andere · wer ist drin | `mradmin.mode` · `.mode.others` |
| `/mradmin announce [-d] [-q] <text\|vorlage> [werte]` | Ankündigung als Titel, Chat und Actionbar (`-d` auch in Discord, `-q` ohne Ton) | `mradmin.announce` |
| `/mradmin maintenance [status\|on\|schedule\|extend\|off\|refresh]` | Wartung ansehen, starten, planen, verlängern, beenden, Uptime Kuma neu abfragen | `mradmin.maintenance.view` · `.manage` |
| `/mradmin tickets` | Alle Tickets | `mradmin.tickets.view` |
| `/mradmin player <spieler>` · `tp <spieler>` | Spieler-Menü · zu einem Spieler teleportieren | `mradmin.player.view` · `.teleport` |
| `/mradmin status` | Serverzustand | `mradmin.status` |
| `/mradmin mail test <adresse>` | Test-Mail über den eingestellten SMTP-Server | `mradmin.web.manage` |
| `/mradmin discord [test]` | Discord-Status · Testnachricht | `mradmin.admin.discord` |
| `/mradmin storage` | Speicher-Status (yaml, sqlite, mysql) | `mradmin.admin.storage` |
| `/mradmin mute [dauer\|off]` | Team-Meldungen im Spiel stummschalten - ohne Angabe umschalten, mit Dauer (z.B. `1h`) für diese Zeit; Posteingang und Push laufen weiter | `mradmin.notify.mute` |
| `/mradmin map [setup]` | Link zur Karte der Spielerseite · für Admins Zustand von squaremap, squaremap neu einrichten | `mradmin.map` · `mradmin.map.admin` |
| `/mradmin restart [zeit\|now\|cancel] [grund]` · `stop [zeit\|now\|cancel] [grund]` | Server mit Countdown neu starten bzw. stoppen (optional mit Grund), Countdown abbrechen | `mradmin.server.restart` |
| `/mradmin starter [setup [modus]]` | Zustand des [Starters](starter.md), nächster geplanter Neustart, Paper-Update · Starter im Serverordner einrichten | `mradmin.server.restart` · `mradmin.server.setup` |
| `/mradmin backup [list\|run <auftrag>\|cancel]` | [Backups](backups.md): Zustand, die neuesten Backups, Auftrag jetzt starten, laufendes Backup abbrechen | `mradmin.backup.view` · `mradmin.backup.run` |
| `/mradmin events give <spieler> <item> [anzahl]` | Weihnachts-Item an einen Spieler geben (`lebkuchen`, `zuckerstange`, `weihnachtskeks`, `schokonikolaus`, `mandarine`, `erdnuesse`, `punsch`, `deko`) | `mradmin.events.give` |
| `/mradmin lootbox give <spieler> <box> [anzahl]` | [Lootboxen](lootboxen.md) an einen Spieler geben (Box-Kennung, z.B. `1`; jede mit eigener Seriennummer, höchstens 36) | `mradmin.lootbox.give` |
| `/mradmin events [fixgrass]` | [Festliche Events](events.md): Stand anzeigen, verschneit aussehendes Gras ohne Schnee reparieren (Testdatum im Browser unter Inhalte → Festliche Events) | `mradmin.events` |
| `/mradmin reload` · `version` | Config und Sprachdateien neu laden · Version | `mradmin.admin.reload` · `mradmin.version` |

Einzelheiten: [Wartungsarbeiten](wartung.md), [Ankündigungen](ankuendigungen.md), [Dashboard & Admin-Modus](dashboard.md), Web-Befehle unter [Weboberfläche](/docs/WEBOBERFLAECHE.md#einrichten).
