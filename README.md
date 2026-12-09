# Symptom-Protokoll

Native Android-App zum Erfassen und Protokollieren von Krankheitssymptomen. Die App verwendet Kotlin, Jetpack Compose und Material 3. Sie ist auf Deutsch und folgt standardmäßig der Hell-/Dunkel-Einstellung des Geräts.

- Unter **Symptome** lassen sich Symptome anlegen, umbenennen und entfernen. Frühere Einträge behalten den beim Erfassen gespeicherten Namen.
- Unter **Protokoll** lassen sich beliebig viele Einträge pro Tag hinzufügen. Datum und Uhrzeit sind mit der aktuellen Gerätezeit vorbelegt und können geändert werden. Der Schweregrad reicht von 1 (sehr leicht) bis 5 (sehr stark).
- **Zeitraum filtern** blendet Einträge außerhalb des gewählten Von-bis-Zeitraums aus. Die angegebenen Kalendertage zählen vollständig mit. Ein offener Grenzwert lässt den Zeitraum in dieser Richtung unbegrenzt.
- Der Verlauf ist in beiden Listendichten nach Kalendermonat und ISO-Kalenderwoche gegliedert.
- Unter **Einstellungen** lassen sich Farbschema und Listendichte dauerhaft festlegen. Dort exportiert **Gesamtes Protokoll exportieren** alle Einträge als UTF-8-CSV. **CSV importieren** liest bisherige und neue Exporte der App. Der Import ergänzt Einträge und legt deren fehlende Symptome an. Bereits vorhandene Zeilen werden beim erneuten Import anhand von Symptom, Schweregrad und Zeitpunkt abgeglichen. Mehrfache gleiche Einträge bleiben bis zur jeweiligen Anzahl erhalten.

Die App speichert Symptomliste und Verlauf dauerhaft in einer lokalen SQLite-Datenbank. Der Eintragszähler ergibt sich aus dem gespeicherten Verlauf.

## Lokal bauen

Voraussetzungen sind ein JDK ab Version 17 und das Android SDK mit Plattform 35 und Build Tools 35.0.0. Die App läuft ab Android 8 (API 26).

```sh
./gradlew :app:assembleDebug :app:lintDebug
```

Die installierbare APK liegt unter `app/build/outputs/apk/debug/app-debug.apk`. In GitHub Actions steht sie nach einem erfolgreichen Lauf von **Android Debug-APK** als Artefakt zum Download bereit. Der Name der ZIP-Datei und der enthaltenen APK endet mit dem Kurz-Commit des App-Stands.


## App-Icon

Das adaptive Launcher-Icon besteht aus zwei austauschbaren Vektorebenen. `ic_brand_background.xml` enthält die blasse Vektornachzeichnung des Logos mit Grundfarbe. `ic_symptom_foreground.xml` enthält das app-spezifische Klemmbrett mit Pulslinie. Für weitere Apps lässt sich die Hintergrundebene wiederverwenden und das Vordergrundsymbol austauschen.
