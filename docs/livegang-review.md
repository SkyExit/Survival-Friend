# SurvivalFriend v0.9.2-BETA – Livegang-Review

Geprüfter Stand `42e0d64`. Dieses Dokument hält drei Fixvorschläge und die zugehörigen Abnahmetests fest. Die genannten Limits sind Startwerte zur Diskussion.

## 1. Menüschalter zuverlässig speichern

**Befund.** Wenn `config.yml` nicht beschreibbar ist, ändert ein Klick im Menü trotzdem die aktive Einstellung. Bukkit protokolliert den Schreibfehler, während das Menü den neuen Wert anzeigt. Beim Neustart kann wieder der alte Wert gelten. Das betrifft auch den Hauptschalter. [MenuClickManager.java](../src/main/java/de/laurinhummel/survivalfriend/managers/MenuClickManager.java#L14)

**Fixvorschlag.** Die Änderung in einer Kopie der Konfiguration vorbereiten. Diese in eine temporäre Datei im selben Verzeichnis schreiben und `config.yml` atomar ersetzen. Erst nach erfolgreichem Speichern die neue Konfiguration aktivieren, betroffene Funktionen aktualisieren und das Menü neu anzeigen. Bei einem Schreibfehler bleibt der bisherige Wert aktiv und der Admin erhält eine Fehlermeldung. Menüänderungen und Reloads müssen denselben Schreibzugriff koordinieren. Wenn `/menusf reload` eine Migration speichern muss, gilt dieselbe Reihenfolge. [SF.java](../src/main/java/de/laurinhummel/survivalfriend/SF.java#L133)

**Abnahme.** Einen Schreibfehler in einer Testinstanz erzwingen und den Haupt- sowie den Quarzschalter prüfen. Der bisherige Wert gilt weiter, das Menü zeigt ihn an und der Admin erhält eine Fehlermeldung. Nach Wiederherstellung des Schreibzugriffs muss die Änderung einen Neustart überstehen. Ungültiges YAML muss beim Reload weiterhin die bisherige Konfiguration aktiv lassen.

## 2. Schutz für Portal-Farm-Mobs begrenzen

**Befund.** `spf.enable` ist standardmäßig aktiv. Für ausgewählte Mobs setzt SurvivalFriend nach Portalkontakt die Persistenz. Paper und Folia 26.3 zählen diese Mobs bei der natürlichen Mob-Cap-Berechnung nicht mit. Wenn ein Farmausgang verstopft oder die Tötung ausfällt, können sich weitere Mobs ansammeln. [SoloPortalFarm.java](../src/main/java/de/laurinhummel/survivalfriend/events/SoloPortalFarm.java#L47)

**Fixvorschlag.** Mit **fünf Minuten Schutzdauer** und **64 gleichzeitig geschützten Mobs pro Portal** beginnen. Nur den von SurvivalFriend gesetzten Schutz mit Herkunftsportal und Ablaufzeit am Mob markieren. Weitere Portalkontakte desselben Mobs verlängern die Frist nicht. Nach Ablauf gilt wieder das normale Despawn-Verhalten. Bei entladenen Mobs wird die Frist beim nächsten Laden ausgewertet. Mobs mit bereits bestehender Persistenz bleiben beim Setzen und Aufheben des Schutzes unberührt. Mobs aus Version 0.9.2 besitzen keine SurvivalFriend-Markierung, anhand derer sich ihr Schutz sicher zuordnen lässt.

**Abnahme.** Normalbetrieb und einen verstopften Farmausgang testen. Das Limit muss auch bei wiederholtem Portalkontakt greifen. Schutzdauer, Entladen und erneutes Laden prüfen. Vorher schon persistente Mobs müssen ihre Persistenz behalten.

## 3. Pearl Stasis pro Spieler und serverweit begrenzen

**Befund.** Bei aktivem Pearl Stasis auf Folia hält jede räumlich getrennte Kammer mit Standardradius neun Chunks geladen. Die Zahl der Kammern pro Spieler ist unbegrenzt. [PearlStasis.java](../src/main/java/de/laurinhummel/survivalfriend/events/PearlStasis.java#L216) · [StasisChunkTickets.java](../src/main/java/de/laurinhummel/survivalfriend/managers/StasisChunkTickets.java#L25)

**Fixvorschlag.** Mit **zwei Kammern pro Spieler** und einem konfigurierbaren serverweiten Budget für gehaltene Chunks beginnen. Überlappende Chunks zählen einmal. Vor dem Speichern einer neuen Kammer den Platz pro Spieler und die zusätzlichen Chunks gemeinsam reservieren. Scheitert das Speichern, die Reservierung freigeben. Bei ausgeschöpftem Limit bekommt der Spieler eine Meldung und der Wurf bleibt im normalen Spielablauf. Gespeicherte Kammern beim Update erhalten. Überschreitet der Bestand bereits ein Limit, weitere Aufnahmen sperren, bis wieder Platz frei ist.

**Abnahme.** Gleichzeitige Würfe in getrennten Folia-Regionen, überlappende Kammern und einen Neustart mit vorhandenen Kammern prüfen. Bei erfolgreicher Nutzung oder Deaktivierung müssen ungenutzte Chunk-Tickets freigegeben werden. Ein abgebrochener Teleport muss die Kammer erhalten.

## Teststand und Empfehlung

| Plattform | Ergebnis für v0.9.2-BETA |
| --- | --- |
| Paper 26.3 | Start, `/menusf reload` und Quarztests bestanden. Schreibfehler im Menü reproduziert. |
| Folia 26.3 | Start, `/menusf reload` und Quarztests bestanden. Schreibfehler im Menü reproduziert. |
| Spigot 1.18 | Die JAR wird beim Laden mit `Unsupported API version 1.19` abgewiesen. |

Quarzblock und Quarzsäule liefern je vier Netherquarz. Der OP-Schalter wirkt live, Nicht-OPs können ihn nicht ändern. Ein echter Crafter behält bei deaktiviertem Rezept seinen Einsatz. Die Tests liefen in separaten Serverkopien. Werkbank-Vorschau und Ergebnis-Klick wurden über Bukkit-Events geprüft. Ein Test mit echten Spielern und der produktiven Konfiguration steht noch aus.

Vor dem Livegang zuerst das Speichern der Menüschalter korrigieren. Portal-Farm und Pearl Stasis bis zu den jeweiligen Abnahmetests deaktiviert lassen, sofern sie zum Start entbehrlich sind.
