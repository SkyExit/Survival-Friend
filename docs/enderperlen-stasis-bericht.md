# FIXEN
- Dritte Perle (erlaubte stasis chambers + 1) muss sich wie vanilla (folia) Perle verhalten. Damit klar ist, dass Folia an sich keine stasis chambers unterstützt, soll eine Nachricht kommen (nur wenn ein Spieler versucht eine weitere stasis chamber zu bauen), dass das so nicht geht
- Eine Enderperle in einer Stasis chamber muss einen Faden dauerhaft triggern können, um die Funktionalität einer relogin teleport maschine zu ermöglichen (recherchiere den Aufbau)
- Eine stasis chamber muss wie in Vanilla den aktuellen chunk voll laden (entity & block ticking) und die umliegenden Chunks lazy laden (nur Block ticking) können. Beide Radien sollen in der config veränderbar sein
- Verifiziere die Funktionalität einer relogin teleport maschine (Aufbau mit Faden und Trapdoor bzw Faden und Piston) wenn Spieler und Perle in verschiedenen Folia Regionen sind
- Stasis chambers gehen beim Tod des Spielers NICHT verloren

Einige Dinge wurden bereits in v0.9.5-BETA gefixt (die unten beschriebenen Probleme stammen aus v0.9.4-BETA). Wenn Änderungen bereits sicher in v0.9.5-BETA funktionieren, musst du sie nicht beachten.
Fixe fehlende Features in v0.9.6-BETA


# Enderperlen in Stasis auf Folia

Stand 14. Dezember 2026. Untersucht wurden SurvivalFriend v0.9.4-BETA (`f4d4f0e`) und v0.9.5-BETA (`182f54f`).

| Meldung | Befund |
| --- | --- |
| Eine schließende Falltür löst den Teleport nicht aus | In v0.9.4 sowohl bei eingeloggtem Besitzer als auch beim Relog reproduziert. In v0.9.5 teleportierte dieselbe Kammer in beiden Fällen und verbrauchte die gespeicherte Perle. |
| Die geparkte Perle erzeugt kein Blockupdate oder hält den Faden nicht aktiv | Beim Erscheinen und Entfernen der Perle blieb der Beobachter an der bloßen Blasensäule in beiden Versionen stumm. Ein passend platzierter Stolperdraht blieb im Messfenster aktiv, schaltete beim Logout ab und beim Relog wieder ein. |
| Die dritte Perle bleibt beim Logout sichtbar | In beiden Versionen reproduziert. Die Perle oberhalb des Kammerlimits blieb als echtes Folia-Projektil mit derselben UUID im geladenen Chunk. Der Kontrolllauf ohne SurvivalFriend zeigte dasselbe Verhalten. |

## Falltür und Teleport

Im A/B-Test saß eine unten montierte Eichenfalltür einen Block über dem Anker der Kammer. Der Test schloss sie einmal bei eingeloggtem Besitzer und in einem separaten Lauf nach dessen Logout. Die geschlossene Falltür war als `solid` eingestuft und überlappte die für die Kammer berechnete Box. Mit v0.9.4 blieb der Platzhalter beim Schließen erhalten beziehungsweise erschien beim Relog wieder. In beiden Läufen blieb der Kammereintrag bestehen und der Spieler wurde nicht teleportiert. Mit v0.9.5 kam der Spieler in beiden Läufen an der Kammer an und deren Eintrag wurde entfernt.

v0.9.4 reagiert auf neu hinzukommende Blockpositionen in der allgemeinen Kollisionsprüfung. In einem Tick, in dem das Item an seinen Anker zurückteleportiert werden muss, überspringt es die Prüfung. v0.9.5 prüft vor der Positionskorrektur und behandelt geschlossene Falltüren separat. Dabei reicht schon die erste gemessene Überlappung nach der Wiederherstellung. Die Flugerkennung ignoriert eine geöffnete Falltür als mögliche Decke. Ein vorhandener Testlauf auf Folia 26.3 Build 5 bestätigt zudem, dass das Schließen bei `unload-on-logout: false` einen Teleport für einen abwesenden Besitzer vormerkt. [v0.9.4-Kollisionsprüfung](https://github.com/SkyExit/Survival-Friend/blob/f4d4f0e425a5b04c184b6d1eb38e6cc64485d85f/src/main/java/de/laurinhummel/survivalfriend/events/PearlStasis.java#L433-L482) · [v0.9.5-Kollisionsprüfung](../src/main/java/de/laurinhummel/survivalfriend/events/PearlStasis.java#L486) · [Patchnotes](patchnotes.md#survival-friend--095-beta)

## Aufbau der Relogin-Maschine und das Signal am Faden

Die Blasensäule aus Wasser und Seelensand hält die Perle oben. Ein gespannter Faden zwischen zwei Stolperdrahthaken sitzt so, dass die Perle den Erfassungsbereich schneidet. Beim Logout verschwindet die Perle, der Faden fällt ab und eine Redstone-Schaltung schließt die Falltür. Beim Relog erscheint die Perle im Bereich der geschlossenen Falltür und löst den Teleport aus. Ein Repeater kann kurze Signalunterbrechungen durch die hüpfende Perle abfangen. Es gibt auch Aufbauten mit separater Sensorperle und einem Zeitfenster, in dem das Wiedereinschalten des Drahts den Teleport auslöst. [Kompakter Relog-Teleporter mit Falltüren](https://www.reddit.com/r/technicalminecraft/comments/1fvba1c/a_simple_and_compact_relog_teleporter_with/) · [Separater Sensor mit Zeitfenster und Bauplan](https://www.reddit.com/r/technicalminecraft/comments/1kareb5/compact_relog_porter_for_servers/)

SurvivalFriend entfernt das Projektil beim Speichern einer Kammer und setzt ein fixiertes `Item` als Platzhalter. Das Platzieren und Entfernen dieses Items ändert die Blasensäule selbst nicht. Ein Beobachter, der nur auf die Säule schaut, blieb deshalb in beiden Plugin-Versionen bei `0` Impulsen. Auch `BlockPhysicsEvent` blieb im gemessenen Bereich bei `0`. Eine gezielte Blockänderung an der Säule lieferte als Gegenprobe `9` Physik-Ereignisse und `1` Beobachterimpuls. [Erzeugung und Eigenschaften des Platzhalters](../src/main/java/de/laurinhummel/survivalfriend/events/PearlStasis.java#L390)

Beim Drahttest lag der Anker bei `Y = 65,87`, der gespannte Faden im Block direkt darüber bei `Y = 66`. In beiden Versionen waren Faden und beide Haken beim Login an. Über die folgenden 40 Ticks kam kein weiterer Impuls vom Beobachter am Draht. Beim Logout waren Faden und Haken aus, beim Relog wieder an. Der Beobachter am Faden meldete jeweils einen Impuls pro Zustandswechsel. Ein Aufbau, dessen Faden nur von der hüpfenden Vanilla-Perle getroffen wird, kann mit dem fixierten Item eine andere Ankerhöhe benötigen. Die Höhe ist über `pearl-stasis.dummy-height` einstellbar. In v0.9.5 wirkt eine Änderung nach `/menusf reload` auch auf bestehende Kammern. [Konfiguration](../src/main/resources/config.yml#L28) · [Patchnotes](patchnotes.md#survival-friend--095-beta)

Der Testchunk wurde separat geladen und getickt. Bei `pearl-stasis.unload-on-logout: true` entfernt SurvivalFriend den Platzhalter beim Logout und gibt seine Kammertickets nach 40 Ticks frei. Eine Schaltung, die danach weiterlaufen soll, braucht weiterhin einen tickenden Chunk. Mit `unload-on-logout: false` bleibt die Plugin-Kammer aktiv. Dann fehlt der Schaltung die durch das Entfernen der Sensorperle ausgelöste Logout-Flanke. [Logout- und Wiederherstellungspfad](../src/main/java/de/laurinhummel/survivalfriend/events/PearlStasis.java#L643)

## Die Perle über dem Kammerlimit

Im Lauf mit dem Standardlimit `2` waren zwei Kammern für denselben Spieler gespeichert. Der dritte Kandidat erreichte die Stasis-Erkennung und löste in beiden Plugin-Versionen die Limitmeldung aus. Beide Versionen beließen ihn als `EnderPearl`, ohne einen dritten Eintrag in `pearl-stasis.yml` anzulegen. Beim Logout verschwanden die zwei SurvivalFriend-Platzhalter. Das Projektil war nach 55 Ticks im geladenen Chunk noch vorhanden und nach dem Relog trug es weiterhin dieselbe UUID. Ohne SurvivalFriend blieb das Kontrollprojektil ebenfalls über den Logout hinweg erhalten. Die Testperle wurde für eine reproduzierbare Ruhelage ohne Schwerkraft neben Honig platziert. [Erfassung und Limit in v0.9.4](https://github.com/SkyExit/Survival-Friend/blob/f4d4f0e425a5b04c184b6d1eb38e6cc64485d85f/src/main/java/de/laurinhummel/survivalfriend/events/PearlStasis.java#L289-L325) · [Erfassung und Limit in v0.9.5](../src/main/java/de/laurinhummel/survivalfriend/events/PearlStasis.java#L325)

- **Vanilla Java ab 1.21.2** lässt geworfene Perlen Chunks laden und ticken, entlädt sie beim Logout ihres Besitzers und stellt sie beim Login wieder her. Paper dokumentiert das ältere Verhalten als optionalen Modus `misc.legacy-ender-pearl-behavior`. [Mojang-Release-Notes](https://www.minecraft.net/en-us/article/minecraft-java-edition-1-21-2) · [Paper-Weltkonfiguration](https://docs.papermc.io/paper/reference/world-configuration/#misc_legacy_ender_pearl_behavior)
- **Folia** führt die spielergebundene Perlenliste nicht. `registerEnderPearl` und `deregisterEnderPearl` haben in den lokalen Builds 1.21.8-6 und 26.3-5 keine Wirkung. Der 26.3-Quellcode enthält diese Änderung weiterhin. Beide lokalen Builds können eigene Chunktickets für ein Projektil setzen, wenn sie den Besitzer als Spieler finden und der Legacy-Modus aus ist. Beim Logout hielt im Versuch ein separates Ticket den Chunk geladen. Je nach Build und Zeitpunkt kann Folia eine Perle beim Disconnect auch verwerfen. Der offene Folia-PR #556 behandelt dieses Verwerfen. [Folia #318](https://github.com/PaperMC/Folia/issues/318) · [Folia-Quellcode](https://github.com/PaperMC/Folia/blob/ver/26.3.x/folia-server/minecraft-patches/features/0001-Region-Threading-Base.patch#L12943) · [Folia #556](https://github.com/PaperMC/Folia/pull/556)

Damit erfüllt v0.9.5 oberhalb von `max-chambers-per-player` die Übergabe an Folias normales Projektilverhalten. Falls das Soll lautet, dass auch diese Perle beim Logout verschwindet und beim Login wie in Vanilla zurückkehrt, fehlt auf Folia weiterhin eine eigene Verwaltung dieser Projektile. Eine solche Umsetzung müsste sie beim Logout in ihrer jeweiligen Region sichern und entfernen und beim Login genau einmal wiederherstellen, ohne einen zusätzlichen Stasisplatz zu belegen.

## Prüfumfang

Die frischen Vergleichsläufe liefen mit beiden Release-JARs und einer Kontrollinstanz ohne SurvivalFriend auf Folia `1.21.8-6` (`612d9bd`). Die Messungen verwendeten vorbereitete Kammern, ein separates Chunkticket und einen lokalen Testclient. Ergänzend habe ich vorhandene v0.9.5-Serverprotokolle auf Folia 1.21.8 und 26.3 Build 5 und den Server-Bytecode beider Builds geprüft. Die Falltür wurde im Test gezielt gestellt, um den Teleport unabhängig von der Redstone-Schaltung zu messen. Für den gemeldeten Aufbau bleibt die Ursache eines ausbleibenden Drahtsignals offen.

Lokale Rohdaten liegen unter `run/pearl-stasis-report-check` in den `client.log`- und `logs/latest.log`-Dateien pro Lauf. Die vorhandenen v0.9.5-Serverprotokolle liegen unter `run/stasis-0.9.5`.
