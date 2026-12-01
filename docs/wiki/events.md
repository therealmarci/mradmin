# Festliche Events

Zur Weihnachtszeit bekommt dein Server einen Winterlook – im Browser und im Spiel. Eingestellt wird alles im Browser unter **Inhalte → Festliche Events** (Permission `mradmin.events`, in `mradmin.groups.admin`). Später kommen dort weitere Events dazu (z.B. Ostern).

## Für Spieler

- **Adventskalender:** Mit `/adventkalender` (auch `/advent`) öffnest du den Kalender mit 24 Türchen. Ab dem 1. Dezember geht jeden Tag ein Türchen auf; ein Klick holt die Geschenke ins Inventar. Verpasste Türchen kannst du **bis zum 6. Januar nachholen**, jedes Türchen einmal. Ist dein Inventar zu voll, bleibt das Türchen offen – nichts fällt auf den Boden. Hast du noch nicht abgeholte Türchen, erinnert dich der Server bei jedem Betreten und um Mitternacht (wenn das nächste Türchen aufgeht) mit einer Chatzeile – ein Klick öffnet den Kalender. Auf der Startseite im Browser siehst du die Türchen auch, abholen geht aber nur im Spiel.
- **Gruß:** An Adventssonntagen, vom 24. bis 27. Dezember, an Silvester und an Neujahr begrüßt dich der Server beim Betreten mit einer kurzen Chatzeile (z.B. „Schönen 2. Advent“) und für eine halbe Minute mit einer kleinen Bossbar – im Advent mit den Tagen bis Weihnachten.
- **Schnee:** Vom 23. Dezember bis 2. Januar liegt in der ganzen Oberwelt Schnee, und etwa 20 Minuten pro Stunde schneit es. Wasser friert dabei nicht zu, und es bleibt höchstens eine dünne Schicht liegen. Danach räumt der Server diesen Schnee wieder weg.
- **Schnee am Chunkloader:** In dieser Zeit gibt es in den Einstellungen deines Chunkloaders (MRchunks) den Knopf **❄ Schnee entfernen** – er entfernt den Event-Schnee im Bereich des Loaders und hält ihn bis Januar schneefrei. Normaler Schnee (verschneite Biome, selbst gesetzter) bleibt immer unangetastet.
- **Weihnachts-Items:** Lebkuchen, Zuckerstange, Weihnachtskeks, Schokonikolaus, Mandarinen und Erdnüsse kann man essen (sie sättigen wie eine Goldkarotte), den Punsch trinkt man – er tut gut (z.B. Regeneration und Tempo), die leere Flasche bleibt; die Weihnachtsdeko mit Servername und Jahr lässt sich aufstellen und ist ein Sammelstück. Es gibt sie im Adventskalender oder vom Team.
- **Feuerwerk:** Am 31. Dezember und 1. Januar leuchtet nachts im Spiel immer wieder Feuerwerk am Himmel - zu sehen, aber ohne Knall.

## Für Admins

### Reiter Winter

| Einstellung | Schlüssel | Bedeutung |
|---|---|---|
| Winterlook | `events.winter.mode` | **Aus** (`none`) · **Automatisch** (`auto`, vom 1. Advent bis 6. Januar) · **Immer** (`winter`). „Aus“ schaltet auch alles im Spiel ab. |
| Gruß beim Betreten | `events.winter.greeting` | Chatzeile und kurz eine Bossbar an besonderen Tagen, nur für den Spieler, einmal am Tag |
| Schnee | `events.winter.snow` | Echter Schnee vom 23. Dezember bis 2. Januar (siehe unten) |
| Feuerwerk | `events.winter.fireworks` | Feuerwerk aus Partikeln am 31. Dezember und 1. Januar, nur in Minecraft-Nächten, lautlos |

Was der Winterlook im Browser zeigt, steht in der Anleitung der [Weboberfläche](https://mrtechnology.marcelr.at/wiki/mradmin/web/#winterlook).

### Reiter Adventskalender

24 Türchen, je mit einem **Text** (Markdown, bis 600 Zeichen) und bis zu **9 Items** aus dem Item-Editor (wie im Kit-Editor von MRpvp). Das Widget **Adventskalender** auf der Startseite zeigt die Texte und Items geöffneter Türchen; den Inhalt noch geschlossener Türchen schickt der Server gar nicht erst mit. Abgeholt wird nur im Spiel (`/adventkalender`, Permission `mradmin.advent`, in `mradmin.player`). Wer was abgeholt hat, merkt sich MRadmin pro Weihnachtszeit – im nächsten Jahr beginnt alles von vorn.

### Reiter Items

Die Weihnachts-Items haben **eigene Bilder** (16×16-Pixelart von MRadmin) aus einem kleinen **Resource Pack**, das MRadmin selbst baut und ausliefert:

| Item | `give`-Name | Was es kann |
|---|---|---|
| Lebkuchen | `lebkuchen` | essen (wie Goldkarotte) |
| Zuckerstange | `zuckerstange` | essen (wie Goldkarotte) |
| Weihnachtskeks | `weihnachtskeks` | essen (wie Goldkarotte) |
| Schokonikolaus | `schokonikolaus` | essen (wie Goldkarotte) |
| Mandarine | `mandarine` | essen (wie Goldkarotte) |
| Erdnüsse | `erdnuesse` | essen (wie Goldkarotte) |
| Punsch | `punsch` | trinken – Effekte stellst du im Reiter Items ein (Standard: Regeneration I 10 s + Tempo I 60 s), sättigt wenig, geht immer, die leere Glasflasche bleibt |
| Weihnachtsdeko <Server> <Jahr> | `deko` | aufstellen – beim Abbauen bekommt man genau dieses Item zurück, das Jahr bleibt (Sammelstück) |

- Lebensmittel und Punsch lassen sich nicht aufstellen (sonst wären sie danach nur noch ein normaler Kopf).
- **Effekte des Punschs:** beim Punsch im Reiter Items bis zu 6 Effekte mit Stufe (1-10) und Dauer (1-600 Sekunden); **Standard** stellt Regeneration + Tempo wieder her. Punsch, den Spieler schon haben, ändert sich mit.
- **Verteilen:** im Adventskalender (oben im Item-Editor, dort auch die [Lootboxen](lootboxen.md)) oder mit `/mradmin events give <spieler> <item> [anzahl]` (Permission `mradmin.events.give`).
- **Resource Pack ist Pflicht:** Jeder Spieler bekommt es beim Betreten und muss es annehmen – wer ablehnt, wird getrennt. Eigene Resource Packs der Spieler bleiben aktiv: das Pack bringt nur die Bilder der Weihnachts-Items und [Lootboxen](lootboxen.md) mit (Namensraum `mradmin`) und ersetzt nichts von Vanilla. Es ist nur ein paar KB groß und wird zwischengespeichert.
- **Voraussetzung:** Weboberfläche an (`web.enabled`) und `web.public-url` gesetzt – unter dieser Adresse lädt das Spiel das Pack (`/api/festive/pack/…`), sie muss für die Spieler erreichbar sein. Abschalten mit `events.resource-pack: false`; dann sind die Items Spielerköpfe mit Bild. Ob es läuft, steht oben im Reiter Items.
- **Eigene Bilder:** pro Item **Bild hochladen** – quadratisches PNG mit 16, 32, 64, 128 oder 256 Pixeln, höchstens 64 KB. Spieler bekommen das neue Pack sofort. **Bild von MRadmin** stellt die Pixelart wieder her.
- **Kopf-Bild:** Die aufgestellte Deko ist ein Spielerkopf – ihr Aussehen im Block stellt man unter „Kopf-Bild“ ein (Textur-Link `http://textures.minecraft.net/texture/…` oder „Value“ eines Kopfes einfügen). Dasselbe Bild gilt für alle Items, wenn das Resource Pack aus ist. Items, die Spieler schon haben, ändern sich beim nächsten Betreten mit.
- Namen und Beschreibungen stehen in der Server-Sprache (`general.server-language`), der Servername kommt aus **Aussehen**.

### So funktioniert der Schnee

> [!WARNING]
> Der Schnee beginnt und endet mit einem **Neustart**. Minecraft lässt es nur in kalten Biomen schneien – das stellt ein Datapack ein, und Datapacks liest der Server nur beim Start.

- **Ab dem 23. Dezember** legt MRadmin beim Herunterfahren das Datapack `mradmin-winter` in den Ordner `datapacks` der Hauptwelt. Es macht alle warmen Biome der Oberwelt kalt (Original-Daten des Servers, nur Temperatur, Niederschlag und das Gefrieren der Weltgenerierung geändert). Ab dem nächsten Start schneit es.
- **Schnee liegt sofort:** Jeder Chunk bekommt beim ersten Laden in der Schneezeit gleich seine Schneeschicht – niemand muss auf Schneefall warten. Das passiert einmal pro Chunk; weggeräumter Schnee kommt dadurch nicht wieder.
- **Solange es aktiv ist:** Es schneit **in Phasen**, damit man bauen kann – `events.winter.snowing-minutes` (20) Minuten Schneefall, dann `events.winter.clear-minutes` (40) Minuten klar, also 20 Minuten Schnee pro Stunde (`clear-minutes: 0` = ohne Pause). Liegender Schnee bleibt die ganze Zeit. Kein Gewitter, höchstens eine Schicht, Wasser gefriert nicht. Wo es auch ohne Event schneien würde (verschneite Biome, hohe Berge), bleibt alles wie in Vanilla.
- **Nur Event-Schnee wird je entfernt:** MRadmin schreibt jede Schicht mit, die nur wegen des Events entsteht (`plugins/MRadmin/festive-snow/`). Setzt ein Spieler an dieser Stelle selbst Schnee, gehört er ihm.
- **Ab dem 3. Januar** wird das Datapack beim Herunterfahren entfernt; nach dem nächsten Start ist das Wetter wie vorher und der Event-Schnee verschwindet nach und nach, sobald die Chunks geladen werden.
- Nur in der Oberwelt, nicht in Welten anderer Plugins (z.B. der Arena-Welt von MRpvp).

> [!NOTE]
> **Was der Schnee sonst verändert:** Wasser friert nie zu, auch nicht in Farmen. Weil das Datapack die Biome kalt macht, sind in der Schneezeit aber Gras und Blätter etwas bläulicher (Minecraft färbt sie nach der Temperatur), Felder, die nur vom Regen bewässert wurden, bekommen keinen Regen, Kessel füllen sich bei Niederschlag mit Pulverschnee statt Wasser, und Schneegolems schmelzen auch in warmen Biomen nicht. Ab dem 3. Januar ist alles wieder wie vorher.

### Ausprobieren

Im Reiter **Winter** stellst du unter **Testdatum** einen Tag ein: Alle festlichen Events – im Spiel und im Browser, für alle Spieler – tun dann so, als wäre dieser Tag (bleibt auch über Neustarts; den Schnee setzt erst der nächste Neustart). **Echtes Datum** beendet es. `/mradmin events` zeigt den Stand (Datum, Schnee aktiv, offene Türchen, Gruß und Feuerwerk heute), `/mradmin events fixgrass` repariert in allen geladenen Chunks Gras, Myzel und Podsol, die noch verschneit aussehen, obwohl kein Schnee mehr darauf liegt.
