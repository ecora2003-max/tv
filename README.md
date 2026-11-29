# Apple Music auf dem Philips 55OLED708/12

Dieses Projekt passt Apple Music 7.0.0 (Android, Build 1614, Paket `com.apple.android.music`) für den Philips 55OLED708/12 mit Google TV an. Ziel sind Dolby Atmos, Querformat und Bedienung ausschließlich mit der Fernbedienung. Die APK wird lokal aus dem Originalpaket gebaut. Das öffentliche Repository enthält die eigenen Änderungen und die Übergabe, keine Apple-APK, Kontodaten oder Signaturschlüssel.

## Veröffentlichungsablauf: interne TV-Builds

- Jeden neuen TV-Build als **separate APK-Datei** im Google-Drive-Ordner **Apple Music** speichern, mit dem Namen **Apple Music TV.N.apk** (z. B. `Apple Music TV.4.apk`). Vorhandene APK-Dateien niemals ersetzen oder löschen; alle veröffentlichten Builds bleiben erhalten. Keine Datums- oder Gerätebezeichnung im Dateinamen. Die bis TV.3 verwendete Datei `Apple Music.apk` bleibt unverändert erhalten.
- Die installierte App trägt weiterhin das Label **Apple Music**. Die Versionsnummer steht im Manifest. `python tools/SetTvVersion.py unsigned-base.apk unsigned-versioned.apk 1` setzt für TV-Build 1 den Namen `7.0.0-TV.1` und versionCode `1615` (ursprünglicher Build 1614 + TV-Buildnummer). Bei jeder neuen Veröffentlichung die TV-Buildnummer um eins erhöhen, ausgehend vom unveränderten Basismanifest; danach ausrichten, mit dem hinterlegten Keystore signieren und prüfen.
- Aktuelle veröffentlichte Revision: **TV.7** (`7.0.0-TV.7`, versionCode 1621). SHA-256 der APK: `c6d4ed4c5fc0b5aabf62a773112b25d35a1658147506e95fcb1b085a09bf8259`. Das unveränderte Signaturzertifikat lautet `75e7f7ec88f61c0b35114ec6c63f1c45d20fb7ca733c4a6abb481ad7d72d6ff7`. Direktes Update über TV.1–TV.6 möglich; Gerätetest ausstehend.

## TV.7 – Album-Einstieg, Rückkehr und gemeinsame Reihennavigation (29.11.2026)

- Nach dem nativen Öffnen eines Albums/einer Playlist aus der Mediathek wartet der Fokus auf den echten Wiedergabe-Button. Die drei nativen Header-Aktionen bilden einen Navigationsblock: Shuffle ← Wiedergabe → Download. ↑ führt direkt zum Künstler, ↓ von jeder Aktion zum ersten Titel. Optionale, tatsächlich anklickbare Beschreibung bleibt separat erreichbar. Fehlt eine Aktion, wird kein synthetischer Button erzeugt.
- Vor dem Öffnen wird die Herkunftskachel mit ihrer Identität gespeichert. Bei nativem Back wird erst nach dem tatsächlichen Fragmentwechsel die vorherige Auswahl wiederhergestellt. Falls die Mediathek neu erstellt wurde, wird die Kachel anhand des Labels bzw. nativen Adapterposition gesucht; wenn sie nicht mehr auffindbar ist, bleibt eine sichere Standardauswahl.
- Die Überschriften More by, You Might Also Like und Featured On sowie andere native Abschnittsüberschriften dienen nur als Metadaten, nicht als Fokusziele. Vollständiges Album anzeigen bleibt ein eigener Klick. ↑/↓ wechseln zwischen Titelzeilen bzw. ganzen Empfehlungsreihen; ←/→ wechseln die tatsächlichen Karten einer Reihe und richten sie am ersten Slot aus. Die aktive Karte je Reihe wird anhand der verfügbaren Identität beibehalten.
- Gemeinsame Reihenlogik für Startseite, Neu, Radio und weitere erkannte durchsuchbare Inhaltsbereiche (einschließlich Suchergebnisse, soweit dort Reihenelemente erfasst werden). Genre-Raster, Suchverlauf und Mediathek-Raster behalten ihre Spezialnavigation. Native horizontale RecyclerView-LayoutManager werden auch dann erkannt, wenn alle Karten gerade in die Ansicht passen.
- Größere, auf die Itemgröße begrenzte Suchschritte und maximal zwei gleichgerichtete Ausrichtungskorrekturen statt Hin-und-her-Scrollen. Tests für Headerrollen, Überschriftenerkennung, Scrollrichtung und Slot-Geometrie erweitert. Alle fünf JVM-Tests, DEX-Build, ZIP-Integrität/Ausrichtung und Signatur bestanden; nur Manifest und classes9.dex gegenüber TV.6 geändert. Keine Prüfung der dynamischen TV-Oberfläche verfügbar, insbesondere tatsächliche Erkennung aller serverseitigen Layoutvarianten, Back-Restaurierung und ruckelfreie Animation prüfen.
- [Apple Music TV.7.apk](https://drive.google.com/file/d/1zBC46TT8piV2RNbHIVu1QNUhRvnWxDcQ/view?usp=drivesdk) neue separate Datei; ältere APKs unverändert.

## TV.6 – tatsächliche obere Leiste und Fokus-Routing (29.11.2026)

- Der native Container `top_nav_tabs` belegt unter der Tablet-Konfiguration die gesamte Bildschirmbreite. Die Positionsberechnung verwendet nun die tatsächlichen Koordinaten aus dem Navigationsmodell bzw. die gemessenen Tab-Hitboxen; der breite Wrapper ist kein Positionierungsanker.
- Vor der Zonenklassifizierung werden die nativen Toolbar-Aktionen im gesamten sichtbaren Baum gesucht und ausschließlich der oberen Zone zugeordnet. Die horizontale Folge ist explizit: Navigations-Tabs, bei Mediathek Playlist erstellen, dann Überlaufmenü. Die Position wird an der horizontalen Mittelachse und dem gleichmäßigen Abstand zur Navigation berechnet. Die Klickaktionen bleiben nativ.
- Langes ↑ aus dem Hauptinhalt führt zunächst zu einer sichtbaren Suchleiste (auch im Suchverlauf und bei vorhandenen Mediathek-Suchfeldern), kurzes ↑ danach zur aktiven Sektion. Ohne Suchleiste führt langes ↑ direkt zum aktiven Tab. ↓ stellt die zuletzt fokussierte Stelle wieder her.
- Alle fünf JVM-Tests, DEX-Build, APK-Signatur, ZIP-Integrität und Ausrichtung bestanden. Gegenüber TV.5 ausschließlich Manifest und classes9.dex geändert. Die tatsächliche Compose-Positionierung und Fernbedienungsnavigation auf dem Philips sind noch zu testen.
- [Apple Music TV.6.apk](https://drive.google.com/file/d/1qb5e4gOPG6AT73YaVy4Lmb0mH6y-o5d2/view?usp=drivesdk) separat im Drive-Ordner gespeichert. TV.5 und frühere Versionen bleiben unangetastet.

## TV.5 – Album-/Playlist-Detailnavigation (29.11.2026)

- Beim Öffnen einer Mediathek-Kachel wird vor dem nativen Klick der Fokusrahmen entfernt. Die neue Detailseite bleibt ohne Rahmen bis zum ersten ↑. Der Künstlerlink wird anhand der nativen IDs bzw. des realen Album-Modells (Subtitle, Description) und der vorhandenen Klicksemantik identifiziert; fehlt er, wird das nächste verfügbare Header-Element gewählt.
- Vertikale Reihenfolge: Künstler, optionale Beschreibung, Wiedergabe, einzelne Titel, ggf. vollständiges Album, Abschnittsüberschriften und Empfehlungsreihen. Überschriften ohne native Klickaktion bleiben lesbare Fokusziele. Der Rahmen wechselt zuerst, dann folgt die pixelgenaue Ausrichtung der Unterkante vor dem Miniplayer mit gemessenem Mediathek-Kachelabstand (Fallback 10 dp), begrenzt durch die natürliche Scrollreichweite.
- Horizontale Empfehlungsreihen werden als ein vertikaler Navigationsblock behandelt. ←/→ wechseln die Karte; der tatsächliche Scroll-Container richtet sie am ersten Slot aus. Die Auswahl pro Abschnitt wird beim Verlassen erhalten, solange das passende Element noch verfügbar ist. Native RecyclerView- und Compose-Scrollachsen werden getrennt behandelt (in Build 1614 verifizierte HorizontalScrollAxisRange/VerticalScrollAxisRange). Nicht sichtbare Lazy-Elemente müssen zunächst schrittweise verfügbar gemacht werden.
- Fünf JVM-Tests einschließlich DetailNavigationTest, DEX-Erstellung, ZIP-Integrität/-Ausrichtung und Signaturprüfung bestanden. Gegenüber TV.4 nur Manifest und classes9.dex geändert. Kein Gerätetest; insbesondere Erkennung dynamischer Compose-Header, Empfehlungen und Animationen am TV prüfen.
- [Apple Music TV.5.apk](https://drive.google.com/file/d/15qa4gd9b3_MjBiJaXrWwKWaPsOcjzoyk/view?usp=drivesdk) als separate Datei im Drive-Ordner abgelegt. TV.4 bleibt erhalten.

## TV.4 – Fokus-Rückkehr, obere Leiste und Suchübergänge (29.11.2026)

- Mediathek: Fokus zuerst auf die letzte Kategorie oberhalb der ersten Coverreihe; ein einziger nativer Scroll-to-Top-Aufruf statt schrittweiser Rasterkorrekturen.
- Genres: kurzes ↑/↓ zwischen Suchsymbol und Suchfeld, langes ↑ aus dem Raster zum Feld, Begrenzung am Listenende. Erste Reihe und Header vor dem Zeichnen positionieren. Beim Übergang zur erweiterten Suche die Tastatur erst nach der endgültigen Headerposition öffnen.
- Suchverlauf: vom ersten Eintrag zu Löschen und dann zum Suchfeld; vorhandene Zeilen-Snap-Logik bleibt bestehen.
- Obere Leiste: beim Bereichswechsel die tatsächlich aktive Sektion markieren; je Sektion den zuvor gewählten Inhalt speichern und wiederherstellen. Die vorhandenen Menüblasen werden mit gleichen Abständen auf die Mitte der Navigationsleiste versetzt und horizontal hinter Suche erreichbar gemacht. Bei Compose wird der ursprüngliche Layout-Knoten mit einem Offset-Modifier verschoben; Geräteprüfung erforderlich.
- Alle vier JVM-Tests, DEX-Build, Signatur, ZIP-Integrität und Ausrichtung erfolgreich. Gegenüber TV.3 nur Manifest und classes9.dex geändert. Die reale Navigation, der Tastaturübergang und insbesondere die Compose-Menüposition sind auf dem TV noch zu prüfen.
- [Apple Music TV.4.apk](https://drive.google.com/file/d/1u2c2i4cFw1Sjs09DhM4mzSKULj1hpFso/view?usp=drivesdk) als separate Datei hochgeladen; TV.3 bleibt unverändert.

## TV.3 – Genre-Viewport und Suchverlauf (29.11.2026)

- Genres: Der RecyclerView wird tatsächlich unter der Suchleiste abgeschnitten, einschließlich des Fokusrahmens. Der Abstand wird an den Bildabständen der sichtbaren Kachelreihen gemessen (horizontaler Abstand bzw. 10 dp als Fallback). Bei Listenanfang wird auch die erste Reihe entsprechend positioniert.
- Zuletzt gesucht: Die native Epoxy-Liste hat den Verlaufskopf an Adapterposition 0; Medien beginnen bei 1. Kurzes ↑ führt nur aus Position 1 in das Suchfeld. Vertikale Navigation wechselt die Adapterposition einzeln; sichtbare Ziele erhalten zuerst den Fokus, danach folgt die animierte Ausrichtung auf die ursprüngliche Position des dritten Eintrags. Erste drei Einträge behalten ihre ursprünglichen Positionen, der letzte die vierte Position. Bei Bedarf wird Platz für den letzten Eintrag oberhalb des Miniplayers reserviert. Nicht angehängte Ziele werden zunächst durch kleine Scrollschritte sichtbar gemacht.
- Fokuszonen-, Grid- und RecentNavigation-Geometrietests bestanden. Build, Signatur, ZIP-Ausrichtung und Eintragsvergleich (nur Manifest und classes9.dex geändert) erfolgreich. Gerätetest von TV.3 noch ausstehend. Die Screenshots des Nutzers mit TV.2 zeigten das verbliebene Überdecken der Suchleiste und unzureichende Zeilenausrichtung; sie dienten als Grundlage der Korrekturen.
- APK als neue Revision im Drive-Ordner gespeichert, mit identischem Namen und identischer Signatur.

## TV.2 – Bildzentrierung und Fokusanimation (29.11.2026)

- Genres und Mediathek: Das eigentliche Kachelbild (ohne darunterstehenden Titel) wird im vertikalen Freiraum zwischen der Unterkante der oberen Leiste und der Oberkante des Miniplayers zentriert. Bei nicht sichtbaren Lazy-Grid-Reihen wird das Ziel zunächst durch Scrollen verfügbar gemacht; natürliche Scrollgrenzen können die Zentrierung begrenzen.
- Bei sichtbaren Zielkacheln wechselt zuerst der Fokusrahmen, nach einem Frame und 80 ms beginnt die Scrollanimation. Der Rahmen wird auf den Inhaltsbereich begrenzt; die vorhandenen Leisten bleiben unverändert im Vordergrund.
- Aktualisierte Geometrietests, Fokuszonentest, Java-/DEX-Build, ZIP-Integrität, Ausrichtung und Signaturprüfung bestanden. Gegenüber TV.1 wurden nur Manifest und classes9.dex (außerhalb der Signaturdaten) geändert. Gerätetest ausstehend.
- APK als neue Dateiversion unter dem unveränderten Namen [Apple Music.apk](https://drive.google.com/file/d/1Pq5HUNB95x2uVnw_6exzEa_ColQ2KrJt/view?usp=drivesdk) im bestehenden Drive-Ordner veröffentlicht. Signaturschlüssel unverändert gegenüber TV.1.

## Nachtrag: kachelspezifische TV-Navigation und Signatursicherung (29.11.2026)

- Genres und die Mediathek verwenden eine separate vertikale Kachelnavigation. Kurze ↑/↓ wechseln zur nächsten Reihe in derselben bzw. nächstgelegenen Spalte. Der Scrollabstand wird in Pixeln bis zur **Oberkante auf der horizontalen Bildschirmmitte** berechnet. Bei noch nicht sichtbaren Lazy-Grid-Reihen werden kleine Scrollschritte verwendet; nach dem Layout wird die Position nachgemessen und korrigiert. An physikalischen Scrollgrenzen wird die Bewegung begrenzt. Lange ↑/↓ verlassen weiterhin den Inhaltsbereich.
- Native Views werden mit `scrollBy`, Compose-Grids über die im Originalbuild 1614 verifizierte `ScrollBy`-Semantik angesteuert. Der statische Fokuszonentest und `GridNavigationTest` bestanden. Die tatsächliche TV-Bedienung ist noch zu testen. Die APK ist gebaut und ausgerichtet; die Signaturprüfung des gelieferten Keystores ergab ein abweichendes Zertifikat (siehe unten).
- Der Nutzer stellte `emulator-test.jks` bereit. Das öffentliche Repository enthält **nur** dessen zusätzlich AES-256-GCM-verschlüsseltes Backup [signing/emulator-test.jks.aes256gcm.json](signing/emulator-test.jks.aes256gcm.json). Die Entschlüsselungsdatei `Apple-Music-TV-signing-backup-recovery.key` wurde getrennt privat gesichert; sie und das ursprüngliche Keystore-Passwort dürfen **niemals** in Git eingecheckt werden.
- Wiederherstellung (Python mit `cryptography`): `python tools/RestoreSigningKey.py signing/emulator-test.jks.aes256gcm.json /privater/pfad/Apple-Music-TV-signing-backup-recovery.key /privater/pfad/emulator-test.jks`. Der Wiederherstellungstest entsprach bytegenau dem vom Nutzer bereitgestellten Keystore. Dessen interner Signaturschlüssel ist noch passwortgeschützt.

### Signierter Grid-Snap-Build

`Apple-Music-7.0.0-Atmos-Philips-55OLED708-Grid-Snap-armv7.apk` wurde mit dem bereitgestellten Keystore (Alias `emulator`) signiert. Signaturprüfung, ZIP-Ausrichtung und der APK-Eintragvergleich waren erfolgreich; gegenüber DPad-Zones sind nur `classes8.dex` und `classes9.dex` abweichend (abgesehen von der Signatur).

```text
SHA-256 APK: f9c8240841a9d9631fff3924402f116406af1ac894158eb7e47961732d185566
SHA-256 Signaturzertifikat: 75e7f7ec88f61c0b35114ec6c63f1c45d20fb7ca733c4a6abb481ad7d72d6ff7
```

**Achtung:** Dieses Zertifikat stimmt weder mit dem ursprünglichen DPad-Zones-Zertifikat noch mit der Search-Zones-Testsignatur überein. Ein Wechsel auf diesen Build erfordert eine einmalige Deinstallation, sofern eine der beiden anderen Signaturen installiert ist. Künftige Builds mit genau diesem Keystore können direkt aktualisiert werden. Der Gerätetest steht weiterhin aus. Das Passwort wird nicht im Repository gespeichert.

## Teststand vom 29. November 2026

Die Test-APK `Apple-Music-7.0.0-Atmos-Philips-55OLED708-Search-Zones-TEST-armv7.apk` basiert auf DPad-Zones. Das globale Layout und der Audiopfad wurden nicht verändert; gegenüber der Basis unterscheiden sich nur `classes8.dex` und `classes9.dex` (abgesehen von der Signatur).

- Der Fokusbereich des scrollbaren Inhalts liegt zwischen der gemessenen oberen Leiste und dem Miniplayer. Kurze Pfeiltasten verlassen ihn nicht. Langes ↑/↓ wählt die entsprechende Leiste. 
- In der erweiterten Suche beginnt das Suchfeld unter der oberen Leiste. Kurzes ↓ von der oberen Leiste erreicht das Suchfeld, ein weiteres ↓ die Treffer oder den Verlauf. Kurzes ↑ im Verlauf bleibt im Inhaltsbereich.
- Die Genre-Suche löst zuerst den vorhandenen Klick zur erweiterten Suche aus. Erst das dort sichtbare und fertig platzierte Eingabefeld wird fokussiert und öffnet die Tastatur. Die IME-Aktion ruft die native Suche auf; nach dem Schließen der Tastatur wird der Fokus auf das Suchfeld zurückgesetzt.
- Das Mediathek-Überlaufmenü wird für die Fernbedienung um einen vorgeschalteten Dialog mit **Aktualisieren** und **Weitere Optionen** (ursprüngliches Menü) ergänzt. Derselbe vorhandene Aktualisierungsaufruf bleibt erhalten. `tools/DisableLibraryPullRefresh.py` ersetzt ausschließlich den Pull-to-Refresh-Modifier im fest gebundenen DEX der Basisversion.

Java-Kompilierung, DEX-Erstellung, bestehender statischer Fokuszonentest, ZIP-Ausrichtung und APK-Signaturprüfung waren erfolgreich. Ein tatsächlicher Geräte-/IME-Test steht aus; insbesondere müssen Menüerkennung, native Refresh-Aktion, Scrollgrenzen und Suchablauf geprüft werden.

**Nicht über die bisherige APK installierbar:** Der bisherige private Signaturschlüssel war nicht verfügbar. Diese Test-APK hat deshalb eine neue Testsignatur; eine Deinstallation der bestehenden App kann deren lokale Anmeldung und Einstellungen löschen. Der bisherige Schlüssel ist für ein reguläres Update erforderlich.

```text
SHA-256 APK: 6fb3f9257991406c76c75279f1211e65731f6f64f4b75f312fe643dfcd5bada6
SHA-256 Testsignatur: 8fa6be18716d895b542c9651efafae63d7e371601abd45364696d16e9090fb79
```

## Stand am 24. November 2026

| Stand | Ergebnis |
| --- | --- |
| Dolby Atmos | Der Nutzer bestätigte Wiedergabe auf seinem Philips mit der gepatchten 32-Bit-App. Titel und Ausgabeformat können je nach Aufnahme und Audiopfad variieren. |
| Querformat | Auf dem Philips sichtbar bestätigt. Die App verwendet ihre vorhandene breite Oberfläche. |
| D-Pad mit Fokusrahmen | Die erste Version ohne Zeiger funktionierte auf dem Philips. Der Nutzer meldete, dass Inhalt, Menüleiste und Miniplayer noch gemeinsam in der Auswahl lagen. |
| D-Pad mit drei Bereichen | Gebaut, signiert und statisch geprüft. Die Bereichserkennung wurde anhand des gezeigten Layouts getestet. Der Gerätetest dieser Version steht aus. |
| Direktstart einzelner Titel | Der Nutzer bestätigte, dass der Direktstart nach **Anstößige Inhalte → Immer** funktioniert. Die versuchten Änderungen an der Warteschlange und die Diagnose gehören nicht zum aktuellen Stand. |

Die letzte APK heißt `Apple-Music-7.0.0-Atmos-Philips-55OLED708-DPad-Zones-armv7.apk`. Sie wurde im bisherigen Chat bereitgestellt.

```text
SHA-256 APK: 26c307642fef45a1745e70e826744cb47eac86242d7cf0573850221bf8d76b76
SHA-256 Signaturzertifikat: 422b86279f926e7587a148018f8c4036473b9cb7c26ea8753a695b7829570b95
```

Diese APK lässt sich über die Projektversionen **TV-Remote** und **DPad** installieren, da Paketname und Signatur übereinstimmen. Bei einer anderen Signatur erfordert Android eine Deinstallation. Dabei können Anmeldung und Einstellungen verloren gehen. Vor einer neuen Signierung den vorhandenen Schlüssel über einen privaten, autorisierten Weg beziehen, falls ein Update ohne Deinstallation erforderlich ist.

## Was geändert wurde und warum

1. **32-Bit-Build für den Philips.** Die erste APK enthielt nur ARM64-Bibliotheken. Für die dokumentierte Firmware des 55OLED708/12 wurde anschließend `armeabi-v7a` aus dem vollständigen Apple-Music-Bundle verwendet. Die 32-Bit-APK enthält den Basis-Split, den ARMv7-Split und die Dichte-Ressourcen. Das Originalpaket benötigt mindestens Android 11.
2. **Atmos-Erkennung für Apple Music 7.0.0.** [VinkyVs ReVanced-Patch](https://github.com/VinkyV/AppleMusicPatches) suchte in dieser Version noch nach der alten Companion-Klasse. Die entsprechende Methode liegt in Build 1614 in `com.apple.android.music.util.AudioDeviceCapabilities.isDolbyAtmosAvailable(AudioCapabilities)`. [PatchAtmos.java](tools/PatchAtmos.java) ändert dort genau die geprüfte MIME-Konstante von `audio/eac3-joc` zu `audio/eac3`. Die App erkennt damit vorhandenes Dolby Digital Plus als geeigneten Audiopfad. Die HLS-Tonspur, die Codec-Auswahl und die übrigen Vorkommen von `audio/eac3-joc` bleiben erhalten.
3. **TV-Launcher und Querformat.** Der ReVanced-Patch **Fix leanback for TV** machte die App im TV-Launcher startbar. Die Hauptaktivität wurde anschließend im Manifest und in ihrem Startcode auf Querformat gesetzt. `MainActivity.onCreate` ruft nach dem Aufruf der Oberklasse `TvControls.install(Activity)` auf. [BuildUi.java](tools/BuildUi.java) schreibt die angepasste Klasse und das Manifest in separate Build-Dateien.
4. **Zeiger als erste Bedienhilfe.** Die erste TV-Remote-Version übersetzte Pfeiltasten und OK in Zeigerbewegung und Berührungsereignisse. Der Nutzer wollte anschließend direkt zwischen Bedienelementen wechseln. Der Zeiger wurde durch eine Fokussteuerung ersetzt. Ein unveröffentlichter Entwurf mit einer Überschreibung von `dispatchKeyEvent` war ungeeignet, da die geerbte Methode final ist.
5. **Auswahl über vorhandene Aktionen.** [TvControls.java](src/tv/local/applemusic/TvControls.java) verarbeitet Fernbedienungstasten über den bestehenden `Window.Callback`. Es liest anklickbare Android-Views und die sichtbaren Compose-Semantikknoten, markiert ein Element mit einem Rahmen und ruft bei OK dessen vorhandene Klickaktion auf. Bei Compose verwendet es `AccessibilityNodeProvider.performAction` innerhalb der App. Dafür muss kein Bedienungshilfedienst eingeschaltet werden. Die derzeitigen Namen der internen Compose-Klassen und Methoden sind an Build 1614 gebunden.
6. **Menü, Inhalt und Miniplayer.** Der jüngste Stand beschränkt kurze Pfeiltasten auf den aktiven Bereich. **↑ halten** wählt die Menüleiste, **↓ halten** den Miniplayer. Oben kurz **↓** oder unten kurz **↑** führt zurück zur vorherigen Auswahl im Hauptinhalt, sofern sie noch sichtbar ist. Die Miniplayer-Erkennung nutzt die gemeinsame Höhe mehrerer kompakter Bedienelemente am unteren Rand. Layouts mit verstecktem Miniplayer, Dialogen oder Vollbild-Player sind noch auf dem Gerät zu prüfen.

### Verworfene Ansätze

- **Direct Play und Playback-Diagnose.** Ein vermeintlicher Atmos-Fehler beim Einzelstart führte zu einem Versuch mit Katalog-IDs und zu einer Diagnose-APK mit Anzeige der Wiedergabestufe. Der Nutzer stellte fest, dass nur als anstößig gekennzeichnete Titel betroffen waren. Nach der Einstellung **Immer** funktionierte der Klick. Beide Versuche wurden bei der weiteren Arbeit durch die vorherige TV-Remote-Basis ersetzt. Die Inhaltsprüfung der App wurde nicht umgangen.
- **Andere TV-Clients.** [AM for TV 0.7.0](https://github.com/Sam20060720/am_atv) ist ein eigenständiger Android-TV-Client mit Atmos-Option und ARMv7-Bibliotheken. Er verwendet einen anderen Wiedergabepfad. Das Projekt baut auf der offiziellen Android-App auf, weil deren gepatchte Atmos-Wiedergabe auf dem Philips bestätigt wurde.

## Für den nächsten Codex-Lauf

Den Nutzer zuerst nach dem Ergebnis mit **DPad-Zones** fragen, falls es noch keinen Gerätetest gibt. Relevant sind vier Folgen von Tastendrücken:

1. In der Mediathek zwischen zwei Albumcovern wechseln und ein Album öffnen.
2. Im Album zu einer Titelzeile wechseln und den Titel mit OK starten.
3. **↑ halten**, horizontal durch die obere Leiste gehen, dann mit kurzem **↓** zum Inhalt zurückkehren.
4. **↓ halten**, Wiedergabe oder Pause im Miniplayer auslösen, dann mit kurzem **↑** zum Inhalt zurückkehren.

Falls Fokus springt oder ein Element fehlt, Bildschirm, Tastenfolge, sichtbaren Fokus und ausgelöste Aktion festhalten. Prüfen, ob ein Ziel im falschen Bereich landet oder die App nach einer Ansichtsänderung neue Semantik-IDs erzeugt. Wenn die Bereichserkennung unzuverlässig ist, die Zugehörigkeit zur Menüleiste oder zum Miniplayer anhand des Compose-Semantikbaums bestimmen. Der heutige Code schätzt sie über das Layout. Zusätzlich Einstellungen, Suche mit Bildschirmtastatur und Vollbild-Player prüfen. Bei einem Fehler beim Direktstart zunächst die Inhaltsfreigabe prüfen, bevor der Wiedergabepfad geändert wird.

## Lokaler Build

### Bestehende DPad-APK weiterentwickeln

Die vorhandene Projekt-APK **DPad** oder **DPad-Zones** als Eingabe verwenden. Sie enthält bereits ARMv7, Atmos, Querformat und den Aufruf von `TvControls.install`. Für eine reine Navigationsänderung genügt es, die eigene Datei `classes9.dex` neu zu bauen und im APK zu ersetzen.

```bash
mkdir -p build/classes build/dex
javac -source 8 -target 8 -classpath "$ANDROID_JAR" \
  -d build/classes src/tv/local/applemusic/TvControls.java
find build/classes -name '*.class' -print0 | \
  xargs -0 java -cp "$R8_JAR" com.android.tools.r8.D8 \
  --min-api 30 --lib "$ANDROID_JAR" --output build/dex
```

`build/dex/classes.dex` ersetzt `classes9.dex`. Beim Neupacken die alten Signatureinträge unter `META-INF` entfernen, die APK ausrichten und neu signieren. Die frühere Ausführung nutzte OpenJDK 21, eine Android-31-`android.jar`, R8/D8 8.3.37 und uber-apk-signer 1.3.0. Die Android-SDK-Werkzeuge `zipalign` und `apksigner` eignen sich ebenfalls für diesen Schritt. Für ein Update den bisherigen Schlüssel nutzen und das öffentliche Zertifikat mit dem oben dokumentierten Fingerabdruck vergleichen.

Vor Ausgabe mit `apksigner verify --print-certs` und `unzip -t` prüfen. Bei einer reinen Änderung der Fernbedienung muss der Vergleich der entpackten Dateien zur Eingabe ausschließlich `classes9.dex` und Signaturdateien als verändert zeigen. Besonders `classes6.dex` mit dem Atmos-Patch und die ARMv7-Bibliotheken vergleichen.

### Vom Apple-Original neu aufbauen

Als Eingabe wurde das vollständige Apple-Music-7.0.0-Bundle (Build 1614) mit CPU- und Dichte-Splits verwendet. [APKMirror-Eintrag](https://www.apkmirror.com/apk/apple/apple-music/apple-music-7-0-0-release/apple-music-7-0-0-android-apk-download/)

```text
SHA-256 Bundle: 08219d7f9ab143e4ca5858964c630e8b197881eff0e8dff0742cdc7510bf4b1c
SHA-256 Apple-Zertifikat: 88ba590ec2e1ea33c4458daf59489faee2cef297a9b4071e18cf82ef531100aa
```

1. Originaldatei und ausgewählte Split-Signaturen prüfen. `base.apk`, `split_config.armeabi_v7a.apk` und `split_config.*dpi.apk` extrahieren. Mit APKEditor 1.4.9 zusammenführen.
2. VinkyVs Patchbundle 1.2.0 mit ReVanced CLI 6.0.0 verwenden. Ausschließlich **Fix leanback for TV** aktivieren. Der Atmos-Patch des Bundles wird durch Schritt 3 ersetzt.
3. Mit [FindAudio.java](tools/FindAudio.java) den DEX-Eintrag der konkreten Atmos-Methode ermitteln. Im damaligen zusammengeführten und per ReVanced vorbereiteten Philips-Build war es `classes6.dex`. Den Eintrag mit `java -cp "$REVANCED_JAR" tools/PatchAtmos.java leanback.apk atmos-classes6.dex classes6.dex` patchen und beim Neupacken gezielt ersetzen. Das Werkzeug verlangt einen eindeutigen Treffer.
4. `MainActivity` im vorbereiteten Build mit baksmali disassemblieren. In `onCreate` den Wert unmittelbar vor dem vorhandenen `setRequestedOrientation(I)` auf `0` für Querformat setzen. Unmittelbar nach `invoke-super/range ... ->onCreate` den statischen Aufruf `TvControls.install(Activity)` einfügen. Die einzelne geänderte Klasse mit smali assemblieren. [BuildUi.java](tools/BuildUi.java) erwartet in dieser Reihenfolge die Eingabe-APK, den DEX-Namen der Hauptaktivität, die frisch assemblierte DEX-Datei mit der einzelnen Klasse, den Pfad für die ersetzende DEX-Datei und den Pfad für das ersetzende Manifest. Als Klassenpfad ReVanced-CLI-JAR und APKEditor-JAR verwenden. Im damaligen Build lag die Hauptaktivität in `classes4.dex`.
5. Die korrigierten DEX-Einträge und das Manifest übernehmen, die eigene Hilfs-DEX als nächsten freien DEX-Eintrag beilegen (im damaligen Build `classes9.dex`), ausrichten, signieren und prüfen. Die DEX-Nummern und Klassenreferenzen vor jedem Neubau verifizieren, insbesondere bei einer anderen Apple-Music-Version.

Die handgeschriebene Änderung in der bestehenden App ist an Build 1614 gekoppelt. Eine neue Apple-Music-Version kann Namen, Argumente und Ressourcen-IDs ändern.

### Test der Bereichserkennung

[FocusZonesTest.java](tests/FocusZonesTest.java) prüft die Geometrie der Menüleiste, der Cover und des Miniplayers mit einer einfachen JVM-Nachbildung von `Rect`. Nach Kompilierung von `TvControls.java` den Test ausführen.

```bash
mkdir -p build/test
javac -d build/test tests/android/graphics/Rect.java tests/FocusZonesTest.java
java -cp "build/test:build/classes:$ANDROID_JAR" FocusZonesTest
```

Der JVM-Test prüft die Bereichserkennung. Installation, Fernbedienungsereignisse und Dolby-Atmos-Ausgabe werden auf dem Philips geprüft.
