# Lootboxen

Lootboxen sind Kisten-Items mit einer Überraschung: ein Rechtsklick öffnet sie, und du bekommst zufällig Items aus ihrem Pool. Es gibt drei Boxen – **Tier 1** (gewöhnlich) bis **Tier 3** (episch) – und sie gibt es das ganze Jahr, nicht nur zu Weihnachten. Eingestellt wird alles im Browser unter **Inhalte → Lootboxen** (Permission `mradmin.lootbox`, in `mradmin.groups.admin`).

## Für Spieler

- **Öffnen:** Box in die Hand nehmen und **Rechtsklick**. Die Items rollen kurz durch ein kleines Menü und bleiben beim Gewinn stehen – der Gewinn liegt sofort in deinem Inventar, du kannst das Menü auch gleich schließen.
- **Was drin sein kann:** steht auf der Box (Hover), mit der Chance in Prozent.
- **Platz:** Die Box öffnet nur, wenn genug Plätze frei sind (so viele, wie sie Items gibt).
- **Nicht im Kreativmodus:** Im Kreativ- oder Zuschauermodus und im Admin-Modus lässt sich keine Box öffnen.
- **Jede Box nur einmal:** Jede Box hat eine Seriennummer. Eine kopierte Box ist ungültig – sie wird beim Öffnen entfernt, und das Team erfährt davon.
- **Woher:** aus dem Adventskalender oder vom Team. Lootboxen lassen sich nicht aufstellen.

## Für Admins

### Reiter Boxen

Oben wählst du eine der drei Boxen, darunter stellst du sie ein:

| Feld | Bedeutung |
|---|---|
| Name | Leer = Standardname (Gewöhnliche / Seltene / Epische Lootbox). Farben mit MiniMessage, z.B. `<gold>Winterbox`. |
| Beschreibung | Steht auf dem Item über den möglichen Gewinnen. |
| Items pro Öffnung | 1-9 Items werden gezogen. |
| Lässt sich öffnen | Aus = diese Box bleibt zu (sie bleibt aber im Inventar). |
| Bild im Resource Pack | Eigene Pixelart pro Tier (Holz-, Eisen- und Goldkiste); eigenes Bild hochladbar wie bei den [Weihnachts-Items](events.md#reiter-items). |
| Pool | Bis zu 45 Items aus dem Item-Editor (wie im Kit-Editor von MRpvp), jedes mit einem **Gewicht**. |

**So wird gezogen:** Chance = Gewicht ÷ Summe aller Gewichte des Pools. Beispiel: Brot 70, Eisen 25, Diamant 5 → 70 %, 25 %, 5 %. Bei mehreren Items pro Öffnung wird jedes einzeln gezogen, ein Item kann also mehrfach kommen. Für Tier 3 nimmst du wertvollere Items bzw. gibst den guten Items mehr Gewicht.

Änderungen gelten sofort – auch Boxen, die Spieler schon haben, zeigen nach dem Speichern bzw. beim nächsten Betreten den neuen Namen und die neuen Chancen.

### Vergeben

- **Befehl:** `/mradmin lootbox give <spieler> <1|2|3> [anzahl]` (Permission `mradmin.lootbox.give`, in `mradmin.groups.admin`), höchstens 36 auf einmal.
- **Adventskalender:** unter Inhalte → Festliche Events → Adventskalender gibt es die drei Boxen als Schnellauswahl.
- Eine Box kann auch im Pool einer anderen Box liegen.

Erst beim Vergeben bekommt eine Box ihre **Seriennummer** – Boxen im Adventskalender oder in einem Pool sind nur Vorlagen.

### Schutz vor Missbrauch

- **Seriennummer:** Jede vergebene Box hat eine eindeutige Nummer, die MRadmin sich merkt. Eine Nummer lässt sich **nur einmal öffnen**.
- **Kopien:** Eine Box mit unbekannter oder schon geöffneter Nummer (im Kreativmodus kopiert, über einen Fehler verdoppelt) wird beim Öffnen **abgelehnt und entfernt**. Das Team bekommt eine Meldung (Art „Lootboxen“ unter Konto → Benachrichtigungen).
- **Kein Kreativ- und Admin-Modus:** Wer sich Boxen aus dem Kreativ-Inventar holt, kann sie nicht öffnen.
- **Protokoll:** Vergeben (wer, an wen), Öffnen (mit Gewinn) und abgelehnte Kopien stehen im **Protokoll** von MRadmin und – je nach Einstellung – im Discord-Admin-Log (Ereignisse `lootbox-given`, `lootbox-opened` (Discord standardmäßig aus), `lootbox-copy`).
- **Viele Öffnungen:** Öffnet ein Spieler `lootbox.burst-count` (10) Boxen innerhalb von `lootbox.burst-minutes` (10) Minuten, bekommt das Team eine Meldung.

### Reiter Auswertung

Alle Vorgänge der letzten Zeit mit Filtern nach Zeitraum, Box, Art (Vergeben, Geöffnet, Kopie, **Auffällig**) und Suche nach Spieler oder Seriennummer. Oben pro Tier: vergeben, geöffnet, noch ungeöffnet, Kopien. **Auffällig** sind: viele Öffnungen eines Spielers in kurzer Zeit, abgelehnte Kopien und Boxen, die sich ein Team-Mitglied selbst gegeben hat. Die Auswertung behält Einträge `lootbox.log-days` (90) Tage.

### Einstellungen

| Schlüssel | Standard | Bedeutung |
|---|---|---|
| `lootbox.enabled` | `true` | Aus = keine Box lässt sich öffnen |
| `lootbox.animation` | `true` | Kurze Animation beim Öffnen |
| `lootbox.burst-count` | `10` | So viele Öffnungen eines Spielers … (0 = nie melden) |
| `lootbox.burst-minutes` | `10` | … in so vielen Minuten melden sich beim Team |
| `lootbox.log-days` | `90` | So lange bleibt die Auswertung |

Permissions: `mradmin.lootbox` (Boxen und Auswertung im Browser), `mradmin.lootbox.give` (Befehl), `mradmin.lootbox.open` (öffnen, in `mradmin.player`).
