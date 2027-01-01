# Änderungen

## 0.69.2
**Fehlerbehebung**

- Der Höhenregler sitzt am linken Rand. Oberfläche und Koordinaten werden gemeinsam angezeigt.
- Materialmarken sind optional und standardmäßig aus. Wasser- und Grundgesteinsmarken entfallen.
- Der Finder-Knopf bleibt beim Einschalten grau. Das Suchfeld behält seinen eigenen Fokus und Rahmen.
- Webseiten-Gebiete zeigen ihre Grenze und blinken beim Klick auf den Namen vollständig auf.

## 0.69.1
**Fehlerbehebung**

- Der Höhenregler steht am linken Bildschirmrand.
- Meldungen erscheinen nacheinander in der oberen Kartenleiste.
- Übernommene Gebiete zeigen ihre Grenzen und blinken beim Klick auf ihren Namen.
- Fenster sind wieder dunkel. Der Item-Finder lässt sich ein- und ausschalten, der Suchtext bleibt erhalten.
- Unveränderte Kartenbilder werden bei aufgeschnittenen Ebenen nicht ständig neu gezeichnet.
- Die Galerie öffnet die aktuelle Adresse der Webseite.

## 0.69.0
**Großes Update**

- Laub folgt der Minecraft-Grafikeinstellung. Kartenansicht und Höhensteuerung zeigen mehr Details.
- Orte, Fotos und Gebiete lassen sich je Set und Welt übersichtlich verwalten.
- Spielern folgen, Fundmeldungen versenden und Einstellungen finden geht einfacher.
- Xaero-Importe lassen sich auswählen, verfolgen und abbrechen.

## 0.68.0
**Großes Update**

- Setup lädt einmal die ganze Karte samt Höhlen
- Danach nur noch Änderungen
- Oben links: wie viele Chunks schon da sind

### Ausführlich
#### Setup
- Beim ersten Verbinden lädt die Mod als Mitglied einmal die ganze gemeinsame Karte herunter und speichert sie, nicht mehr nur das, was du gerade ansiehst
- Höhlen und Räume werden mit heruntergeladen
- Auch weit herausgezoomt ist alles Erkundete sofort zu sehen, ohne vorher nah heranzugehen
- Das Setup läuft auch bei geschlossener Karte
- Oben links steht, wie viele Chunks schon da sind, danach der Fortschritt für Höhlen und Zeichnen, am Ende „Setup fertig“
- Die Chunk-Zahl zählt ganze Kartenstücke zu je 256 Chunks, auch nur teilweise gefüllte
- Nach dem ersten Mal werden nur noch Änderungen geladen, ohne Anzeige
- Beim ersten Start heißt die Welterkennung jetzt „Setup: Welt wird erkannt“
- Wer nicht Mitglied ist, lädt wie bisher nur, was er ansieht
#### Kartenserver
- Bis zu 48 Kartenstücke kommen in einem Aufruf, damit das Setup schnell ist und wenig Anfragen braucht

## 0.67.1
**Fehlerbehebung**

- Höhenregler: feste Skala, dein Kopf zeigt deine Höhe
- Der Item-Finder öffnet sich wieder per Klick
- Meldungen oben links: eine kurze Zeile
- Bereiche nur noch als Rand (Füllung einstellbar)
- Schmaleres Suchfeld

### Ausführlich
#### Höhenregler
- Die Skala der Oberwelt reicht fest von Y -60 bis 319; Verschieben und Zoomen ändern sie nicht mehr
- Strich und Kopf zeigen die Höhe, auf der du stehst, und springen nicht mehr mit der Decke des Raums
- Die Y-Zahl steht direkt am Regler und weicht nur dem Kopf aus
- Der Regler ist auf größeren Bildschirmen länger
- Der Hinweis „Schwarz: noch nie gesehen“ unten ist entfallen
#### Item-Finder
- Der Knopf und die Zeilen im Fenster reagieren wieder auf die linke Maustaste
- Auch die Foto-Karte reagiert wieder auf Klicks
#### Meldungen
- Oben links steht immer nur eine Zeile, ohne Umbruch
- Xaero-Import: nur Schritt und Prozent, ohne Restzeit; auch beim Bild entfällt die Restzeit
- Viele Meldungen sind kürzer und verschwinden schneller
#### Karte
- Bereiche und Gebiete sind nur als Rand gezeichnet; „Bereiche ausfüllen“ schaltet Füllung und Schraffur wieder ein
- Das Suchfeld ist weniger als halb so breit, die Trefferliste bleibt breit
- Im Höhenschnitt stehen nur die Fotos und Wegpunkte dieser Höhe, an der Oberfläche alle
- Gedrehte Varianten eines Blocks haben an den Seiten wieder die Biomfarbe (graues Laub)
- Das flache Bild der Pflanzen von oben verschwindet beim Heranzoomen früher
#### Minimap
- Die Höhenpfeile an Kreaturen sind von Haus aus aus

## 0.67.0
**Großes Update**

- Neuer Item-Finder mit eigenem Knopf unten links: deine Behälter mit Inhalt, Verlauf und Markierung in der Welt
- Malen und Planen neu: Straßen, Rechtecke, Gebiete, Zauberstab und Radierer
- Gebiete haben Art, Status, Besitzer und Mitglieder und stehen alle bei den Sets, auch angefangene
- Spielersuche mit Mitgliedskarte; frühere Namen und NameMC
- Neue Anordnung: alles Übrige unten rechts hinter den drei Punkten; die Karte merkt sich, was offen war
- Xaero-Import holt auch Nether und End und zeigt Schritt und Restzeit
- Höhe auch in Nether und End wählbar; Blöcke liegen so gedreht wie im Spiel
- Laufendes steht oben links, die Minimap weicht nur kurz aus

### Ausführlich
#### Anordnung
- Unten rechts klappen die drei Punkte Einstellungen, Hilfe, Galerie und Stats aus; darüber liegen Malen, Post, Aufgaben, Wegpunkte und Verwaltung
- „Verbinden“ und „Teilen“ liegen jetzt in den Einstellungen, mit Status-Punkt
- Die Karte merkt sich offenes Fenster, ausgeklappte Leisten, Dimension und Höhe, auch nach einem Neustart
- Esc klappt die Leiste unten rechts und den Höhenregler nicht mehr zu
- Der Nether hat als Symbol Netherrack statt Netherit
#### Item-Finder
- Eigener Knopf mit Schalkerkiste unten links; der alte Reiter „Finder“ ist entfallen
- Fenster „Zuletzt“ und „Verlauf“: Inhalt als Inventarfächer, Koordinaten kopieren, Markierung in der Welt
- Funde stehen als Block-Symbole auf der Karte
- Auch von anderen abgebaute Behälter werden in geladenen Chunks erkannt und wandern in den Verlauf
- Behälter teilen (abschaltbar): wer deine Behälter benutzt und wo deine benannten Dinge sind; der Kartenserver kann das verbieten
#### Malen und Planen
- Werkzeuge als Symbole; Stift und Linie haben je eine eigene, gemerkte Farbe
- Neuer Planen-Modus: Straße, Rechteck, Gebiet, Stift, Zauberstab, Radierer und „Rückgängig“
- Gebiete mit geraden Kanten oder in Stufen
- Strichdicken und das Rechteck beim Malen sind entfallen
- Gebiete der Webseite lassen sich ausblenden
- Team: Löschzone mit „Pausieren“, „Kacheln löschen“ oder „auch Aufzeichnungen löschen“; Öffentlich und Sperrzone direkt aufziehen
#### Gebiete und Sets
- Nach dem Markieren öffnet rechts ein Fenster: Name, Besitzer, Art, Status, Einrichtung, Set, Farbe, Mitglieder
- Der Status ist die Farbe, die Art die Form; Sets bestimmen Linienart und Dicke
- Alle Gebiete stehen in der Set-Liste, auch ohne Set: anspringen, ausblenden, umbenennen, löschen
- Angefangene Gebiete bleiben als Entwurf erhalten und lassen sich weiterzeichnen
- Eigene Gebiete bleiben auch ohne Verbindung sichtbar
- Häuser des Dorfplans lassen sich bearbeiten (Team und Helfer)
- Wegpunkte und Gebiete haben Mitglieder mit Kopf
#### Suche und Mitgliedskarte
- Klick auf einen Spieler zeigt seine Mitgliedskarte mit Basen, Discord und Stats und führt die Karte zu ihm oder seiner Base
- Treffer von außerhalb der Mitgliederliste stehen in derselben Liste, auch per UUID
- Frühere Namen werden gefunden, sobald die Mod sie einmal gesehen hat
- „n“ öffnet die NameMC-Seite; die Trefferliste flackert nicht mehr
- Postfach: Nachrichten ohne Absender-Kennung erscheinen wieder beim Empfänger und unter „Alle“
#### Meldungen und Minimap
- Laufendes und Erledigtes steht kurz oben links statt im Chat; Fehler und Nachrichten bleiben im Chat
- Die Minimap bleibt an ihrem Platz und weicht nur kurz aus: Meldungen, Simple-Voice-Chat-Köpfen und der angehefteten Aufgabenliste
#### Nether, End und Xaero
- Der Xaero-Import übernimmt auch den Nether (Decke und alles darunter) und das End
- Wer schon importiert hat, bekommt beides einmal von selbst nachgereicht
- Jede Meldung zum Import nennt Schritt x von y, Fortschritt und Restzeit
- Der Höhenregler schneidet auch im Nether (Y 5 bis 127) und im End (Y 0 bis 255)
- 3D-Blöcke gibt es jetzt auch im Nether
- Blöcke liegen in 2D, von der Seite und in 3D so gedreht wie im Spiel

## 0.66.0
**Großes Update**

- Höhlen erscheinen aufgeschnitten als Räume; Berge und Stufen sind besser zu erkennen
- Eigene Blöcke und geladene Gegenden erscheinen sofort auf Karte und Minimap
- Xaero: falsch übernommene Gegenden werden entfernt; Upload abbrechen und fortsetzen
- Jedes Wegpunkt-Set kann eine eigene Farbe haben
- Neue Fotos meldet die Mod dem Team mit Vorschaubild
- Der Dorfplan lässt sich auf der Karte ansehen
- Das Zahnrad rechts an der Karte öffnet die Einstellungen
- Ohne Clan zeigt die Statistik deine eigenen Zahlen

### Ausführlich
#### Karte
- In geladenen Chunks gilt das selbst Gesehene vor der gemeinsamen Karte
- Gesetzte und abgebaute Blöcke werden sofort gelesen und gezeichnet; Randchunks nach 0,2 statt 2 Sekunden
- Der Dorfplan wird auf der Karte angezeigt (nur ansehen), mit eigenem Schalter
- Nicht angesehene Kartenkacheln werden nach einer Minute aus dem Arbeitsspeicher freigegeben
#### Höhlen und 3D-Ansicht
- Aufgeschnitten zählt ein Höhlenboden in jeder Tiefe, mit Wänden ringsum; das Räumliche reicht bis 24 Blöcke unter den Schnitt
- Ab 3 Bildpunkten je Block bekommt jede Stufe helle und dunkle Kanten
- 3D: ab Höhe 84 alle 12 Blöcke eine hellere Höhenstufe mit Höhenlinie (nicht im Schnitt und im Nether)
- 3D: kein Durchsehen mehr über Lava, Glas wird zuletzt gezeichnet, Stein hat eine beleuchtete Oberseite
#### Xaero
- Die Hauptkarte zählt ganz, andere Xaero-Karten nur, wo sie dazu passen
- Früher falsch übernommene Gegenden werden einmal entfernt und neu übernommen; danach wird neu hochgeladen
- Der Upload lässt sich im Menü „Bilder“ abbrechen und fortsetzen
#### Wegpunkte
- Farbe je Set (private Sets und, für das Team, geteilte); gilt auch für Xaero
#### Galerie und Team
- Neue Fotos werden dem Team mit Vorschaubild gemeldet: ansehen, erlauben oder ablehnen direkt im Spiel, „Ablehnen“ fragt nach
- Alle Meldungen fürs Team sehen gleich aus; höchstens fünf auf einmal, der Rest steht im Postfach
- Nach dem Teilen sagt die Mod, dass die Galerie erst nach dem Ja folgt
- Die Galerie hat den Fotoapparat als Zeichen
#### Einstellungen
- „Mod-Karte“, „Sparmodus“ und „Eigene Karte dieser Welt“ stehen jetzt in den Einstellungen statt unter „Verbinden“
- Das Zahnrad rechts an der Karte öffnet die Einstellungen
#### Statistik
- Ohne Clan: Spielzeit auf diesem Server, abgebaut, benutzt, hergestellt, erlegt, Strecke, Sprünge, Tode und die häufigsten Werte
- Die Zahlen erscheinen, nachdem einmal Esc → Statistiken offen war
#### Kartenserver
- Bei vielen Spielern sammelt die Mod länger, bevor sie sendet
#### Behobene Fehler
- Wer kein Mitglied mehr ist, bekommt das gesagt statt „Ausweis abgelehnt“

## 0.65.1
**Fehlerbehebung**

- Finder hat jetzt einen Knopf auf der Karte
- Werkzeugknöpfe reagieren auch, wenn ein Spielerkopf darunter liegt
- Die gemeinsame Karte lädt zuerst aus dem öffentlichen Kachelspeicher

### Ausführlich
#### Gemeinsame Karte
- Kartenbilder und Kartendaten werden zuerst aus dem öffentlichen Kachelspeicher kacheln.cc-insel.de geladen
- Ist dort etwas nicht zu haben, kommt es wie bisher von cc-insel.de; die Live-Bilder kommen immer von dort
- Die CurseForge-Fassung darf sich mit dem Kachelspeicher verbinden
#### Finder
- Knopf in der Knopfspalte rechts auf der Karte; ohne geladene Welt wird er nicht angezeigt
- Ist die Spur ausgeschaltet, wird Gesetztes und Abgebautes in keinem Fall an den Kartenserver gegeben
#### Behobene Fehler
- Liegt ein Spielerkopf unter einem Werkzeugknopf, bekommt der Knopf den Klick

## 0.65.0
**Großes Update**

- Gebiete auf der Karte zeichnen und bearbeiten
- Zauberstab: ein Klick markiert Dach, Feld oder Insel
- Finder: wo steht mein Block, meine Kiste, meine Shulker (/map find)
- Events können auf ein Gebiet begrenzt werden

### Ausführlich
#### Gebiete
- Werkzeug neben den Zeichenwerkzeugen: Ecken klicken, die erste Ecke oder Enter schließt die Fläche
- Ecken blockgenau ziehen, in der Kantenmitte einfügen, mit Rechtsklick entfernen
- Stift-Knopf über dem Werkzeug: Name, Farbe, sichtbar für nur dich, alle oder eine Gruppe, löschen
- „Nur ich“ geht auch ohne Verbindung zur Karte
- Das Team kann ein Gebiet einem Spieler zuweisen; er darf die Ecken ändern, sein Name steht in der Fläche
- Gebiete lassen sich in den Einstellungen ausblenden
#### Zauberstab
- Ein Klick markiert die zusammenhängende Fläche und legt sie als Gebiet an
- Drei Stufen: genau derselbe Block, ähnliche Blöcke, alles Land bis zum Wasser
- Höchstens 250 000 Blöcke (Stufe 3: eine Million) und 400 Ecken
#### Finder
- Neuer Reiter „Finder“: Suche nach Block, eigenem Namen oder Inhalt, die nächsten zuerst
- Merkt selbst Gesetztes sowie den Inhalt von Shulkern und selbst geöffneten Kisten; Abgebautes verschwindet
- Treffer auf der Karte, in der Suche unter „Meins“ und über `/map find`
- Einen Fund per Postfach an ein Mitglied schicken
- Alles bleibt auf deinem PC
#### Events
- Bei Events mit Gebiet zählt nur, was darin gesetzt oder abgebaut wird; der Ort wird nicht übertragen

## 0.64.0
**Großes Update**

- Klicks und Wegpunkte treffen den richtigen Block
- Höhlen unter dir stehen auf deiner eigenen Karte
- Minimap-Einstellungen in Reitern, mit Uhrzeit, Himmelsrichtungen und eigener Höhe
- Biomname an der Maus, Pfeil an höheren und tieferen Kreaturen
- `/map auto-update`, /map reset mit Auswahl, /map help in Seiten
- Strg+V füllt X, Y und Z; kleine Wegpunkt-Marken
- Der Xaero-Import macht nach einem Serverwechsel weiter

### Ausführlich
#### Minimap
- Die Einstellungen sind in Reiter geteilt (Form, Zeigen, Tiere & Co., Text, Tasten); die Minimap bleibt dabei sichtbar
- Tasten der Minimap lassen sich dort direkt belegen
- Echte Uhrzeit unter der Minimap
- N, O, S und W am Rand, an und aus, auch ohne Drehen
- Die Höhe ist getrennt von der großen Karte wählbar: automatisch, Oberfläche oder wie die große Karte
- In Räumen und Höhlen zoomt sie weich näher heran; die Stufe ist einstellbar und abschaltbar
- Der Zoom beginnt bei 2× und reicht bis 16×
- Kreaturen wahlweise auch am Rand
- Xaero-Freunde erscheinen auch auf der Minimap
- „Spieler“ heißt jetzt „Spielerköpfe“
- „Zurücksetzen“ fragt vorher nach

#### Karte
- Klicks und Wegpunkte treffen den richtigen Block
- Höhlen unter dir stehen auf deiner eigenen Karte
- Bei Höhlen mit Gefälle geht der Schnitt um dich weit hinauf und hinunter mit
- Mit Biomgrenzen steht der Biomname an der Maus
- Pfeile zeigen, welche Kreaturen höher oder tiefer sind als du, abschaltbar
- „Alter in Farben“ hat eine Legende, und oben rechts steht das Datum der Stelle unter der Maus
- Die Spur ist ein gleichmäßiges Raster ohne Ruckeln, Blöcke und Gegenstände heißen wie in deiner Spielsprache
- Auch die Alters-Ansicht ruckelt nicht mehr

#### Wegpunkte
- Kleine Marken in der Welt; Name und Entfernung erst beim Draufschauen
- Strg+V füllt X, Y und Z auf einmal, auch mit Kommas oder der Zeile von F3+C
- Löschen direkt in der Liste, zurück über den Verlauf
- Ein angefangener Wegpunkt bleibt nach Absturz, Trennung oder Schaden als Geister-Wegpunkt erhalten; X und „Zurück“ verwerfen ihn

#### Befehle und Update
- `/map reset` fragt, was zurückgesetzt werden soll: nur Einstellungen oder alles wie frisch installiert
- Beim vollständigen Zurücksetzen wird nichts gelöscht, das Alte liegt im Spielordner daneben; bis zum Neustart lässt es sich abbrechen
- `/map auto-update on` und `off`: neue Versionen beim Start selbst holen
- Neue Versionen werden auch während des Spielens gemeldet
- `/map help` zeigt alle Befehle in Seiten zum Durchklicken
- Mod Menu öffnet die Einstellungen
- Eine ausgeschaltete Mod lässt sich wieder einschalten
- Nach dem Zurücksetzen begrüßt die Mod wieder und schlägt das Verbinden vor

#### Bedienung
- Reiter „Hilfe“ auch in der Welt, im Menü mit den drei Punkten
- Unter „Verbinden“ gibt es „Was wird gesendet?“ statt eines Textblocks, der Knopf nennt die Karte
- Das Rausrender-Fenster ist immer gleich aufgebaut, mit Regler für die Schärfe; eine Auswahl gilt nur einmal
- Das Postfach ist beim Schreiben einspaltig
- Die Antwort zu den Clan-Stats wird gemerkt
- Glattere Vorschauen in der Galerie
- „Spawn-Licht“ heißt „Monster-Spawnstellen“, „Status im Spiel“ heißt „Hinweiszeilen im Spiel“
- Verständlichere Erklärungen beim Sparmodus, bei der 3D-Optik und bei weiteren Schaltern

#### Verbindung
- Kommen trotz Verbindung keine Daten an, nennt der Chat nach einer Minute mögliche Gründe und meldet, wenn es wieder geht
- Ist der Server voll, pausiert nur das Nachtragen, nicht deine eigenen Änderungen

#### Xaero-Import
- Ein unterbrochener Import, etwa durch einen Serverwechsel, macht beim nächsten Beitritt von selbst weiter
- Er meldet dann nicht mehr, dass alles da sei

## 0.63.1
**Fehlerbehebung**

- Bei sehr vielen Meldungen auf einmal bleibt die Verbindung zum Kartenserver bestehen

### Ausführlich
#### Karte
- Höhlen unter dir werden im Hintergrund festgehalten und stehen auf deiner eigenen Karte, auch wenn du noch nicht darin warst
- Diese Höhlen bleiben auf deinem Rechner und gehen nie an den Kartenserver
- Die Seiten der Blöcke sind in der räumlichen Ansicht heller

#### Kartenserver
- Eine Nachricht an den Kartenserver enthält höchstens 200 Meldungen
- Bei sehr vielen Meldungen auf einmal bleibt die Verbindung dadurch bestehen

## 0.63.0
**Fehlerbehebung**

- Die Mod spricht sparsamer mit dem Kartenserver, damit auch mit vielen Spielern den ganzen Tag alles live bleibt. Für dich ändert sich nichts.
- Der Import aus Xaero übernimmt nur noch Karten derselben Welt und lässt keine Löcher mehr
- Ein Klick trifft genau den Block, den du siehst

### Ausführlich
#### Xaero-Import
- Übernommen wird nur noch die Xaero-Karte derselben Welt
- Chunks mit Luftspalten werden ausgelassen
- Keine Spalte bleibt mehr ohne Boden zurück
- Frühere Importe werden repariert

#### Karte
- Die Maus trifft auch bei ungeraden Fenstergrößen die richtige Stelle
- Hohe Blöcke werden in der räumlichen Ansicht richtig angeklickt
- Ein Wegpunkt direkt neben dir lässt sich richtig anklicken

#### Kartenserver
- Viele Meldungen gehen gesammelt in einer Nachricht an den Kartenserver
- Damit bleibt auch bei vielen Spielern den ganzen Tag alles live

## 0.62.0
**Großes Update**

- Auf deinen Fehlerbericht kann der Entwickler jetzt antworten: Die Mod sagt es dir im Chat, und unter `/map report` schreibst du zurück, auf jedem Server.
- Klarer gesagt, wohin ein Fehlerbericht geht: an den Entwickler der Mod, nicht an den Minecraft-Server.
- Nach dem Senden steht „Fertig“ in der Mitte.

### Ausführlich
#### Fehlerbericht
- Der Entwickler kann auf deinen Fehlerbericht antworten
- Die Mod meldet eine Antwort im Chat
- Unter `/map report` siehst du den Verlauf und schreibst zurück
- Antworten und Zurückschreiben gehen auf jedem Server
- Vor dem Senden steht klarer da, dass der Bericht an den Entwickler der Mod geht, nicht an den Minecraft-Server
- Nach dem Senden steht „Fertig“ in der Mitte

## 0.61.0
**Großes Update**

- Ein Klick auf ein Foto öffnet es groß: eigene Fotos teilen oder zurücknehmen, fremde herunterladen.
- Fotos sind auf der Karte kleiner, schrumpfen beim Herauszoomen und verschwinden ganz weit draußen.
- Beim Übernehmen aus Xaero kommen jetzt Höhlen und Räume mit, auch aus allen älteren Xaero-Karten derselben Welt.
- Seerosen, Seegras und Tang aus Xaero liegen auf der Karte wieder im Wasser.
- „Folgt deiner Höhe“ zeigt den Raum, in dem du stehst, auch bei verschieden hohen Decken, niedrigen Gängen und in Höhlen.
- Die Aufgabenliste neben dem Inventar lässt sich ausblenden und ist nach `/map reset` aus.
- Tierköpfe auf der Minimap sehen aus wie im Spiel.

### Ausführlich
#### Fotos
- Ein Klick auf ein Foto öffnet es im Vollbild
- Eigene Fotos kannst du dort teilen
- Geteilte eigene Fotos kannst du von der Webseite zurücknehmen; sie bleiben bei dir
- Bei eigenen Fotos öffnet „Ordner zeigen“ den Speicherort
- Fremde Fotos kannst du herunterladen
- Das Team kann jedes Foto zurückziehen oder löschen
- Fotozeichen auf der Karte sind kleiner
- Beim Herauszoomen schrumpfen sie, ganz weit draußen verschwinden sie

#### Karte
- „Folgt deiner Höhe“ erkennt den Raum, in dem du stehst, auch bei verschieden hohen Decken
- Auch 1 Block hohe Gänge und Stufen werden erkannt
- Höhlen ohne Decke darüber werden ebenfalls erkannt
- Tierköpfe auf der Minimap sind pixelgenau wie im Spiel
- Jede Spielart, etwa bei Kühen, Schweinen und Hühnern, hat ihr eigenes Gesicht

#### Xaero-Import
- Höhlen und Räume kommen mit
- Auch alle älteren Xaero-Karten derselben Welt werden gelesen
- Seerosen, Seegras und Tang liegen wieder im Wasser

#### Aufgaben
- Die Liste neben dem Inventar lässt sich dort ausblenden, solange kein Event läuft
- Nach `/map reset` ist sie aus

#### Datenschutz
- Der Hinweis beim Fehlerbericht sagt jetzt, dass der Entwickler Berichte länger aufbewahren kann

## 0.60.1
**Fehlerbehebung**

- Eisflächen liegen in der räumlichen Ansicht wieder auf der Höhe des Wassers.
- Beim Zoomen verschieben sich die Blöcke nicht mehr nach.
- Unter der räumlichen Karte scheint nichts mehr doppelt durch.

### Ausführlich
#### 3D-Ansicht
- Eisflächen liegen wieder auf der Höhe des Wassers
- Beim Zoomen verschieben sich die Blöcke nicht mehr nach
- Unter der räumlichen Karte scheint kein zweites Bild mehr durch

## 0.60.0
**Großes Update**

- Neu: Wegradierte Striche und gelöschte Nachrichten lassen sich mit „Rückgängig“ zurückholen.
- Bevor jemand zum Team hinzugefügt wird, fragt die Verwaltung nach.
- Klappt bei den Statistiken etwas nicht, steht es jetzt da.
- Das Spawn-Licht markiert auch obere und doppelte Stufen und umgedrehte Treppen.
- Auf Servern ohne Karte lassen sich die Einstellungen über Mod Menu öffnen.
- Beim Übernehmen von Xaeros Höhlen geht gerade Aufgezeichnetes nicht mehr verloren.
- Nach dem Verlassen einer Welt bleibt ihre Karte nicht mehr offen.

### Ausführlich
#### Bedienung
- Mit dem Radierer entfernte Striche lassen sich mit „Rückgängig“ zurückholen
- Gelöschte Nachrichten lassen sich mit „Rückgängig“ zurückholen
- Vor dem Hinzufügen zum Team fragt die Verwaltung nach
- Klappt bei den Statistiken das Übertragen oder Laden nicht, steht eine kurze Meldung da
- Auf Servern ohne Karte bleiben die Einstellungen über Mod Menu erreichbar

#### Karte
- Das Spawn-Licht markiert auch obere Stufen, doppelte Stufen und umgedrehte Treppen

#### Behobene Fehler
- Beim Übernehmen von Xaeros Höhlen wird gerade Aufgezeichnetes nicht mehr überschrieben
- Nach dem Verlassen einer Welt bleibt ihre Karte nicht mehr offen
- Die Verwaltung bleibt nicht mehr auf „lädt“ hängen
- Die alte Welt bleibt nach dem Wechsel nicht im Bildspeicher
- Radiertes und gelöschte Nachrichten gehen beim Verlassen nicht verloren

#### Unter der Haube
- Große Teile der Mod sind in kleinere, übersichtlichere Bausteine zerlegt

## 0.59.2

**Fehlerbehebung**

- Die 3D-Minimap zeigt in Räumen keine einfarbigen Flächen ohne Textur mehr.
- Eine fremde Grundkarte mit unvollständigen Angaben schaltet die geteilte Karte nicht mehr ab.

### Ausführlich
#### 3D-Ansicht
- Die 3D-Minimap zeichnet Räume neu, sobald die Blockbilder nachkommen; einfarbige Flächen ohne Textur bleiben nicht mehr stehen

#### Geteilte Karte
- Eine fremde Grundkarte mit unvollständigen Angaben schaltet die geteilte Karte nicht mehr ab

## 0.59.1
**Fehlerbehebung**

- Nah herangezoomt baut sich die 3D-Karte etwa doppelt so schnell auf.
- Kein Absturz mehr, wenn die Verbindung zum Server abreißt oder man beim Ziehen mit rechts Esc drückt.
- Unter Windows kann ein Absturz beim Speichern keine Kartendateien mehr löschen.
- Beim Teilen über eine wacklige Verbindung geht nichts mehr verloren.
- Verbietet ein Server die Karte, bleibt sie jetzt auf jedem Weg zu.
- Textfelder behalten den Fokus, Esc schließt zuerst das Feld, Doppelklick legt nichts mehr doppelt an.
- Lange Stiftstriche werden nicht mehr abgeschnitten.
- Kleine Fehler bei Minimap, Fotos, Aufgabenliste, Trackpad-Scrollen, Suche und Weltnamen mit Sonderzeichen behoben.

### Ausführlich
#### Leistung
- Nah herangezoomt werden 3D-Kartenstücke etwa doppelt so schnell berechnet, bei gleichem Bild
- Postfach, Statistiken und Galerie kosten je Bild weniger Arbeit
- Spieler und Kartenkacheln werden nur noch bei Änderungen neu sortiert
- Gebietsrahmen werden nur bei einer neuen Gebietsliste neu ausgewählt

#### Abstürze und Speichern
- Kein Absturz mehr beim Ziehen mit der rechten Maustaste, wenn man dabei Esc drückt
- Kein Absturz mehr, wenn die Verbindung zum Server abreißt
- Unter Windows kann ein Absturz beim Speichern keine Kartendateien mehr löschen
- Speicherfehler werden gemeldet
- Gleich aussehende Weltnamen bekommen eigene Ordner
- Import aus Xaero und Aufzeichnung teilen sich eine Kachel, ohne sich zu überschreiben

#### Verbindung
- Verworfene Kartenteile gehen nicht mehr verloren
- Eine tote Kartenverbindung wird erkannt; nur ein unbeantworteter Ping trennt sie
- Fremde Beitrittsadressen und übergroße Daten werden strenger geprüft
- Eine Sendepause gilt nicht mehr über einen neuen Verbindungsaufbau hinaus
- Verbietet ein Server die Karte, bleibt sie auf jedem Weg zu

#### Bedienung
- Textfelder behalten den Fokus, wenn sich das Fenster neu aufbaut
- Esc schließt zuerst das Textfeld und die Trefferliste
- Doppelklick auf „Speichern“ legt nichts mehr doppelt an
- Scrollen mit dem Trackpad funktioniert besser, auch im Fehlerbericht
- Die Suche in den Einstellungen filtert alle Einstellungen
- Eine zweite Maustaste stört Werkzeuge nicht mehr
- Zeilen der Tastenübersicht überlappen nicht mehr
- Zeilenumbrüche in Fenstern werden gemerkt

#### Kleine Korrekturen
- Lange Stiftstriche werden nicht mehr abgeschnitten
- Geteilte Fotos lassen sich löschen
- Das Spielerverbot eines Servers gilt auch für Xaero-Freunde
- Fotos erscheinen in der richtigen Sprache
- Hinweise unter der Minimap und die Minimap-Knöpfe sitzen richtig
- Weltliste und Aufgabenliste bei offenem Chat korrigiert
- Gebietsrahmen und Gebietsname sind nicht mehr doppelt verschoben
- Beim Abschalten des Spawn-Lichts wird sein Speicher freigegeben

## 0.59.0
**Großes Update**

- Neu: „Spawn-Licht“ in den Karteneinstellungen zeigt rot, wo im Dunkeln Monster erscheinen können (nicht im Nether).
- Der Zoom der Minimap ist stufenlos.
- Die Zeilen unter der Minimap lassen sich größer und kleiner stellen, auch ohne Kasten.
- Die Bildersymbole auf der Karte sind ein schlichter Fotoapparat und lassen sich bei den Wegpunkten ausblenden.
- Weit herausgezoomt behalten Blöcke ihre Körnung, die 3D-Ansicht ist schärfer.
- Gebietsrahmen erscheinen erst, wenn das Gebiet ins Bild passt, und zittern nicht mehr.
- Der Xaero-Import übernimmt auch die Böden in Häusern. Wer schon importiert hat, bekommt sie von selbst nachgereicht.
- Geschlossene Zauntore stehen auf der 3D-Karte nicht mehr offen.
- Gemeinschaftskarten können so eingestellt werden, dass nur die unveränderte Original-Mod senden darf.

### Ausführlich
#### Karte
- Neu: „Spawn-Licht“ in den Karteneinstellungen färbt rot, wo kein Blocklicht hinfällt und Monster erscheinen können
- Das Spawn-Licht gibt es nicht im Nether; solange es an ist, ist die Karte flach
- Herausgezoomt behalten Blöcke ihre Körnung statt zu glatten Farbflächen zu werden
- Gras, Sand und Stein sind gedreht wie im Spiel, ohne sichtbares Raster
- Die 3D-Ansicht ist schärfer
- Gebietsrahmen erscheinen erst, wenn das Gebiet ins Bild passt, und zittern beim Ziehen nicht mehr
- Geschlossene Zauntore stehen auf der 3D-Karte nicht mehr offen
- Bildersymbole sind ein schlichter Fotoapparat und lassen sich im Wegpunkt-Feld ausblenden

#### Minimap
- Der Zoom ist stufenlos, mit Regler und Mausrad in den Minimap-Einstellungen
- Die Schriftgröße der Zeilen darunter ist einstellbar
- Der Kasten hinter den Zeilen ist abschaltbar

#### Xaero-Import
- Die Böden in Häusern werden mit allen Höhenschichten übernommen
- Wer schon importiert hat, bekommt sie von selbst nachgereicht

#### Gemeinschaftskarten
- Betreiber können einstellen, dass nur die unveränderte Original-Mod senden darf
- Umgebaute Fassungen bekommen die Meldung, dass nur das Original angenommen wird

## 0.58.0
**Großes Update**

- Die 3D-Karte sieht jetzt aus wie auf der Webseite. Ebene Flächen, Dächer und das Meer bleiben eben und wölben sich nicht mehr.
- Karotten und andere Pflanzen scheinen nicht mehr durch Hauswände.
- Wasser ist durchsichtig mit echter Tiefe: Du siehst Grund, Korallen und Seetang darunter.
- Nachts bleibt das Licht an seinem Platz, auch an Wänden und auf Dächern.
- Felder sehen auch von weiter weg voll aus, die hellen Linien darauf sind weg.
- Köpfe, Wegpunkte, Linien und Bereiche stehen auch auf Türmen und in Löchern an der richtigen Stelle.
- Zimmerecken beim Aufschneiden stehen auf der richtigen Höhe.

### Ausführlich
#### 3D-Ansicht
- Die 3D-Karte nutzt eine echte Kamera mit Tiefe und sieht aus wie auf der Webseite
- Ebene Flächen, Dächer und das Meer bleiben eben und wölben sich nicht mehr
- Karotten und andere Pflanzen scheinen nicht mehr durch Hauswände
- Wasser ist durchsichtig mit echter Tiefe: Grund, Korallen und Seetang sind darunter zu sehen
- Nachts bleibt das Licht an seinem Platz, auch an Wänden und auf Dächern
- Felder sehen auch von weiter weg voll aus
- Die hellen Linien auf Feldern sind weg
- Köpfe, Wegpunkte, Linien und Bereiche sitzen auf Türmen und in Löchern richtig
- Die Koordinaten unter der Maus stimmen auf Türmen und in Löchern
- Zimmerecken beim Aufschneiden stehen auf der richtigen Höhe

## 0.57.0
**Großes Update**

- Ganz nah herangezoomt sieht die Karte aus wie beim Fliegen: Jeder Block hat seine echte Form aus dem Spiel, auch Stufen, Hebel, Seerosen, Köpfe und Golems.
- Öfen, Fässer, Bücherregale und Leuchtfeuer zeigen ihre richtigen Seiten.
- Blöcke voll Wasser stehen sichtbar im Wasser, fließendes Wasser und Lava sind schräg wie im Spiel.
- Redstone, Pulverschnee und Hängemoos fehlen nicht mehr. Ackerboden ist so hell oder dunkel wie im Spiel.
- Die neuen Formen erscheinen auf gemeinsamen Karten, sobald jemand die Stelle wieder besucht.

### Ausführlich
#### 3D-Ansicht
- Ganz nah hat jeder Block, der kein voller Würfel ist, seine Form aus dem Spiel: Stufen, Treppen, Zäune, Mauern, Hebel, Seerosen, Köpfe, Golems
- Öfen, Fässer, Bücherregale und Leuchtfeuer zeigen ihre richtigen Seiten
- Blöcke voll Wasser, etwa Korallen, Treppen und Mauern, stehen sichtbar im Wasser
- Fließendes Wasser und Lava haben schräge Oberflächen
- Die Perspektive entspricht dem Blick beim Fliegen
- Redstone, Pulverschnee und Hängemoos fehlen nicht mehr
- Ackerboden ist so hell oder dunkel wie im Spiel

#### Gemeinschaftskarte
- Die neuen Formen erscheinen dort, sobald jemand die Stelle wieder besucht

## 0.56.0
**Großes Update**

- „Beim Start verbinden“ geht jetzt auch mit deinen eigenen Welten.
- Die Galerie zeigt Kartenbilder und deine Screenshots auf der Karte zusammen, mit Kennzeichen.
- Der Xaero-Import übernimmt auch die Biome. Wer schon importiert hat, bekommt sie von selbst nachgereicht.
- In Räumen springt die Minimap nicht mehr zwischen innen und außen.

### Ausführlich
#### Verbinden
- „Beim Start verbinden“ geht auch mit eigenen Einzelspielerwelten, einstellbar oder mit `/map autojoin` in der Welt

#### Galerie
- Kartenbilder und eigene Screenshots auf der Karte stehen zusammen
- Jedes Bild hat ein Kennzeichen, den Ort und die Angabe, ob es geteilt ist

#### Xaero-Import
- Die Biome werden mit übernommen, auf die eigene und die gemeinsame Karte
- Wer schon importiert hat, bekommt sie von selbst nachgereicht

#### Minimap
- In Räumen, auch mit Fenstern, bleibt sie drinnen und springt nicht nach außen

## 0.55.0
**Großes Update**

- Räume und Höhlen, die du siehst, kommen wieder auf die gemeinsame Karte. Sehen können sie nur Mitglieder; die Webseite zeigt ihnen dasselbe wie die Mod.
- Der Xaero-Import übernimmt auch Höhlen. Wer schon importiert hat, drückt einmal „Mit Xaero synchronisieren“.
- Nah herangezoomt stehen Pflanzen, Fackeln, Zäune, Lagerfeuer, Truhen, Betten, Banner und Schilder räumlich da.
- Aufgaben legst du wie Wegpunkte an: mit Höhe, geteilt oder privat, Art und Symbol aus jedem Block oder Gegenstand. Die Liste am Inventar sieht aus wie auf der Karte.
- Der Höhenregler zeigt deine Höhe, und der Schnitt kann dir folgen. Ungesehenes bleibt schwarz.
- Neuer Schalter „3D-Optik“. Die Karte sieht aus wie dein Ressourcenpaket.
- Server und Kartenbesitzer können Truhen, Schilder, Banner, Köpfe, Schalter oder Erze ausblenden.
- Vulkane und andere offene Krater sehen beim Aufschneiden richtig aus, herausgezoomt ist die Karte schärfer.

### Ausführlich
#### Höhlen und Räume
- Räume und Höhlen, die du siehst, gehen wieder auf die gemeinsame Karte
- Sehen können sie dort nur Mitglieder, in der Mod und auf der Webseite
- Alle anderen sehen nur, was von oben und vom Freien aus zu sehen ist
- Was der gemeinsamen Karte noch fehlt, reicht die Mod nach und nach nach
- Unaufgedecktes im Höhenschnitt ist schwarz statt Deepslate

#### Höhenregler
- Ein Strich und dein Kopf zeigen deine Höhe
- Ein Klick auf den Kopf rastet ein, der Schnitt geht dann mit dir
- Im Nether und End springt er einmal dorthin
- Eingerastet in einem Raum wird knapp unter der Decke aufgeschnitten
- An der Oberfläche zeigt das Höhenfeld nur noch das Symbol

#### 3D-Ansicht
- Nah herangezoomt stehen Gräser, Farne, Topfpflanzen, Truhen, Betten, Banner, Schilder, Knöpfe, Pflanzen, Fackeln, Zäune und Lagerfeuer räumlich da
- Fließendes Wasser hat seine eigene Höhe
- Die Minimap ist nah herangezoomt ebenfalls räumlich, auch rund und gedreht
- Neuer Schalter „3D-Optik“; ausgeschaltet ist die Karte flach und sammelt dafür nichts
- Alle Blöcke sehen aus wie in deinem Ressourcenpaket, auch dem vom Server, auch nach dem Wechseln
- Vulkane und andere offene Krater sehen beim Aufschneiden richtig aus
- Herausgezoomt ist die Karte schärfer
- Wände zu unbekannten Gebieten haben eine dunkle Kante

#### Xaero-Import
- Xaeros Höhlenschichten werden mit übernommen
- Wer schon importiert hat, drückt einmal „Mit Xaero synchronisieren“
- Was mit der Mod gesehen wurde, überschreibt der Import nie
- Angeboten wird er nur, wenn es von dem Server eine Xaero-Karte gibt

#### Aufgaben
- Aufgaben legst du wie Wegpunkte an: Name, Koordinaten mit Höhe, Art, Symbol, Beschreibung, Material
- Neue Arten: Base, Abbau, Farm, Struktur, Portal, Dorf
- Als Symbol geht jeder Block oder Gegenstand
- Aufgaben sind geteilt oder privat; private bleiben auf deinem Rechner
- Auf der Karte erscheinen sie als gelber Kasten, übernommene grün
- Die Liste am Inventar sieht aus wie auf der Karte: Köpfe und Namen, Beschreibung beim Drüberfahren, Klick öffnet die Karte
- Abhaken in der Liste braucht einen zweiten Klick
- „Zurück“ steht links, „Speichern“ grün rechts, bei Aufgaben und Wegpunkten

#### Verbote und Ausblenden
- Server können 3D-Optik, Erze oder Kisten verbieten
- Server und Kartenbesitzer können Truhen, Schilder, Banner, Köpfe, Schalter oder Erze ausblenden
- Aufgehoben sind sie wieder zu sehen

#### Sonstiges
- Der feste Knopf „Mit Insel-Webseite verbinden“ über dem Suchfeld ist weg; in der Lobby steht unten links „Lobby“

## 0.54.1
**Fehlerbehebung**

- Pflanzen, Fackeln, Lagerfeuer und Zäune stehen nah herangezoomt räumlich da
- Selbst gesehene Räume und Höhlen gehen wieder auf die gemeinsame Karte, sichtbar nur für Mitglieder

### Ausführlich
#### 3D-Ansicht
- Blumen, Getreide, Setzlinge, Pilze, Zuckerrohr und Fackeln stehen räumlich, in Mod und Webseite
- Lagerfeuer haben Scheite und Flamme, auch Seelenlagerfeuer; gelöschte sind ohne Flamme
- Zäune bestehen aus Pfosten und Riegeln
- Glasscheiben, auch sehr hohe, sind als Fläche erkennbar
- Das Relief ist herausgezoomt schärfer
#### Höhlen und Räume
- Das Innere von Höhlen wird zusätzlich mit geradem Blick erfasst
- Selbst Gesehenes geht wieder mit auf die gemeinsame Karte, zu sehen nur für Mitglieder
- Fehlendes wird nach und nach nachgeholt

## 0.54.0
**Großes Update**

- Höhlen und Innenräume bleiben jetzt auf deinem Rechner und werden nicht mehr mit der gemeinsamen Karte geteilt.
- Jeder kann seine selbst erkundete Karte mit dem Höhenregler aufschneiden.
- Wegpunkte sind nach Sets in eigenen Kästen geordnet. Rechtsklick auf deinen Kopf setzt einen Wegpunkt an deinem Standort.
- Willkommen und Verbinden sind klarer; /map help zeigt nur noch die wichtigen Befehle, der Sparmodus heißt /map lite.
- Die Karte sagt, ob sie verbindet oder lädt. Fehlerberichte haben ein deutliches Eingabefeld und sagen, was danach passiert.
- Clan-Events schlagen Blöcke und Mobs vor, die Laufzeit ist einstellbar, anlegen darf sie nur das Team.

### Ausführlich
#### Höhlen und Räume
- Höhlen und Innenräume werden nur auf deinem Rechner erfasst und nicht mehr geteilt
- Der Höhenregler schneidet die selbst erkundete Karte für alle auf
- Die Minimap zeigt unter der Erde deinen eigenen Schnitt

#### Wegpunkte
- Jedes Set ist ein aufklappbarer Kasten, eigene und geteilte getrennt
- Das Auge zum Einblenden steht in einer Spalte
- Rechtsklick auf deinen Kopf setzt einen Wegpunkt genau an deinem Standort
- Ein Set kann man selbst löschen, erst mit dem zweiten Klick; geteilte Sets nur das Team

#### Bedienung
- Willkommen und Verbinden sind klarer
- Schalter unter „Verbinden“ erklären sich beim Drüberfahren, der Verbinden-Knopf ist hervorgehoben
- `/map help` zeigt nur die wichtigen Befehle, die Vervollständigung schlägt nur diese vor
- Unvollständige Befehle gehen nie an den Server
- Der Sparmodus heißt `/map lite`
- „Tastenbelegung ändern“ öffnet die Steuerung bei den Tasten der Mod
- Die Tasten-Warnung nennt nur Konflikte mit fremden Tasten
- Die Karte sagt unten, ob sie verbindet, Kacheln lädt oder den Server nicht erreicht
- Der Xaero-Import zeigt Vorbereitung und Fortschritt und startet nicht doppelt
- Dein Kopf steht in der räumlichen Ansicht an seiner echten Stelle
- Fehlerberichte haben ein deutliches Eingabefeld und sagen, was danach passiert

#### Events
- Clan-Events schlagen Blöcke und Mobs vor
- Die Laufzeit ist einstellbar
- Anlegen darf sie nur das Team

## 0.53.4
**Fehlerbehebung**

- Beim Fliegen arbeitet die Karte im Hintergrund deutlich weniger und braucht weniger Arbeitsspeicher nebenbei.
- Die Minimap kostet weniger Leistung.
- Das Spielprotokoll wird nicht mehr mit Meldungen über gesendete Blöcke gefüllt.

### Ausführlich
#### Leistung
- Beim Fliegen arbeitet die Karte im Hintergrund deutlich weniger
- Dabei entsteht weniger Speicherbedarf nebenbei
- Die Minimap kostet weniger Leistung

#### Protokoll
- Das Spielprotokoll wird nicht mehr mit Meldungen über gesendete Blöcke gefüllt

## 0.53.3
**Fehlerbehebung**

- Zeichnest du für eine Gruppe, landet der Strich nicht mehr versehentlich bei allen.
- Deine Wegpunkte und Zeichnungen werden nicht mehr überschrieben, wenn ihre Datei kurz nicht lesbar ist. Auch gesehene Räume bleiben dann erhalten.
- Nach Teilen aus und wieder ein sehen dich die anderen auch, wenn du stillstehst.
- Clan-Stats gehen nicht mehr verloren, wenn der Server lange nicht erreichbar ist.
- Weit herausgezoomt bleiben die Nachtlichter stehen, statt ständig neu zu erscheinen.
- Ein Foto aus einer alten Chatfrage landet nicht mehr auf der falschen Karte.
- Eingetippte Koordinaten eines Gebiets und die Höhe im Nether bleiben richtig.
- Die Karte ist besser gegen fremde Kartenserver abgesichert.
- Ein gesendeter Nachrichtentext steht nach einem Neustart nicht wieder im Schreibfeld.

### Ausführlich
#### Zeichnen und Postfach
- Ein Strich für eine Gruppe landet nicht mehr versehentlich bei allen
- Wird eine Gruppe ungültig, wird ihr Strich nicht für alle sichtbar
- Ein gesendeter Nachrichtentext steht nach einem Neustart nicht wieder im Schreibfeld

#### Daten
- Wegpunkte und Zeichnungen werden nicht überschrieben, wenn ihre Datei kurz unlesbar ist
- Gesehene Räume bleiben bei Lesefehlern erhalten
- Clan-Stats gehen nicht verloren, wenn der Server lange nicht erreichbar ist
- Hängende Antworten blockieren die Stats nicht mehr

#### Verbindung
- Nach Teilen aus und wieder ein sehen dich die anderen auch, wenn du stillstehst
- Auch Blöcke und Biome werden auf der neuen Verbindung wieder gemeldet

#### Karte
- Weit herausgezoomt bleiben Nachtlichter stehen, statt ständig neu zu erscheinen
- Nach dem Verlassen einer Welt wird ihre Karte freigegeben
- Ein Foto aus einer alten Chatfrage landet nicht mehr auf der falschen Karte
- Eingetippte Koordinaten eines Gebiets und die Höhe im Nether bleiben richtig
- Verschieben und Koppeln von Wegpunkten führt zu keinen Folgefehlern mehr

#### Sicherheit
- Daten fremder Kartenserver werden strenger geprüft: Namen, Block- und Texturnamen und Symbolgrößen

## 0.53.2
**Fehlerbehebung**

- Auf einfachen PCs bleibt das Spiel beim Zoomen auf der Karte deutlich flüssiger.
- Nah herangezoomt kostet die Karte weniger Leistung, vor allem wenn sie stillsteht.
- Beim ersten Start auf einer gemeinsamen Karte lädt sie im Hintergrund langsam nach, statt die Leitung zu füllen.
- Der Höhenregler braucht nur noch halb so viel Speicher und ruckelt weniger.

### Ausführlich
#### Leistung
- Auf einfachen PCs bleibt das Spiel beim Zoomen deutlich flüssiger
- PCs mit höchstens vier Kernen rechnen Kartenbilder mit nur einem Faden
- Eine stillstehende räumliche Karte wird nicht mehr in jedem Bild neu berechnet
- Bildspeicher wird wiederverwendet
- Hat das Spiel wenig Speicher, werden weniger aufgeschnittene Kacheln behalten
- Der Höhenregler braucht nur noch halb so viel Speicher und ruckelt weniger

#### Gemeinschaftskarte
- Beim ersten Start lädt sie im Hintergrund langsam nach, statt die Leitung zu füllen
- Blöcke, die dem Kartenserver fehlen, werden einmal je Sitzung erneut geschickt
- Sehr große Chunks gehen in zwei Nachrichten

## 0.53.1
**Fehlerbehebung**

- Der Höhenregler läuft viel flüssiger, und die Karte wird nah herangezoomt schneller fertig.
- Räume und Häuser fehlen nicht mehr, wenn du beim Laden schnell weiterläufst, die Welt wechselst oder die Verbindung kurz abreißt.
- Nach dem Aus- und Wiedereinschalten der Karte kommt nach, was in der Zwischenzeit gebaut wurde.
- Aufgeschnittenes als Bild oder Bereich gespeichert: Die Höhe bleibt, auch wenn du den Regler danach weiterschiebst.
- Fehlende Blöcke auf der gemeinsamen Karte werden von selbst nachgereicht.
- Felder zeigen auf der gemeinsamen Karte wieder, wie weit sie gewachsen sind.
- Läuft dein Spielerausweis ab, verbindet sich die Karte von selbst neu.
- `/map point remove` entfernt immer den Punkt, der in der letzten Liste stand.
- Die Suche nach Spielern und die Symbole der Wegpunkte versuchen es nach einem Aussetzer von selbst noch einmal.

### Ausführlich
#### Höhenregler
- Deutlich flüssiger: Aufschneiden braucht rund zehnmal weniger Aufwand
- Jedes Bild entsteht ganz auf einer Höhe
- Gespeicherte Bilder und Bereiche behalten ihre Höhe, auch wenn du den Regler weiterschiebst

#### Erfassen
- Echte Blöcke werden etwa fünfmal schneller erfasst
- Räume und Häuser fehlen nicht mehr bei schnellem Weiterlaufen, Weltwechsel oder kurzem Verbindungsabriss
- Nach Aus- und Einschalten der Karte kommt nach, was inzwischen gebaut wurde
- Nach einem neuen Ressourcenpaket stimmt die Darstellung

#### Gemeinschaftskarte
- Fehlende Blöcke werden von selbst nachgereicht
- Felder zeigen wieder, wie weit sie gewachsen sind
- Ein abgelaufener Spielerausweis wird erneuert und die Karte verbindet sich neu

#### Bedienung
- Enter oder Klick im Suchfenster öffnet die Karte beim gefundenen Ort
- `/map point remove` entfernt immer den Punkt aus der letzten Liste
- Spielersuche und Wegpunkt-Symbole versuchen es nach einem Aussetzer selbst noch einmal

## 0.53.0
**Großes Update**

- Nah herangezoomt zeigt die Karte jetzt die echten Blöcke: glatte Wände, Fenster, Dachüberstände, Zäune und Glashäuser wie im Spiel.
- Der Höhenregler schneidet die Karte auf: Dach ab, und du schaust von oben in die Zimmer, noch tiefer in Keller und Höhlen, alles räumlich.
- Mausrad über dem Höhenregler: Block für Block höher oder tiefer.
- Auf der gemeinsamen Karte sehen nur Mitglieder in Häuser und Höhlen. Zu sehen ist nur, wo schon jemand war.
- Auf der gemeinsamen Karte haben Erdhänge wieder Erde an der Seite statt überall Gras.
- Orte, die noch niemand mit dieser Version besucht hat, sehen vorerst aus wie bisher.

### Ausführlich
#### 3D-Ansicht
- Nah herangezoomt zeigt die Karte echte Blöcke: glatte Wände, Fenster, Dachüberstände, Zäune und Glashäuser
- Der Höhenregler schneidet die Karte auf: Dächer ab, Zimmer, Keller und Höhlen räumlich
- Das Mausrad über dem Höhenregler geht Block für Block höher oder tiefer
- Erdhänge haben auf der gemeinsamen Karte wieder Erde an der Seite
- Orte, die noch niemand mit dieser Version besucht hat, sehen vorerst aus wie bisher

#### Gemeinschaftskarte
- Nur Mitglieder sehen in Häuser und Höhlen
- Zu sehen ist nur, wo schon jemand war
- Ohne Verbindung schneidet der Regler auf, was du selbst gesehen hast

## 0.52.0
**Großes Update**

- Die offene Karte läuft viel flüssiger: Minecraft zeichnet die Welt dahinter nur noch gelegentlich, zu sehen war sie dort ohnehin nicht.
- Verschieben, Zoomen und die nahe räumliche Ansicht laufen ohne Ruckeln.
- Kartenbilder sind bis zu doppelt so schnell fertig und brauchen weniger Speicher. Die Karte sieht genauso aus wie vorher.
- Die Aufzeichnung beim Laufen und Fliegen kostet weniger, lange Ruckler dabei sind weg.
- Achievements verdecken die offene Karte wirklich nicht mehr: Sie erscheinen, sobald du sie schließt.

### Ausführlich
#### Leistung
- Hinter der offenen Karte zeichnet Minecraft die Welt nur noch viermal je Sekunde, ohne Weichzeichner und ohne Minimap
- Verschieben, Zoomen und die nahe räumliche Ansicht laufen ohne Ruckeln
- Kartenbilder sind bis zu doppelt so schnell fertig und brauchen weniger Speicher
- Die Aufzeichnung beim Laufen und Fliegen kostet weniger, lange Ruckler sind weg
- Die gemeinsame Karte prüft Kacheln nur noch bei Neuigkeiten
- Die Verbindungszeile wird nicht mehr ständig neu gelesen

#### Behobene Fehler
- Gemeldete Kartenteile gehen beim Nachladen nicht verloren
- Achievements verdecken die offene Karte nicht mehr; sie erscheinen nach dem Schließen

## 0.51.0
**Großes Update**

- Nah herangezoomt ist die Karte jetzt räumlich: Du schaust in der Bildmitte gerade nach unten, und Blöcke gehen von dort in alle Richtungen nach außen.
- Bäume haben Kronen mit Seiten, einen Stamm und Boden darunter.
- Gebäude und Klippen zeigen ihre Wände bis zum Boden statt langgezogener Dächer.
- Koordinaten und Rechtsklick treffen den Block, den du unter der Maus siehst.
- Auf der Webseite sieht es genauso aus.

### Ausführlich
#### 3D-Ansicht
- Nah herangezoomt ist die Karte räumlich: in der Bildmitte gerade von oben, nach außen gekippt
- Bäume haben Kronen mit Seiten, einen Stamm und Boden darunter
- Gebäude und Klippen zeigen Wände bis zum Boden statt langgezogener Dächer
- Koordinaten und Rechtsklick treffen den Block unter der Maus, auch auf hohen Dächern
- Die Webseite sieht genauso aus

## 0.50.0
**Großes Update**

- Neue Beleuchtung: Berge und Täler sehen aus wie auf einer Landkarte mit Relief, statt aus vielen einzelnen Schatten zu bestehen.
- Nah herangezoomt siehst du die Seiten höherer Blöcke und weiche Ecken wie im Spiel.
- Nachts leuchten Fackeln, Laternen, Lava und andere Leuchtblöcke auf der Karte, berechnet allein aus der Karte.
- Weiter draußen ist die Karte schärfer.
- Wasser ist kräftiger blau, wie im Spiel.
- Die Karte auf der Webseite sieht jetzt genauso aus.

### Ausführlich
#### Licht
- Relief aus dem geglätteten Gelände statt vieler einzelner Schatten
- Weiche Ecken neben höheren Blöcken wie im Spiel
- Nachts leuchten Fackeln, Laternen, Lava und andere Leuchtblöcke, auch auf der Gemeinschaftskarte
- Nachts ist die Karte dunkel und bläulich

#### Karte
- Nah herangezoomt siehst du Süd- und Ostseiten höherer Blöcke mit echter Textur
- Jede Zoomstufe ist scharf, auch zwischen zwei Stufen
- Wasser ist kräftiger blau
- Mod und Webseite zeigen dieselbe Stelle gleich, bei Tag und bei Nacht

## 0.49.0
**Großes Update**

- Die Karte lädt schneller: Gerade Sichtbares bekommt beim Zoomen und Öffnen Vorrang.
- Karte ist von selbst an; beim ersten Öffnen fragt eine Willkommens-Ansicht nach der Mini-Map, zeigt die belegten Tasten und bietet den Xaero-Import an.
- „Mit Insel-Webseite verbinden“ steht dauerhaft über dem Suchfeld, solange du nicht verbunden bist.
- Dimension oben links als echte Blöcke (Gras-, Netherite-, Endblock) – Texture-Packs ändern sie mit; die Auswahl klappt nach rechts auf.
- Höhenanzeige schlichter: nur noch das Symbol mit „Surface“ oder der Y-Zahl, schmaler Rahmen am Regler.
- Marker und Custom-Icons sind kleiner und ohne störenden runden Rand; Spielerköpfe auf der Mini-Map kleiner.
- Koordinaten von Wegpunkten und im Rechtsklick-Menü kopiert erst der Doppelklick – ein Hinweis erklärt es, das Menü bleibt offen.
- Ein/Aus-Schalter zeigen jetzt einen Haken statt eines grünen Feldes.
- Team-Funktionen sind am Symbol und am Text orange, nicht mehr als Strich am Rand; die Clan-Stats sind ins Drei-Punkte-Menü gewandert, das Tode-Icon ist weg.
- Achievements verdecken die offene Karte nicht mehr.
- Statuszeilen wie „Fertig“ verschwinden nach ein paar Sekunden von selbst; der Xaero-Abgleich zählt die fehlenden Chunks.
- „Mini“ heißt „Sparmodus“, „My Own Map“ heißt „Eigene Karte dieser Welt“; Stats-Fragen und /playtime kommen erst nach dem Verbinden.
- Eine neue Gruppe ohne Namen meldet einen Fehler; der Postfach-Hinweis nennt nur noch die Weiterleitung an Discord.
- In der Verwaltung erklären Hover-Texte Helfer, Beiträge zurücknehmen und Team; die Übersicht zeigt Kopf und Block dazu.

### Ausführlich
#### Erster Start
- Die Karte ist von selbst an
- Eine Willkommens-Ansicht fragt nach der Minimap, zeigt die belegten Tasten mit Konflikten und bietet den Xaero-Import an
- Fragen zu Stats und der Hinweis auf `/playtime` kommen erst nach dem Verbinden
- „Mit Insel-Webseite verbinden“ steht über dem Suchfeld, solange du nicht verbunden bist

#### Aussehen
- Die Dimension oben links ist ein echter Block (Gras, Netherite, End), den Texturenpakete mit ändern; die Auswahl klappt nach rechts auf
- Die Höhenanzeige zeigt nur das Symbol mit „Surface“ oder der Y-Zahl
- Der Rahmen am Regler ist schmaler
- Marker und eigene Symbole sind kleiner und ohne runden Rand
- Spielerköpfe auf der Minimap sind kleiner
- Ein/Aus-Schalter zeigen einen Haken statt eines grünen Feldes
- Team-Funktionen sind an Symbol und Text orange
- Das Kreuz im Rechtsklick-Menü sitzt mittiger

#### Bedienung
- Gerade Sichtbares lädt beim Zoomen und Öffnen zuerst
- Koordinaten kopiert erst der Doppelklick; ein Hinweis erklärt es, das Menü bleibt offen
- Clan-Stats sind im Drei-Punkte-Menü, das Tode-Symbol ist weg
- Achievements und Mitteilungen verdecken die offene Karte nicht
- Statuszeilen verschwinden nach einigen Sekunden
- Der Xaero-Abgleich zählt die fehlenden Chunks
- „Mini“ heißt „Sparmodus“, „My Own Map“ heißt „Eigene Karte dieser Welt“
- Eine Gruppe ohne Namen meldet einen Fehler
- Der Postfach-Hinweis nennt nur noch die Weiterleitung an Discord nach 2 Tagen
- In der Verwaltung erklären Hinweise Helfer, Team und Zurücknehmen; die Übersicht zeigt Kopf und Block

## 0.48.0
**Großes Update**

- „Verbinden“ ist eine eigene große Ansicht; Einstellungen und Verwaltung füllen den Bildschirm und haben eine Suche.
- In der Galerie kannst du die Projekte der Webseite ansehen.
- Nachrichten durchsuchen; das Team kann unter „Alle“ alles laden und je Spieler filtern.
- Geteilte Wegpunkt-Sets können von selbst ablaufen (Team). Team-Funktionen sind orange markiert.
- Markierte Gebiete sind erst einmal ausgeblendet; der Hinweis zur sichtbaren Position im Chat ist weg.
- Zeichnen geht jetzt auch ohne Verbindung, mit drei Strichdicken; Gruppen-Zeichenflächen mit Einladen.
- Was du tippst, geht beim Schließen nicht mehr verloren.
- Alle Aufgaben stehen in einer Liste, mit Art, Notiz und mehreren Personen.
- Nach einem Screenshot kannst du das Foto auf die Karte setzen.
- Inseldorf und Schloss haben eine Infotafel; du siehst, wer wo seine Base hat.

### Ausführlich
#### Ansichten
- „Verbinden“ ist eine eigene große Ansicht mit Update-Knopf und Verbindungsvorschlag
- Einstellungen und Verwaltung füllen den Bildschirm; die Einstellungen haben eine Suche
- In der Galerie siehst du die Projekte der Webseite
- Status-Punkt am „Verbinden“-Knopf

#### Postfach
- Suche über Absender, Empfänger und Text
- Das Team lädt unter „Alle“ alle Seiten und filtert je Spieler
- Das Team gibt Fotoanfragen frei

#### Wegpunkte und Gebiete
- Geteilte Sets können nach 1, 12, 24 Stunden oder 3 Tagen ablaufen (Team)
- Markierte Gebiete sind erst einmal ausgeblendet, Schalter unter „Verbinden“
- Inseldorf und Schloss haben eine Infotafel
- Marker und Mitgliederliste zeigen, wer wo wohnt
- An Marker lassen sich Bilder hängen

#### Zeichnen
- Zeichnen geht ohne Verbindung, nur für dich
- Drei Strichdicken
- Gruppen-Zeichenflächen mit Einladen und Ausladen

#### Aufgaben und Fotos
- Alle Aufgaben stehen in einer Liste, mit Art, Vorlage, Notiz und mehreren Personen
- Nach einem Screenshot kannst du das Foto mit Standort auf die Karte setzen (fragen, immer, nie)

#### Sonstiges
- Getipptes bleibt nach dem Schließen und nach einem Absturz erhalten
- Team-Funktionen sind orange markiert
- Der Hinweis zur sichtbaren Position im Chat ist weg

## 0.47.0
**Großes Update**

- Wegpunkte sind jetzt privat (nur auf deinem PC) oder geteilt. Alles Private geht auch ohne Verbindung.
- Geteilte Sets siehst du im Spiel erst, wenn du beim Set auf das Auge klickst. Private Sets können nach 1, 12, 24 Stunden oder 3 Tagen verschwinden.
- Neue runde Marker mit Farben je Kategorie und den Symbolen der Karten-Webseite.
- Ein Klick auf einen Punkt kopiert die Koordinaten, die Entfernen-Taste löscht ihn, im Verlauf holst du ihn zurück.
- Übersichtlichere Rechtsklick-Menüs; die Clan-Stats haben einen eigenen Knopf.

### Ausführlich
#### Wegpunkte
- Sets sind privat (nur auf deinem PC) oder geteilt; neue Punkte sind privat
- Alles Private geht auch ohne Verbindung
- Geteilte Sets erscheinen im Spiel erst nach Klick auf das Auge
- Private Sets können nach 1, 12, 24 Stunden oder 3 Tagen verschwinden
- Runde Marker mit Farbe je Kategorie, Name und Koordinaten
- Eigene Symbole der Karten-Webseite
- Klick auf einen Punkt kopiert die Koordinaten
- Die Entfernen-Taste löscht den Punkt unter der Maus
- Im Verlauf gelöschter Wegpunkte holst du ihn zurück
- Selbst belegte Tasten öffnen die Wegpunkte oder ein bestimmtes Set

#### Bedienung
- Übersichtlichere Rechtsklick-Menüs mit Koordinaten oben und Farbe je Art
- Clan-Stats haben einen eigenen Knopf

## 0.46.0
**Großes Update**

- Dimension oben links als Symbol (Overworld, Nether, End), darunter ein Höhenregler; er geht jetzt auch ohne Kartenserver.
- Koordinaten oben rechts anklicken, neue eintippen, Enter: die Karte springt hin.
- Die Such-Taste öffnet nur das Suchfeld, ohne Karte. Ein Spielertreffer führt auf die Spieler-Seite, das Zeichen rechts zur Base.
- Nur noch „Karte öffnen“ ist mit einer Taste belegt; alte Vorgaben (J, N, H, Pfeile) werden einmal freigeräumt.
- Minimap kleiner, oben links, ohne Rand, mit kleinerem Pfeil; nach /map reset ist sie aus.
- Eine Xaero-Karte wird beim ersten Betreten von selbst übernommen. Schaden schließt die Karte.
- Weizenfelder werden herausgezoomt nicht mehr einfarbig, ungleiche Felder haben keine roten Streifen mehr, das Meer keine schwarzen Punkte.
- Weichere Berge, schmalere Schatten um hohe Bauten, Schatten folgen der Tageszeit (abschaltbar in den Einstellungen).
- Tier-Köpfe ohne Rahmen; Papagei, Gürteltier und Fische von der Seite.

### Ausführlich
#### Karte
- Dimension oben links als Symbol, Klick klappt Overworld, Nether und End aus
- Höhenregler darunter, auch ohne Kartenserver
- Koordinaten oben rechts anklicken, neue eintippen, Enter: die Karte springt hin
- Schaden schließt die Karte

#### Tasten und Suche
- Nur noch „Karte öffnen“ ist mit einer Taste belegt
- Alte Vorgaben (J, N, H, Pfeile) werden einmal freigeräumt
- Eine selbst belegte Such-Taste öffnet nur das Suchfeld, ohne Karte
- Ein Spielertreffer führt auf die Spieler-Seite, das Zeichen rechts zur Base

#### Minimap
- Kleiner, oben links, ohne Rand, mit kleinerem Pfeil
- Nach `/map reset` ist sie aus

#### Darstellung
- Weizenfelder werden herausgezoomt nicht mehr einfarbig
- Ungleiche Felder haben keine roten Streifen mehr
- Das Meer hat keine schwarzen Punkte mehr
- Weichere Berge und schmalere Schatten um hohe Bauten
- Schatten folgen der Tageszeit, abschaltbar
- Tierköpfe ohne Rahmen; Papagei, Gürteltier und Fische von der Seite

#### Xaero
- Eine Xaero-Karte wird beim ersten Betreten von selbst übernommen

## 0.45.0
**Großes Update**

- Uhr oben rechts: Klick auf „Tag“/„Nacht“ zeigt die Karte hell oder dunkel und hält sie so; Klick auf die Uhrzeit folgt der Spielzeit nicht mehr, nochmal folgt wieder. Nachts wird die Karte dunkler.
- Fehler behoben: Ein Xaero-Import ohne Verbindung zur gemeinsamen Karte wird jetzt beim nächsten Verbinden nachgeholt.

### Ausführlich
#### Tag und Nacht
- Die Uhr steht oben rechts neben den Koordinaten
- Klick auf „Tag“ oder „Nacht“ hält die Karte hell oder dunkel, das Wort ist dann durchgestrichen
- Klick auf die Uhrzeit folgt der Spielzeit nicht mehr, ein weiterer Klick folgt wieder
- Nachts wird die Karte dunkler

#### Behobene Fehler
- Ein Xaero-Import ohne Verbindung wird beim nächsten Verbinden auf die gemeinsame Karte nachgeholt

## 0.44.0
**Großes Update**

- Sperr- und Löschzonen mit Höhe: Die Oberfläche lässt sich abwählen, und unter der Erde gilt die Zone nur von Y bis Y.
- Fehler behoben: Eine Löschzone entfernt jetzt auch die Höhlen darunter.

### Ausführlich
#### Sperr- und Löschzonen
- „Oberfläche“ ist abwählbar; die Karte von oben läuft dann weiter
- Höhe von/bis unter der Erde; leer gilt für alles

#### Behobene Fehler
- Eine Löschzone entfernt auch die Höhlen darunter

## 0.43.0
**Großes Update**

- Höhlenkarte stufenlos: Der Regler wählt jede Höhe von Y -60 bis 99 und zeigt an jeder Stelle den höchsten Höhlenboden darunter, im Spiel und auf der Webseite.
- Auf der großen Karte sitzt der Regler unter der Ebenenauswahl; die Minimap folgt unter der Erde deiner Höhe.
- Höhlen übereinander bleiben erhalten, auch Höhlen in Bergen bis Y 99.

### Ausführlich
#### Höhlenkarte
- Der Regler wählt stufenlos jede Höhe von Y -60 bis 99
- Gezeigt wird an jeder Stelle der höchste Höhlenboden darunter
- Höhlen übereinander bleiben erhalten, auch in Bergen
- Unter der Erde beginnt der Regler auf deiner Höhe
- Der Regler sitzt unter der Ebenenauswahl
- Die Minimap folgt unter der Erde deiner Höhe
- Auf der Webseite wählen Mitglieder die Höhe ebenfalls stufenlos

## 0.42.0
**Großes Update**

- Gemeinsame Höhlenkarte in drei Höhen (Y 40, 0, -40): Wer unter der Erde ist, zeichnet die Höhlen um sich mit auf.
- Sehen können sie nur angemeldete Mitglieder, auf der großen Karte, auf der Minimap und mit dem Höhenregler auf der Webseite.
- Abschalten: „Höhlen teilen“ bei „Teilen“, „Höhlenkarte“ bei den Minimap-Einstellungen.

### Ausführlich
#### Höhlenkarte
- Unter der Erde werden die Höhlen um dich erfasst und geteilt, in drei Höhen (Y 40, 0, -40)
- Sehen können sie nur angemeldete Mitglieder: große Karte, Minimap und Höhenregler der Webseite
- Abschalten: „Höhlen teilen“ bei „Teilen“, „Höhlenkarte“ bei den Minimap-Einstellungen
- Server können die Höhlenansicht verbieten
- Sperrzonen und ausgeblendete Bereiche gelten auch in Höhlen

## 0.41.0
**Großes Update**

- Beim ersten Betreten eines Servers fragt die Mod, ob sie Xaeros Karte übernehmen soll, falls es eine gibt.
- Die Minimap kann sich mit der Blickrichtung drehen; mit gehaltener Taste H wird sie groß.
- Eigene Wegpunkte (Taste J, Rechtsklick auf die Karte, /map point) und Todespunkte, auch ohne Kartenserver.
- Auf Wunsch Chunk-Gitter, Schleim-Chunks (auf Servern mit /map seed) sowie Biom, Lichtstufe und Uhrzeit unter der Minimap.

### Ausführlich
#### Minimap
- Kann sich mit der Blickrichtung drehen; ein N am Rand zeigt Norden
- Mit gehaltener Taste H wird sie groß in der Mitte
- Chunk-Gitter, auf Wunsch auch auf der großen Karte
- Schleim-Chunks, in der eigenen Welt sofort, auf Servern nach `/map seed`
- Biom, Lichtstufe und Uhrzeit darunter, einzeln schaltbar

#### Wegpunkte
- Eigene Wegpunkte mit Taste J, Rechtsklick oder `/map point`, auch ohne Kartenserver
- Todespunkte auf Karte, Minimap und in der Welt (die letzten 5)

#### Xaero
- Beim ersten Betreten eines Servers fragt die Mod, ob sie Xaeros Karte übernehmen soll

#### Sonstiges
- Hinweis zur Haftung ergänzt

## 0.40.0
**Großes Update**

- Neuer Name: Die Mod heißt jetzt Milo’s Map. Karte, Einstellungen, Verbindung und eigene Tasten ziehen beim ersten Start mit um; die alte Datei „High Resolution Map Picture“ darf nicht daneben liegen.
- Sets vom Kartenserver heißen in Xaero „[Online] …“. Im Reiter Wegpunkte zeigt ein Haken, was in Xaero ist, und ein Kreispfeil, was live mitläuft.
- /playtime wird richtig gelesen: Gesamtzeit und alle Server einzeln, auch auf der Stats-Seite. Die bisher falschen Werte sind weg; einmal /playtime eingeben.
- Fehler melden geht jetzt auch ohne Kartenverbindung.
- Kreaturen auf Karte und Minimap: Monster, Tiere, Dorfbewohner und auf Wunsch Gegenstände, mit ihrem Gesicht, kleiner als Spielerköpfe. Alles einstellbar unter /map creatures.
- Server können Funktionen verbieten (Karte, Minimap, Kreaturen, Höhlenansicht, Wegpunkte, Spieler). Xaeros Verbote gelten auch hier.

### Ausführlich
#### Name
- Die Mod heißt jetzt Milo’s Map
- Karte, Einstellungen, Verbindung und Tasten ziehen beim ersten Start mit um
- Die alte Datei „High Resolution Map Picture“ darf nicht daneben liegen

#### Kreaturen
- Monster, Tiere und Dorfbewohner mit Gesicht auf Karte und Minimap, kleiner als Spielerköpfe
- Gegenstände auf Wunsch als Punkte
- Der Name erscheint unter der Maus
- Einstellbar unter `/map creatures`: Karte oder Minimap, Arten, Köpfe oder Punkte, Größe, Höhe

#### Verbote
- Server können Karte, Minimap, Kreaturen, Höhlenansicht, Wegpunkte und Spieler verbieten
- Xaeros Verbote gelten auch hier

#### Wegpunkte und Stats
- Sets vom Kartenserver heißen in Xaero „[Online] …“
- Ein Haken zeigt, was in Xaero ist, ein Kreispfeil, was live mitläuft
- `/playtime` wird richtig gelesen: Gesamtzeit und jeder Server einzeln
- Die falschen Werte sind gelöscht; einmal `/playtime` eingeben
- Fehler melden geht auch ohne Kartenverbindung

## 0.39.1
**Fehlerbehebung**

- Todespunkte zeigen auf der Minimap und in der Welt wieder das richtige Zeichen; Wegpunktnamen ragen nicht mehr hinter der Minimap hervor.
- Aufgaben, Zonen, Suche und Verlauf stimmen jetzt auch in Event-Welten.
- Angefangene Zeichnungen bleiben nicht mehr hängen; die Suche verdeckt die Ebenenwahl nicht mehr.
- Updates aus dem Spiel bleiben nicht mehr hängen und stellen bei Problemen die alte Version zuverlässiger wieder her.
- „Mit Xaero synchronisieren“ übersteht kurze Verbindungsabbrüche; beim Teilen gehen keine wartenden Änderungen mehr verloren.
- Biome: keine falschen Bilder nach einem Weltwechsel, Sperrzonen werden beachtet.
- Clan-Stats: Ernten mit Neupflanzen und benutzte Gegenstände zählen richtig, keine falschen Überholt-Meldungen.

### Ausführlich
#### Oberfläche
- Todespunkte zeigen auf Minimap und in der Welt das richtige Zeichen
- Marken und Namen stehen nicht mehr halb hinter der Minimap
- Aufgaben, Sperrzonen, Gebiete, Suche und Verlauf stimmen in Event-Welten
- Klick auf eine Aufgabe springt in ihre Dimension
- Neue Aufgaben gelten dort, wo du stehst
- Angefangene Zeichnungen werden beim Schließen der Karte sauber beendet
- Die Suche verdeckt die Ebenenwahl nicht mehr

#### Teilen und Update
- Updates haben eine Zeitgrenze, Reste alter Dateien stören nicht, die alte Version wird zuverlässiger wiederhergestellt
- „Mit Xaero synchronisieren“ übersteht kurze Abbrüche und hängt nicht mehr
- Wartende Änderungen der letzten Sitzung bleiben erhalten
- Sperrzonen gelten auch beim Neuladen und für Biome
- Keine Biombilder einer anderen Welt, verlorene Daten kommen neu
- Abrufe enden, wenn die Leitung stehen bleibt

#### Clan-Stats
- Ernten mit Neupflanzen, benutzte Gegenstände und Erfahrung nach dem Tod zählen richtig
- Keine falschen Überholt-Meldungen mehr
- Gesamtwerte kommen aus dem selbst geöffneten Statistik-Bildschirm

## 0.39.0
**Großes Update**

- Neuer Kartenschirm: Ebenenwahl oben links, Suche unten links, Knöpfe rechts am Rand.
- Die Suche findet Spieler, Orte, Wegpunkte und Biome, zeigt „zuletzt online“ und springt zur Base. Taste J öffnet sie.
- Neue Minimap: frei verschiebbar, eckig bis rund, mit Rahmen, Zoom und Randmarken.
- Wegpunkte und Tode siehst du auf Wunsch auch in der Welt.
- Biome auf der Karte: Grenzen und Namen, einzeln einschaltbar.
- Clan-Stats mit /mapstats: Ranglisten, Profile, Events und Meldungen, wenn dich jemand überholt. Hochgeladen wird erst, wenn du zustimmst.
- Die Post sieht aus wie ein E-Mail-Programm.
- Bilder renderst du per Rechtsklick auf einen markierten Bereich.
- Die Karte lädt auch weit herausgezoomt sofort; „Mit Xaero synchronisieren“ lädt fehlende Gebiete hoch.
- Neue Versionen meldet die Karte im Spiel; ein Klick lädt sie, beim nächsten Start sind sie aktiv.
- Behoben: Beim Verschieben zittert nichts mehr, eine Auswahl wirst du leicht wieder los.

### Ausführlich
#### Kartenschirm
- Ebenenwahl oben links, Suche unten links, Knöpfe rechts am Rand
- Die Suche findet Spieler, Orte, Wegpunkte und Biome, zeigt „zuletzt online“ und springt zur Base
- Taste J öffnet die Suche
- Die Post sieht aus wie ein E-Mail-Programm
- Bilder renderst du per Rechtsklick auf einen markierten Bereich
- Beim Verschieben zittert nichts mehr
- Eine Auswahl wirst du leicht wieder los

#### Minimap und Welt
- Minimap frei verschiebbar, eckig bis rund, mit Rahmen, Zoom und Randmarken
- Wegpunkte und Tode auf Wunsch auch in der Welt

#### Biome
- Grenzen und Namen, einzeln einschaltbar

#### Clan-Stats
- `/mapstats`: Ranglisten, Profile, Events und Überholt-Meldungen
- Hochgeladen wird erst nach deiner Zustimmung

#### Gemeinschaftskarte
- Lädt auch weit herausgezoomt
- „Mit Xaero synchronisieren“ lädt fehlende Gebiete hoch

#### Update
- Neue Versionen meldet die Karte im Spiel; ein Klick lädt sie, beim nächsten Start sind sie aktiv

## 0.38.4
**Fehlerbehebung**

- Die Karte hat weit draußen dieselben Farben wie nah: Wasser ist nicht mehr zu blau, Blumen sprenkeln keine Wiesen mehr, Laub und Glas passen.
- Beim ersten Öffnen zeichnet die Karte ihre Übersicht dafür einmal neu.

### Ausführlich
#### Karte
- Weit draußen dieselben Farben wie nah
- Wasser ist nicht mehr zu blau
- Blumen sprenkeln keine Wiesen mehr
- Laub und Glas passen
- Die Übersicht wird beim ersten Öffnen einmal neu gezeichnet

## 0.38.3
**Fehlerbehebung**

- Teilen geht von Anfang an etwa fünfmal so schnell: Das Tempo steht jetzt auf „Schnell“. Wer es ruhiger mag, stellt es unter Teilen zurück.

### Ausführlich
#### Teilen
- Das Tempo steht von Anfang an auf „Schnell“, etwa fünfmal so schnell wie vorher
- Unter „Teilen“ lässt es sich zurückstellen

## 0.38.2
**Fehlerbehebung**

- Die Karte zeichnet nur noch neu, wo sich wirklich etwas geändert hat, und braucht weniger Speicher.
- Neue Blöcke unter der Netherdecke und in der Höhenansicht erscheinen gleich statt erst nach Minuten.
- Kein Hänger mehr beim Betreten und Wechseln der Welt.
- Teilen: Was in deiner Nähe ist, geht zuerst hinaus. Eine abgerissene Verbindung wird schneller bemerkt.
- Sicherer beim Speichern: Kartenteile gehen beim Beenden oder bei kurzzeitig gesperrten Dateien nicht mehr verloren.

### Ausführlich
#### Leistung
- Neu gezeichnet wird nur noch, wo sich etwas geändert hat
- Weniger Speicher
- Kein Hänger mehr beim Betreten und Wechseln der Welt

#### Teilen
- Gesendet wird nur so viel, wie gleich hinausgehen kann, Nahes zuerst
- Unsichtbare Blockzustände zählen nicht als Änderung
- Eine abgerissene Verbindung wird schneller bemerkt

#### Behobene Fehler
- Neue Blöcke unter der Netherdecke und in der Höhenansicht erscheinen gleich
- Kartenteile gehen beim Beenden oder bei gesperrten Dateien nicht verloren

## 0.38.1
**Fehlerbehebung**

- Wartende Änderungen gehen beim Wechsel in eine andere Welt nicht mehr verloren.
- Ein Absturz beim Speichern kann die Zeile des Kartenservers nicht mehr löschen.
- Behoben: Die Verwaltung speichert kein falsches Gebiet mehr und überträgt keine Discord-ID auf den nächsten Spieler.
- Behoben: Schnelle Zeichenstriche, der eigene Verlauf und Aufgaben-Formulare verlieren nichts mehr.
- Stabiler bei beschädigten Dateien, hängenden Kartenkacheln, sehr großen Aufgabenbildern und beim Weltwechsel.
- Die Galerie hängt nicht mehr, wenn sich ein Bildausschnitt nicht lesen lässt.

### Ausführlich
#### Daten
- Wartende Änderungen werden je Welt gehalten und gehen beim Wechsel nicht verloren
- Ein Absturz beim Speichern kann die Zeile des Kartenservers nicht löschen
- Beschädigte Einstellungs- und Kartendateien werden verkraftet
- Die eigene Spur übersteht eine abgebrochene Zeile

#### Verwaltung, Zeichnen, Aufgaben
- Kein falsches Gebiet mehr beim Speichern
- Keine Discord-ID wird auf den nächsten Spieler übertragen
- Schnelle Zeichenstriche verlieren keinen Rest
- Das Aufgaben-Formular verliert nichts mehr

#### Stabilität
- Hängende Kartenkacheln, sehr große Aufgabenbilder und Weltwechsel ohne Kartenordner machen keine Probleme mehr
- Die Galerie versucht einen unlesbaren Ausschnitt nicht endlos neu
- Doppelte Vorschaubilder werden freigegeben

## 0.38.0
**Großes Update**

- Klick auf einen Kopf: Die Karte folgt dieser Person, bis du sie wieder ziehst.
- Köpfe und Marker sind kleiner; Namen erscheinen, wenn du mit der Maus darauf zeigst.
- Stirbst du, während du 10 Sekunden nichts bewegt hast, ruft die Mod nach 20 Sekunden die Mitglieder um Hilfe. Bewegen bricht ab.
- Rechtsklick auf die Karte: Koordinaten an ein Mitglied schicken.
- Im Nether wechselt die Karte je nach deiner Höhe zwischen Netherdecke und darunter. Deine aktuelle Ebene ist mit „(Aktuell)“ markiert.
- Die Karte öffnet sich immer bei dir.
- Neu in den Einstellungen: Sprache der Mod und „Zuletzt gesehen“ (von Haus aus aus).
- Zoomen mit zwei Fingern auf dem Touchpad.
- Behoben: Kacheln verschieben sich beim Bewegen nicht mehr, kein Raster mehr auf großen gleichen Flächen, kein doppelter Gebietsrahmen, Nether lädt nach dem Wechsel richtig, Wegpunkte speichern (Fehler stehen jetzt im Fenster).

### Ausführlich
#### Karte
- Klick auf einen Kopf: die Karte folgt der Person, bis du ziehst
- Kleinere Köpfe und Marker, Namen erscheinen unter der Maus
- Die Karte öffnet immer bei dir
- Zoomen mit zwei Fingern auf dem Touchpad
- Im Nether wechselt die Karte nach deiner Höhe zwischen Decke und darunter, die aktuelle Ebene ist mit „(Aktuell)“ markiert

#### Mitglieder
- Stirbst du, ohne 10 Sekunden etwas bewegt zu haben, ruft die Mod nach 20 Sekunden um Hilfe; Bewegen bricht ab
- Rechtsklick: Koordinaten an ein Mitglied schicken

#### Einstellungen
- Sprache der Mod wählbar
- „Zuletzt gesehen“, von Haus aus aus

#### Behobene Fehler
- Kacheln verschieben sich beim Bewegen nicht mehr
- Kein Raster auf großen gleichen Flächen
- Kein doppelter Gebietsrahmen
- Nether lädt nach dem Wechsel richtig
- Wegpunkte speichern, Fehler stehen im Fenster

## 0.37.0
**Großes Update**

- Zeichnungen sehen die anderen schon, während du noch ziehst.
- Aufgaben: Bilder direkt im Spiel ansehen.
- Aufgaben: Titel, Beschreibung und Material im Spiel bearbeiten.
- Die angepinnte Aufgabenliste schiebst du mit der Maus an ihren Platz.

### Ausführlich
#### Zeichnen
- Andere sehen Zeichnungen schon beim Ziehen

#### Aufgaben
- Bilder direkt im Spiel ansehen
- Titel, Beschreibung und Material im Spiel bearbeiten
- Die angepinnte Liste schiebst du mit der Maus an ihren Platz

#### Leistung
- Bei geschlossener Karte gilt wieder die alte Grenze für Kartenbilder

## 0.36.0
**Großes Update**

- Die Karte bleibt beim Herauszoomen scharf. Grob wird sie erst, wenn sehr viel Land ins Bild passt.
- Suche: Kopf neben dem Namen, Clan-Tag in seiner Farbe, und auch Spieler außerhalb der Karte, sobald der Kartenserver das anbietet.
- „Teilen“ ist aufgeräumt: Geteilte Bereiche und Erklärungen klappen erst auf Klick auf.
- Die gelben Meldungen beim Betreten eines Servers sind weg. Ob geteilt wird, zeigt der Punkt am Teilen-Knopf.
- Knöpfe zeigen ihre neue Beschriftung sofort, und jeder Knopf klickt.
- Der Name eines geteilten Gebiets bleibt im Bild, auch wenn nur eine seiner Kanten zu sehen ist.

### Ausführlich
#### Karte
- Beim Herauszoomen bleibt sie scharf; die Auflösung richtet sich nach den Bildschirmpunkten je Block
- Der Name eines geteilten Gebiets bleibt im Bild, auch wenn nur eine Kante zu sehen ist

#### Suche
- Kopf neben dem Namen, Clan-Tag in seiner Farbe
- Auch Spieler außerhalb der Karte, sobald der Kartenserver das anbietet

#### Bedienung
- „Teilen“ ist aufgeräumt, Bereiche und Erklärungen klappen erst auf Klick auf
- Die gelben Meldungen beim Betreten sind weg; der Punkt am Teilen-Knopf zeigt, ob geteilt wird
- Knöpfe zeigen ihre neue Beschriftung sofort
- Jeder Knopf klickt

## 0.35.0
**Fehlerbehebung**

- Die Karte lädt spürbar schneller: Was du schon einmal gesehen hast, ist sofort da, auch nach einem Neustart oder wenn dort inzwischen gebaut wurde. Es wird gleich danach aufgefrischt.
- Die Umgebung wird schon beim Spielen vorbereitet, dadurch ist die Karte beim Öffnen meist gleich scharf.
- Beim ersten Ansehen wird mit mehr Kernen und weniger Aufwand gerechnet.

### Ausführlich
#### Ladezeiten
- Schon Gesehenes ist sofort da, auch nach einem Neustart oder nach Bauarbeiten, und wird danach aufgefrischt
- Die Umgebung wird beim Spielen vorbereitet
- Mehr Rechenkerne und weniger Aufwand je Kachel
- Wichtige Stücke werden zuerst gerechnet

## 0.34.1
**Fehlerbehebung**

- Die Karte ruckelt nicht mehr, wenn auf dem Kartenserver viele Wegpunkte, Zeichnungen, Aufgaben oder Todespunkte liegen.
- Die angehefteten Aufgaben und die Inventarliste kosten beim Spielen kaum noch Rechenzeit.
- Beim Betreten einer Welt wartet das Spiel nicht mehr darauf, dass deine Spur gelesen ist.

### Ausführlich
#### Leistung
- Viele Wegpunkte, Zeichnungen, Aufgaben oder Todespunkte lassen die Karte nicht mehr ruckeln (vorher 35 ms je Kartenbild, jetzt 3 bis 4 ms)
- Zeichnungen außerhalb des Bildes werden übersprungen
- Angeheftete Aufgaben und Inventarliste kosten kaum noch Rechenzeit
- Beim Betreten einer Welt wird die Spur nebenher geladen

## 0.34.0
**Fehlerbehebung**

- Karten nur für Angemeldete: Als Mitglied siehst du im Spiel jetzt auch die gespeicherte Gemeinschaftskarte, nicht nur, was gerade live kommt.

### Ausführlich
#### Gemeinschaftskarte
- Mitglieder sehen auf geschlossenen Karten auch die gespeicherte Karte, nicht nur, was live kommt

## 0.33.0
**Großes Update**

- Verlauf: neuer Reiter in der Karte, auch mit `/map history`. „Dieser PC“ zeigt deine Spur (Wege, Blöcke, Kisten, Tode) auf der Karte; du kannst sie abschalten, als CSV speichern und löschen. Sie bleibt auf deinem PC.
- „Kartenserver“ zeigt, was beim Teilen aufgezeichnet wurde. Du siehst deinen Verlauf, das Team alle; jede Einsicht in fremde Verläufe wird vermerkt. Löschen kann nur das Team.
- Neu im Verlauf: was du aus Kisten, Fässern oder Öfen nimmst oder hineinlegst. Solche Einträge sind als unsicher gekennzeichnet.

### Ausführlich
#### Verlauf
- Neuer Reiter in der Karte, auch mit `/map history`
- „Dieser PC“ zeigt Wege, Blöcke, Kisten und Tode auf der Karte
- Aufzeichnen abschaltbar, als CSV speicherbar, löschbar; bleibt auf deinem PC
- „Kartenserver“ zeigt, was beim Teilen aufgezeichnet wurde
- Du siehst deinen Verlauf, das Team alle; jede Einsicht in fremde Verläufe wird vermerkt
- Löschen kann nur das Team
- Neu erfasst: was du aus Kisten, Fässern oder Öfen nimmst oder hineinlegst, als unsicher gekennzeichnet

## 0.32.0
**Großes Update**

- Aufgaben: Reiter mit offen, übernommen und erledigt, Marker auf der Karte, „Ich mach das“ und Abhaken. Helfer und Team legen sie per Rechtsklick auf die Karte an, das Team löscht. `/map tasks` öffnet den Reiter.
- Aufgabenliste links neben dem Inventar (in den Einstellungen einschalten) und angepinnt im Spiel: links, rechts oder frei.
- Events: `/map event start <Name>` und `/map event stop` (Team). Während eines Events steht die Liste von selbst am Inventar, und Tode erscheinen mit Koordinaten im Chat.
- Todespunkte auf der Karte für Mitglieder; deinen eigenen löschst du per Rechtsklick.

### Ausführlich
#### Aufgaben
- Reiter mit offen, übernommen und erledigt, auch mit `/map tasks`
- Marker auf der Karte, „Ich mach das“ und Abhaken
- Helfer und Team legen Aufgaben per Rechtsklick an, das Team löscht
- Liste links neben dem Inventar und angepinnt im Spiel (links, rechts oder frei)

#### Events und Tode
- `/map event start <Name>` und `/map event stop` (Team)
- Während eines Events steht die Liste am Inventar, Tode erscheinen mit Koordinaten im Chat
- Todespunkte auf der Karte für Mitglieder; deinen eigenen löschst du per Rechtsklick

## 0.31.0
**Großes Update**

- Postfach für Mitglieder: Nachrichten lesen und schreiben in der Karte, `/map mail` öffnet es. Beim Verbinden meldet der Chat neue Nachrichten. Absender lassen sich stummschalten. Nachrichten sind nicht privat: Das Team der Karte kann sie sehen, und nach 2 Tagen ungelesen gehen sie auf Discord weiter.
- Zeichnen auf der Karte: Stift, Linie, Rechteck in Farben, für alle Mitglieder sichtbar. Eigene Striche löschst du mit dem Radierer, das Team alle. Ausblenden geht auch.
- Tag und Nacht: kleines Symbol unten rechts mit der Uhrzeit (abschaltbar in den Einstellungen).
- Team: Neue Tickets aus Discord erscheinen im Chat, auch beim nächsten Verbinden.

### Ausführlich
#### Postfach
- Nachrichten lesen und schreiben in der Karte, auch mit `/map mail`
- Beim Verbinden meldet der Chat neue Nachrichten
- Absender lassen sich stummschalten
- Nachrichten sind nicht privat: Das Team kann sie sehen, ungelesene gehen nach 2 Tagen auf Discord weiter

#### Zeichnen
- Stift, Linie und Rechteck in Farben, für alle Mitglieder sichtbar
- Eigene Striche löschst du mit dem Radierer, das Team alle
- Zeichnungen lassen sich ausblenden

#### Sonstiges
- Tag-und-Nacht-Symbol mit Uhrzeit unten rechts, abschaltbar
- Team: neue Discord-Tickets erscheinen im Chat

## 0.30.0
**Großes Update**

- Fehlerbericht neu: `/map report` oder „Fehler melden“ zeigt erst alles, was gesendet wird, mit Feld für eine Notiz. Dabei sind jetzt Modliste und Log. Chatzeilen, Schlüssel, IP-Adressen und Benutzerordner werden vorher entfernt.
- Xaero-Freunde: Schickt ein Server geteilte Freunde an Xaero, erscheinen sie auch auf unserer Karte (abschaltbar in den Einstellungen). Ihre Standorte bleiben auf deinem Rechner.

### Ausführlich
#### Fehlerbericht
- `/map report` oder „Fehler melden“ zeigt vorher alles, was gesendet wird, mit Feld für eine Notiz
- Modliste und Spielprotokoll sind dabei
- Chatzeilen, Schlüssel, IP-Adressen und Benutzerordner werden vorher entfernt

#### Xaero-Freunde
- Geteilte Freunde aus Xaero erscheinen auch auf der Karte, abschaltbar
- Ihre Standorte bleiben auf deinem Rechner

## 0.29.0
**Großes Update**

- Wegpunkte der Karte (mit Teilen an): Reiter „Wegpunkte“ und Marker auf der Karte. Rechtsklick auf einen Marker: in Xaero übernehmen oder Koordinaten kopieren.
- `/map waypoints <Set>` holt ein Set in Xaeros Minimap, `/map coords` zeigt die Stellen zum Kopieren. Deine eigenen Xaero-Wegpunkte werden nie überschrieben, und was du löschst, bleibt gelöscht.
- Team: auf der Karte „Wegpunkt hier“, Punkte bearbeiten, verschieben, Nether entkoppeln, löschen.
- Suche nach Spielern und Wegpunkten, `/map player <Name>` mit Profil-Link.
- Team: Verwaltung in der Karte (`/map admin`) und `/map team member|helper add|remove <Spieler>`. Rechteck aufziehen: Sperrzone, öffentliches Gebiet oder Löschzone anlegen.
- Behoben: `/map team unhide` hob die falsche Zone auf.
- Behoben: Im Mini-Modus wurde im Hintergrund weiter mit dem Kartenserver abgeglichen.
- Der eigene Verlauf wird nur noch alle zwei Minuten gesendet.

### Ausführlich
#### Wegpunkte
- Reiter „Wegpunkte“ und Marker auf der Karte (mit Teilen an)
- Rechtsklick auf einen Marker: in Xaero übernehmen oder Koordinaten kopieren
- `/map waypoints <Set>` holt ein Set in Xaeros Minimap, `/map coords` zeigt die Stellen zum Kopieren
- Eigene Xaero-Wegpunkte werden nie überschrieben, Gelöschtes bleibt gelöscht
- Team: Punkte anlegen, bearbeiten, verschieben, Nether entkoppeln, löschen

#### Suche und Verwaltung
- Suche nach Spielern und Wegpunkten
- `/map player <Name>` mit Profil-Link
- Verwaltung in der Karte (`/map admin`), `/map team member|helper add|remove`
- Rechteck aufziehen: Sperrzone, öffentliches Gebiet oder Löschzone anlegen

#### Behobene Fehler
- `/map team unhide` hebt die richtige Zone auf
- Im Mini-Modus gleicht die Karte nichts mehr im Hintergrund ab
- Der Verlauf wird nur noch alle zwei Minuten gesendet

## 0.28.0
**Großes Update**

- Rechtsklick auf die Karte (ohne Ziehen) öffnet ein kleines Menü: Koordinaten kopieren.
- Mini-Modus für schwache Rechner (`/map mini` oder im Reiter „Teilen“): keine eigene Karte, keine Gemeinschaftskarte, keine Beleuchtung. Standort und Meldungen laufen weiter. Alte Lücken werden nicht nachgeholt.
- Beim Spielstart verbinden (`/map autojoin` oder in den Einstellungen): einmal nach dem Start, abbrechbar, nie nach Trennung oder Kick. Von Haus aus aus.
- Knopf im Mod Menu: Teilen, Einstellungen und Hilfe auch ohne Welt.
- Die Symbole der Karte sitzen oben rechts: Teilen, Bild, Einstellungen.

### Ausführlich
#### Bedienung
- Rechtsklick auf die Karte öffnet ein Menü zum Kopieren der Koordinaten
- Die Symbole Teilen, Bild und Einstellungen sitzen oben rechts
- Knopf im Mod Menu: Teilen, Einstellungen und Hilfe auch ohne Welt

#### Neue Optionen
- Mini-Modus für schwache Rechner (`/map mini`): keine eigene Karte, keine Gemeinschaftskarte, keine Beleuchtung; Standort und Meldungen laufen weiter, Lücken werden nicht nachgeholt
- Beim Spielstart verbinden (`/map autojoin`): einmal, abbrechbar, nie nach Trennung oder Kick, von Haus aus aus

## 0.27.0
**Großes Update**

- Deine Erkundung wird jetzt immer geteilt, wenn die Karte das anbietet: außerhalb der öffentlichen Gebiete sehen sie nur Mitglieder. Die Karte im Spiel zeigt beides.
- Aus Sperrzonen der Karte wird nichts mehr angesehen oder gesendet.
- Die Karte merkt sich deinen Verlauf (eigene Blöcke, grobe Bewegung), Todespunkte und die Uhrzeit der Welt. Beim Verbinden sagt die Mod das im Chat.
- Behoben: Fest eingebaute Kartenteile fehlten im Spiel auf manchen Karten.

### Ausführlich
#### Teilen
- Erkundung wird geteilt, wenn die Karte das anbietet; außerhalb der öffentlichen Gebiete sehen sie nur Mitglieder
- Aus Sperrzonen wird nichts angesehen oder gesendet

#### Datenschutz
- Die Karte merkt sich eigene Blöcke, grobe Bewegung, Todespunkte und die Weltzeit; die Mod sagt das beim Verbinden im Chat

#### Behobene Fehler
- Fest eingebaute Kartenteile fehlten im Spiel auf manchen Karten

## 0.26.0
**Großes Update**

- Andere Spieler bewegen sich auf der Karte flüssig; wer in Sichtweite ist, steht genau dort, wo du ihn siehst.
- Neuer Befehl /map changelog: zeigt, was die letzte größere Fassung gebracht hat.

### Ausführlich
#### Spieler
- Andere bewegen sich auf der Karte flüssig
- Wer in Sichtweite ist, steht genau dort, wo du ihn siehst
- Gemeldet wird im Takt des Servers

#### Befehle
- Neu: `/map changelog` zeigt die letzte größere Version

## 0.25.0
**Großes Update**

- Neue Beleuchtung: Höhenstufen, Gruben und Baumkronen sind auf der Karte plastisch zu erkennen, mit weichen Schatten.
- Von Haus aus an; in den Einstellungen der Karte unter „Beleuchtung“ abschaltbar.

### Ausführlich
#### Beleuchtung
- Höhenstufen, Gruben und Baumkronen sind plastisch zu erkennen
- Weiche Schatten
- Gilt in Übersicht, Detailansicht und Bildexport
- Von Haus aus an, unter „Beleuchtung“ abschaltbar

## 0.24.0
**Fehlerbehebung**

- Die Karte ist beim Öffnen schneller da: fertige Kartenbilder werden auf der Festplatte gemerkt.
- Die Übersichtsbilder der Gemeinschaftskarte erscheinen jetzt wirklich, noch während die Kacheln geladen werden.
- Weniger Ruckeln beim Verschieben: die Karte braucht deutlich weniger Speicher und Zeichenaufrufe.
- Die Gemeinschaftskarte und deine Aufnahme speichern Kacheln viel schneller.

### Ausführlich
#### Ladezeiten
- Fertige Kartenbilder werden auf der Festplatte gemerkt
- Gelesene Kacheln teilen sich die Rechenfäden
- Weit herausgezoomt gibt es weniger und größere Stücke
- Kacheln speichern deutlich schneller

#### Behobene Fehler
- Die Übersichtsbilder der Gemeinschaftskarte erscheinen jetzt wirklich
- Weniger Ruckeln beim Verschieben, weniger Speicher und Zeichenaufrufe

## 0.23.0
**Fehlerbehebung**

- Kein Absturz mehr, wenn sich ein Chunk nicht lesen lässt (etwa durch eine kaputte Blockfarbe einer anderen Mod).
- Der Speicher wächst bei geschlossener Karte nicht mehr ohne Ende.
- Kein Stocken mehr, während Kartenkacheln gespeichert werden.
- Spieler am Kartenrand verdecken sich nicht mehr und stehen auch neben dem Seitenfeld richtig.
- Nach einem Weltwechsel öffnet die Karte bei dir.
- Die Messwerte „je Minute“ zählen jetzt wirklich eine Minute.

### Ausführlich
#### Behobene Fehler
- Kein Absturz, wenn sich ein Chunk nicht lesen lässt
- Kachelspeichern lässt das Spiel nicht mehr stocken (vorher bis 571 ms)
- Der Speicher wächst bei geschlossener Karte nicht ohne Ende
- Abgebrochene Kartenstücke werden neu berechnet statt alt zu bleiben
- Wartende Chunks zählen beim Aufzeichnen mit
- Spieler am Kartenrand verdecken sich nicht und stehen neben dem Seitenfeld richtig
- Nach einem Weltwechsel öffnet die Karte bei dir
- Die Ebenenliste liest nicht mehr in jedem Bild von der Festplatte
- Die Messwerte „je Minute“ zählen wirklich eine Minute

## 0.22.0
**Großes Update**

- Spieler am Kartenrand zeigen die Richtung, mit Entfernung
- Der Zielhinweis schaut nicht mehr durch Blöcke

### Ausführlich
#### Karte
- Randköpfe am Kartenrand zeigen, in welcher Richtung Spieler sind
- Die sichtbaren Spieleranzeigen bleiben unverändert
#### Ziele
- Schlanke Anzeige mit Richtung und Entfernung
- Rote Wände werden von Blöcken verdeckt
- Bei freier Sicht bleibt die Anzeige groß, verdeckt ist sie nur ein kleiner Hinweis

## 0.21.0
**Großes Update**

- Scannen und sichtbare Kartenstücke sind deutlich schneller

### Ausführlich
#### Leistung
- Dateizugriffe und lange Lesevorgänge werden aufgeteilt oder in den Hintergrund verlegt
- Sichtbare Kartenstücke werden zuerst berechnet
- Aufträge für nicht mehr Sichtbares werden gestrichen

## 0.20.0
**Großes Update**

- Neuer Schalter „Messwerte“ zeigt, wie schnell die Karte arbeitet

### Ausführlich
#### Messwerte
- Anzeige oben links, im Seitenfeld einschaltbar
- Zeigt Scan-Zeiten, Zeit bis ein Kartenstück steht, Grafikspeicher, Abgleich und Verbindungsdauer
- Sonst hat sich nichts Sichtbares geändert

## 0.19.1
**Fehlerbehebung**

- Die Statuszeile im Verbinden-Fenster liegt nicht mehr auf dem Verbinden-Knopf

### Ausführlich
#### Verbinden
- Die Statusmeldung steht unter dem Verbindungsangebot

## 0.19.0
**Großes Update**

- Der Verbindungsvorschlag steht auch bei `/map connect` und bleibt im Verbinden-Fenster

### Ausführlich
#### Verbinden
- `/map connect` sucht erneut und zeigt das Angebot im Fenster
- Findet die Suche nichts, steht der Grund im Fenster und im Fehlerbericht
- Die Welt des Besitzers trägt sich beim Verbinden selbst zum automatischen Beitritt ein
- `discover off` bleibt als dauerhafte Ausnahme
#### Verwaltung
- Team-Rechte gelten ohne erneutes Beitreten; die Verbindung baut sich kurz neu auf
#### Behobene Fehler
- Befehlsvorschläge hinter `/map team` und anderen funktionieren wieder

## 0.18.0
**Großes Update**

- Mitglieder bekommen die Verbindung auf passenden Servern vorgeschlagen
- Wer nichts tut, wird als abwesend angezeigt

### Ausführlich
#### Verbinden
- Die Mod findet passende Gemeinschaftskarten ohne fest eingebaute Adresse
- Die persönliche Verbindungszeile wird erst nach Klick und mit Mojang-Nachweis geholt
#### Abwesenheit
- Nach drei Minuten ohne Eingabe oder Kopfbewegung giltst du als abwesend
- Die Kopfumrandung ist dann gelb statt grün, im Spiel und auf der Webseite
#### Sonstiges
- Die Mod bleibt rein beobachtend
- `/map report` nutzt die neue Adresse des Kartenservers

## 0.17.0
**Großes Update**

- Die Karte bleibt auch geschlossen aktuell
- Zoomen und Zeichnen ohne Ruckler

### Ausführlich
#### Gemeinschaftskarte
- Die Verbindung bleibt auch bei geschlossener Karte offen, Änderungen kommen live an
- Die Umgebung wird vorbereitet und ist beim Öffnen schon da
#### Leistung
- Kartenbilder entstehen im Hintergrund auf mehreren Fäden
- Weit herausgezoomt werden sie direkt in kleiner Auflösung erzeugt
- Beim Zoomen wechselt die Anzeige weicher zwischen den Auflösungen
- Die Übertragung an die Grafikkarte läuft in einem Zug
#### Unterstützte Versionen
- Gepflegt wird jetzt nur noch die jeweils neueste Minecraft-Version

## 0.16.0
**Fehlerbehebung**

- Der Standort wurde seit 0.13.0 versehentlich nicht gezeigt; das ist behoben

### Ausführlich
#### Standort
- Der öffentliche Standort ist wieder wie vorgesehen aktiv
- Die Mod warnt einmal deutlich davor
- Beim Verbinden steht da, wenn der Standort aus ist
- `/map position off` wird dauerhaft gemerkt
#### Bereiche
- Bereiche des Servers lassen sich auf der Karte zeigen; gibt es keine, steht das da
#### Oberfläche
- Enthält vollständig die neue Oberfläche und die neuen Befehle aus 0.15.0

## 0.15.0
**Großes Update**

- Kartenmenü in Minecraft-Optik, die Karte füllt den ganzen Bildschirm
- Weniger und klarere Befehle

### Ausführlich
#### Oberfläche
- Die Ebenenauswahl ist ein dunkles Aufklappmenü oben links
- Alles andere steckt hinter Knöpfen oben rechts
- Eigene Bereiche liegen unter „Bild“, die Live-Bereiche des Servers hinter dem Teilen-Symbol
- Nah herangezoomt zeigt die Karte die echten Blocktexturen
#### Befehle
- Nur noch das kleingeschriebene `/map`
- `/map on` und `/map off` schalten die ganze Mod
- `/map team` erscheint nur für Besitzer und Team der verbundenen Karte
- `/map lobby` nur mit Admin-Schlüssel

## 0.14.0
**Großes Update**

- Die Gemeinschaftskarte lässt sich im Spiel verwalten (`/map team`)

### Ausführlich
#### Verwaltung
- Besitzer ernennen Team-Mitglieder und erzeugen neue Mitgliederschlüssel
- Das Team sperrt und entsperrt Spieler
- Das Team nimmt Beiträge eines Spielers zurück
- Gebiete aus- und wieder einblenden
- Lobby und Welten festlegen
- `/map team` zeigt Besitzer, Team, Spieler, Sperren und Gebiete

## 0.13.1
**Fehlerbehebung**

- Minecraft 26.4.1 ist jetzt die Hauptversion

### Ausführlich
#### Unterstützte Versionen
- Hauptversion 26.4.1 statt 26.4
- 26.3 wird weiter unterstützt

## 0.13.0
**Großes Update**

- Kurzer Verbindungshinweis, neue Kartenbefehle und private Fehlerberichte

### Ausführlich
#### Verbinden
- Ein kurzer Hinweis sagt, ob die Karte verbunden ist
- In der CastCrafter-Lobby wird nichts geteilt
- `/map lobby set` setzt mit Admin-Schlüssel die aktuelle Welt als Lobby
#### Fehlerberichte
- Neuer Knopf „Fehler melden“; der Bericht geht privat an den Entwickler

## 0.12.1
**Fehlerbehebung**

- Live-Änderungen laufen beim Kartenwechsel ohne neues Beitreten

### Ausführlich
#### Geteilte Karten
- Jede Karte und Welt hat eigene Ebenen
- Gesendet wird nach der Welt, in der du bist, nicht nach der Anzeige
- Kartenwahl als Aufklappmenü im Seitenfeld
- Spielerköpfe erscheinen auch in Event-Welten
- Welten mit eigenem Namensvorsatz werden dem Kartenserver gemeldet
#### Meldungen
- Keine falsche Schlüssel-Meldung für fremde Karten
- Kurze oder längere Verbindungsausfälle lösen keinen Alarm mehr aus

## 0.12.0
**Großes Update**

- Das Tempo des Abgleichs ist einstellbar

### Ausführlich
#### Abgleich
- Stufen Ausgewogen, Schnell und Maximal im Seitenfeld
- Bis zu 8000 Spalten je Sekunde statt etwa 600
- Live-Änderungen haben weiter Vorrang
#### Bedienung
- Schließen-Knopf unten im Seitenfeld
#### Behobene Fehler
- Nach einem Weltwechsel werden die Daten sauber neu begonnen

## 0.11.5
**Großes Update**

- Die Karte im Spiel sieht aus wie die Webseite

### Ausführlich
#### Geteilte Karte
- Unter den Kacheln liegt das Übersichtsbild der Webseite; beim Hineinzoomen steht sofort ein Bild statt Grau
- Das Übersichtsbild zählt nicht zum Tageslimit
- Blöcke mit Texturen erscheinen früher und schärfer
#### Behobene Fehler
- Esc schließt die Karte wieder, auch mit älterer Fabric API

## 0.11.4
**Großes Update**

- Das Karten-Menü ist in „Bild“ und „Live-Bereiche“ geteilt

### Ausführlich
#### Menü
- „Bild“: eigenes Bild, eigene Bereiche, Ansicht
- „Live-Bereiche“: Verbinden, Kartenwahl, Standort und die Schalter „Live-Karte im Spiel“ und „Meine Karte“
- Alle Schalter haben kurze Erklärungen
- Unklare Namen sind umbenannt

## 0.11.3
**Großes Update**

- Mehrere Karten auf einem Kartenserver, die passende wird von selbst gewählt

### Ausführlich
#### Karten
- Die Mod erkennt, zu welcher Karte die Welt gehört, etwa bei Event-Karten
- Beim Betreten einer anderen Welt wechselt sie um
- Ein Befehl lädt alle Karten komplett neu
- Die aktive Karte steht im Teilen-Menü, bei mehreren mit Auswahl

## 0.11.2
**Fehlerbehebung**

- Acht Fehler behoben

### Ausführlich
#### Behobene Fehler
- Keine Anfragen-Flut mehr bei Serverfehlern
- „Zuletzt gesehen“ funktioniert auch mit der Gemeinschaftskarte
- Weniger Ruckler im Menü
- Meldung, wenn keine weiteren Bereiche möglich sind
- Schatten in der herangezoomten Karte korrigiert
- Seltener Datenverlust beim Speichern

## 0.11.1
**Fehlerbehebung**

- Der Linksklick in der Karte geht wieder

### Ausführlich
#### Bedienung
- Menü anklicken, mit links verschieben und mit rechts auswählen funktionieren wieder

## 0.11.0
**Großes Update**

- Nether-Ebenen und Höhenschichten

### Ausführlich
#### Ebenen
- Im Nether zwischen Decke und darunter umschalten
- In der Oberwelt Höhenschichten, nur in der eigenen Karte
#### Bedienung
- Zoom wie auf der Webseite
- Kleineres Menü
- Klicks im Menü sind abgesichert

## 0.10.0
**Großes Update**

- Aufgeräumte Karte mit Menü links
- Spieler mit ihrem Kopf

### Ausführlich
#### Oberfläche
- Menü links mit allen Einstellungen
- Spieler erscheinen mit ihrem Kopf
- Die gemeinsame Karte lädt schneller
#### Befehle
- Befehle sind sortiert und in der Hilfe nach Themen erklärt
- `/map off` und `/map on` schalten die ganze Mod
- Eine ausgeschaltete Mod zeichnet, zeigt und sendet nichts

## 0.9.0
**Großes Update**

- Karte und Gemeinschaftskarte sind jetzt eine Mod

### Ausführlich
#### Zusammengelegt
- Die bisher getrennte Mod zum Teilen ist in diese Mod aufgegangen; die alte vorher aus dem Mods-Ordner nehmen
- Alles über den einen Befehl `/map`
- Alte Einstellungen werden übernommen
- Der bisherige Weg, Kacheln über ein zusätzliches Programm auf die Webseite zu laden, entfällt
#### Gemeinschaftskarte
- Verbinden mit `/map connect` und der Zeile des Kartenservers
- Änderungen in den Gebieten der Karte gehen sofort auf die Karte, mit deinem Minecraft-Namen und deiner UUID
- Außerhalb der Gebiete, in anderen Welten und auf anderen Servern wird nichts gesendet
- Die gemeinsame Karte im Spiel, mit Mitspielern
- Dein Standort ist auf der Karte zu sehen; beim ersten Mal kommt ein deutlicher Hinweis, abschaltbar mit `/map position off`
#### Karte
- Die eigene Karte im Spiel läuft nur, wenn du zustimmst
- Deutlichere Anzeige von Lücken, auch per Befehl
- Netz-Anzeige mit `/map network`

## 0.8.10
**Großes Update**

- Bereiche können einen Querschnitt zwischen zwei Höhen zeigen

### Ausführlich
#### Bereiche
- `/map height` stellt für einen Bereich eine untere und obere Höhe ein, etwa für eine Basis in einer Höhle
- Gilt nur, wo der Server es erlaubt
- Der Nether bleibt immer die Ansicht von oben

## 0.8.9
**Fehlerbehebung**

- Einzelne geänderte Blöcke werden nach wenigen Sekunden weitergegeben

### Ausführlich
#### Live-Update
- Die Mod merkt sich jeden geänderten Block einzeln
- Live-Änderungen blockieren kein Bild mehr

## 0.8.8
**Fehlerbehebung**

- Der Xaero-Import wird nur noch auf Knopfdruck vorbereitet

### Ausführlich
#### Xaero-Import
- Keine Vorbereitung mehr ohne deinen Klick
#### Download
- Alle Versionen stehen zur Auswahl

## 0.8.7
**Fehlerbehebung**

- Dieselbe Version auch für Minecraft 26.3

### Ausführlich
#### Unterstützte Versionen
- Gleiche Funktionen für Minecraft 26.3

## 0.8.6
**Großes Update**

- Die Lobby bekommt eine eigene Karte

### Ausführlich
#### Welten
- Mehrere Welten hinter derselben Serveradresse werden am Blockvergleich erkannt und getrennt gespeichert
- Nebenwelten kommen nicht auf die Webseite
- `/map world main` und `/map world own` überstimmen die Erkennung

## 0.8.5
**Fehlerbehebung**

- Sechs Fehler behoben

### Ausführlich
#### Bereiche
- Bereiche gehören zu ihrer Welt: Ein gleicher Name auf einem anderen Server überschreibt nichts mehr
#### Webseite
- Wartende Chunks bleiben gespeichert, bis das Paket für die Webseite fertig ist
- Der Upload-Status verschwindet nicht mehr hinter dem Xaero-Knopf
#### Behobene Fehler
- Die Nether-Höhe gilt erst beim Verlassen der Einstellungen
- Block-Nummern verschieben sich nach einem Schreibfehler nicht mehr
- Der Xaero-Import endet beim Verlassen der Welt
- Der Fehlerverlauf verliert keine Einträge mehr
- Eine Kachel mit kurzem Lesefehler gilt nicht als leer

## 0.8.4
**Fehlerbehebung**

- Fehlermeldungen erscheinen nur kurz, mit Verlauf in den Einstellungen

### Ausführlich
#### Bedienung
- Neuer Fehlerverlauf in den Einstellungen
- Die gewählte Taste gilt in allen Profilen

## 0.8.3
**Fehlerbehebung**

- Die Webseite bekommt nur Chunks mit anderen Blöcken oder Höhen

### Ausführlich
#### Webseite
- Reine Farbabweichungen lösen keine Übertragung mehr aus

## 0.8.2
**Fehlerbehebung**

- Der Nether zeigt auf der Webseite immer das Dach

### Ausführlich
#### Webseite
- Nether immer als Ansicht auf die Decke

## 0.8.1
**Fehlerbehebung**

- Die Xaero-Karte ist wählbar

### Ausführlich
#### Xaero-Import
- Auswahl der Xaero-Karte oder „Automatisch“
- Meldung, sobald der Import bereit ist

## 0.8.0
**Großes Update**

- Xaeros Weltkarte importieren

### Ausführlich
#### Xaero-Import
- Übernimmt Xaeros Weltkarte, mit Fortschritt je Region
#### Webseite
- Übertragen werden Blockdaten statt Bilder

## 0.7.2
**Fehlerbehebung**

- Rote Wände sind über weite Strecken zu sehen

### Ausführlich
#### Ziele
- Die roten Wände um ein Ziel sieht man auch aus großer Entfernung
#### Upload
- Anzeige in Megabyte; ein unterbrochener Upload wird fortgesetzt

## 0.7.1
**Fehlerbehebung**

- Upload aus allen Profilen mit Prozentanzeige

### Ausführlich
#### Upload
- Funktioniert aus allen Spielprofilen
- Zeigt den Fortschritt in Prozent
- Gebiete werden übernommen
- Anleitung für die Webseite

## 0.7.0
**Großes Update**

- Galerie, Bereiche für die Webseite und Live-Update

### Ausführlich
#### Galerie
- Vorschauen aller Bilder, mit Vollbild (F) und Infos (I)
- Infos zu Größe, Koordinaten, Auflösung und Datum
- Warnung bei riesigen Bildern
#### Bereiche
- Bereiche anlegen, ansehen und für die Webseite ankreuzen
- Ziel wählen: Anzeige, wie viel aufgedeckt ist, und wo die nächste Lücke liegt
#### Webseite
- Live-Update rendert geänderte Stellen der Bereiche von selbst
- Anzeige zum Stand des Uploads
#### Karte
- Alters-Ansicht
- „Zuletzt gesehen“
- Anzeige beim Spielen, abschaltbar
- Restzeit beim Rendern

## 0.6.0
**Großes Update**

- Unterstützt Minecraft 26.4

### Ausführlich
#### Unterstützte Versionen
- Minecraft 26.4
- Auf der Webseite zählt nur die CastCrafter-Welt

## 0.5.0
**Großes Update**

- Geänderte Stellen gehen auf die Testkarte der Webseite

### Ausführlich
#### Webseite
- Bereiche für die Webseite aus einer Auswahl
- Neu gerendert werden nur Chunks, die anders aussehen als beim letzten Mal
- Ein zusätzliches Programm lädt die Kacheln hoch
#### Behobene Fehler
- Farben in den Chunk-Kacheln korrigiert
- Keine quadratischen Farbflecken bei Gras, Laub und Wasser an noch nicht geladenen Rändern

## 0.4.0
**Großes Update**

- 128 Bildpunkte je Block und Nether-Ebenen

### Ausführlich
#### Bilder
- 128 Bildpunkte je Block sind Standard
- Pflanzen werden von oben dargestellt
- Bilder lassen sich benennen
- Vorlagen für Ausschnitte speichern
#### Nether
- Ansicht auch unter der Decke

## 0.3.1
**Fehlerbehebung**

- Neue Versionsnummer für Modrinth

### Ausführlich
#### Version
- Inhaltlich gleich wie 0.3.0; die Nummer war bei Modrinth schon vergeben

## 0.3.0
**Großes Update**

- Die Mod heißt High Resolution Map Picture, der Befehl ist `/map`

### Ausführlich
#### Name und Befehl
- Neuer Name „High Resolution Map Picture“
- Befehl `/map`
- Deutsch und Englisch
#### Bilder
- Ausschnitt mit der rechten Maustaste aufziehen oder den sichtbaren Bereich rendern
- Auflösung von 1 bis 128 Bildpunkten je Block
- Schattenstärke und Schattenlänge einstellbar
- Fortschritt, Abbrechen und Ordner öffnen
- Verständliche Meldung, wenn das Bild zu groß ist oder Arbeitsspeicher fehlt

## 0.2.0
**Großes Update**

- Die Karte wird schonender erfasst

### Ausführlich
#### Erfassen
- Neue Chunks kommen zuerst, bei Stau mit mehr Zeit
- Geladene Chunks bis 32 Chunks Umkreis werden laufend auf Änderungen geprüft
- Unveränderte Chunks kosten fast nichts
- Spätestens alle drei Minuten wird ein Chunk ganz neu gelesen

## 0.1.0
**Großes Update**

- Erste Version der Karten-Mod

### Ausführlich
#### Karte
- Karte im Spiel öffnen
- Die erkundete Welt wird aufgezeichnet
- Bilder der Karte als PNG
- Einstellungen
