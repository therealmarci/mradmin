# Lootboxen

Lootboxen sind Kisten-Items mit einer Überraschung: Ein Rechtsklick öffnet sie, und du bekommst zufällig Items aus ihrem Pool. Es gibt sie das ganze Jahr, nicht nur zu Weihnachten. Eingerichtet wird alles im Browser unter **Inhalte → Lootboxen** (Permission `mradmin.lootbox`, in `mradmin.groups.admin`).

## Für Spieler

- **Öffnen:** Box in die Hand nehmen und **Rechtsklick**. Die Items rollen kurz durch ein kleines Menü und bleiben beim Gewinn stehen. Dann kommt der Gewinn in dein Inventar; schließt du das Menü vorher, bekommst du ihn sofort.
- **Was drin sein kann:** steht auf der Box (Hover), mit der Chance in Prozent.
- **Platz:** Die Box öffnet nur, wenn genug Plätze frei sind (so viele, wie sie Items gibt).
- **Nicht im Kreativmodus:** Im Kreativ- oder Zuschauermodus und im Admin-Modus lässt sich keine Box öffnen.
- **Jede Box nur einmal:** Jede Box hat eine Seriennummer. Eine kopierte Box ist ungültig – sie wird beim Öffnen entfernt, und das Team erfährt davon.
- **Verloren?** Gedroppte Boxen nehmen keinen Schaden (Feuer, Lava, Kaktus, Explosionen) und verschwinden nicht. Geht trotzdem eine verloren (z.B. ins Void gefallen), bekommst du sie mit **`/lootbox`** als neue Box zurück. Die alte gilt dann nicht mehr.
- **Woher:** aus dem Adventskalender, aus anderen Lootboxen oder vom Team. Lootboxen lassen sich nicht aufstellen.

## Für Admins

### Reiter Lootboxen

Hier steht **jede vergebene Lootbox als eigene Zeile** – eine Zeile pro Seriennummer: Box, Besitzer, wann und von wem vergeben, und ihr Status (**Offen**, **Geöffnet** mit den Gewinnen, **Verloren**, **Ersetzt**, dazu ein Hinweis, wenn jemand eine Kopie davon öffnen wollte). Ein Klick auf die Zeile klappt ihren **ganzen Verlauf** auf (vergeben, verloren, ersetzt, geöffnet, Kopie-Versuche) mit Links zum Spieler und zur alten bzw. neuen Box bei einem Ersatz.

Das Suchfeld findet **alles**: Seriennummer, Spielername, UUID, wer die Box vergeben hat, Gewinne, Boxname. Die Knöpfe darüber filtern nach Zeitraum und Status (**Mit Kopien** zeigt Boxen, von denen eine Kopie geöffnet werden sollte). Oben stehen die Zahlen aller Boxen.

### Reiter Boxen

Die **Arten** von Lootboxen als Kacheln: Name, Seltenheit, an/aus, Zahlen (offen, geöffnet, verloren, Kopien), Größe des Pools. **+ Neue Lootbox** legt eine Box mit Name und Seltenheit an; danach füllst du sie. Neue Boxen sind zuerst aus, bis du sie einschaltest.

Ein Klick auf die Kachel öffnet die Box mit zwei Reitern: **Lootboxen** (alle vergebenen Boxen dieser Art, wie oben) und **Einstellungen**:

| Feld | Bedeutung |
|---|---|
| Bild | Eigenes Bild hochladen (quadratisches PNG, 16-256 Pixel); sonst das Bild der Seltenheit. |
| Name | Leer = Standardname der Seltenheit. Farben mit MiniMessage, z.B. `<gold>Winterbox`. |
| Beschreibung | Steht auf dem Item über den möglichen Gewinnen. |
| Seltenheit | Gewöhnlich, Selten oder Episch – gibt Farbe und Standardbild vor (Holz-, Eisen-, Goldkiste). Den Inhalt bestimmst du selbst. |
| Items pro Öffnung | 1-9 Items werden gezogen. |
| Lässt sich öffnen | Aus = diese Box bleibt zu (sie bleibt aber im Inventar). |
| Pool | Bis zu 45 Items, jedes mit einem **Gewicht**. Im Item-Editor stehen oben die **Weihnachts-Items** und die **anderen Lootboxen** zur Auswahl. |

**So wird gezogen:** Chance = Gewicht ÷ Summe aller Gewichte des Pools. Beispiel: Brot 70, Eisen 25, Diamant 5 → 70 %, 25 %, 5 %. Bei mehreren Items pro Öffnung wird jedes einzeln gezogen, ein Item kann also mehrfach kommen. Änderungen gelten sofort, auch für Boxen, die Spieler schon haben.

**Löschen:** eigene Boxen ja; Boxen, die Spieler davon noch haben, lassen sich danach nicht mehr öffnen. Die drei Standardboxen lassen sich bearbeiten, aber nicht löschen.

### Die Standardboxen

| Box | Items pro Öffnung | Inhalt |
|---|---|---|
| Gewöhnliche Lootbox | 2 | Steak, Brot, Kohle, Fackeln, Eisen, Erfahrungsfläschchen, Pfeile, Redstone, goldene Karotten, selten ein Diamant oder eine Seltene Lootbox |
| Seltene Lootbox | 2 | Diamanten, Gold, Smaragde, goldene Äpfel, Enderperlen, Erfahrungsfläschchen, Bücher (Effizienz IV, Haltbarkeit III, Schutz IV), Namensschild, selten eine Epische Lootbox |
| Epische Lootbox | 1 | Netheritbarren, Diamanten, verzauberter goldener Apfel, Totem der Unsterblichkeit, Buch Reparatur, Shulkerkiste, Netherit-Schmiedevorlage, Herz des Meeres, Netherstern, selten Elytren |

Alles lässt sich anpassen.

### Vergeben

- **Befehl:** `/mradmin lootbox give <spieler> <box> [anzahl]` (Permission `mradmin.lootbox.give`, in `mradmin.groups.admin`), höchstens 36 auf einmal. `<box>` ist die Kennung der Box (Standardboxen `1`, `2`, `3`; eigene Boxen z.B. `winterbox` – steht in den Einstellungen der Box).
- **Adventskalender:** Im Item-Editor des Adventskalenders stehen oben die Lootboxen und die Weihnachts-Items zur Auswahl.
- **Box aus Box:** Eine Lootbox kann im Pool einer anderen liegen.

Erst beim Vergeben bekommt eine Box ihre **Seriennummer** – Boxen im Adventskalender oder in einem Pool sind nur Vorlagen.

### Schutz vor Missbrauch

- **Seriennummer:** Jede vergebene Box hat eine eindeutige Nummer, die MRadmin sich mit dem Besitzer merkt. Eine Nummer lässt sich **nur einmal öffnen**.
- **Kopien:** Eine Box mit unbekannter, schon geöffneter oder ersetzter Nummer (im Kreativmodus kopiert, über einen Fehler verdoppelt) wird beim Öffnen **abgelehnt und entfernt**. Das Team bekommt eine Meldung (Art „Lootboxen“ unter Konto → Benachrichtigungen).
- **Kein Kreativ- und Admin-Modus:** Wer sich Boxen aus dem Kreativ-Inventar holt, kann sie nicht öffnen.
- **Verlust:** Gedroppte Boxen sind unzerstörbar und verschwinden nicht. Ist eine trotzdem weg (Void, entfernt), steht sie als **verloren** im Verlauf; der Spieler, der sie gedroppt hat, bekommt sie mit `/lootbox` als neue Box mit neuer Nummer zurück (beim Betreten wird er daran erinnert). Die alte Nummer gilt danach als Kopie.
- **Protokoll:** Vergeben, Öffnen (mit Gewinn), Ersetzen und abgelehnte Kopien stehen im **Protokoll** von MRadmin und – je nach Einstellung – im Discord-Admin-Log (Ereignisse `lootbox-given`, `lootbox-opened` (Discord standardmäßig aus), `lootbox-copy`).
- **Viele Öffnungen:** Öffnet ein Spieler `lootbox.burst-count` (10) Boxen innerhalb von `lootbox.burst-minutes` (10) Minuten, bekommt das Team eine Meldung.

### Ticket „Lootbox“

Spieler melden Probleme mit einer Lootbox über die Ticketkategorie **Lootbox** (`/report`). Das [Log des Tickets](tickets.md) bekommt den Reiter **Lootboxen** mit allen Boxen des Spielers, ihrem Status und dem ganzen Verlauf – bei Lootbox-Tickets öffnet das Log gleich dort. Dieser Teil bleibt auf dem Server und geht nicht mit, wenn du ein Ticket an MRtechnology weiterleitest.

### Einstellungen

| Schlüssel | Standard | Bedeutung |
|---|---|---|
| `lootbox.enabled` | `true` | Aus = keine Box lässt sich öffnen |
| `lootbox.animation` | `true` | Kurze Animation beim Öffnen |
| `lootbox.burst-count` | `10` | So viele Öffnungen eines Spielers … (0 = nie melden) |
| `lootbox.burst-minutes` | `10` | … in so vielen Minuten melden sich beim Team |
| `lootbox.log-days` | `90` | So lange bleibt der Verlauf |

Permissions: `mradmin.lootbox` (Lootboxen im Browser), `mradmin.lootbox.give` (Befehl), `mradmin.lootbox.open` (öffnen und `/lootbox`, in `mradmin.player`).
