# Symptom-Protokoll

Native Android-App zum Erfassen und Protokollieren von Krankheitssymptomen. Die App verwendet Kotlin, Jetpack Compose und Material 3. Sie ist auf Deutsch und folgt standardmäßig der Hell-/Dunkel-Einstellung des Geräts.

- Unter **Symptome** lassen sich Symptome anlegen, umbenennen und entfernen. Frühere Einträge behalten den beim Erfassen gespeicherten Namen.
- Unter **Protokoll** lassen sich beliebig viele Einträge pro Tag hinzufügen. Datum und Uhrzeit sind mit der aktuellen Gerätezeit vorbelegt und können geändert werden. Der Schweregrad reicht von 1 (sehr leicht) bis 5 (sehr stark).
- **Filtern** kombiniert einen optionalen Von-bis-Zeitraum mit einer Mehrfachauswahl für Symptome. Die Grenztage zählen vollständig mit. Ohne Symptomauswahl zeigt die App alle zum Zeitraum passenden Einträge.
- Der Verlauf ist in beiden Listendichten nach Kalendermonat und ISO-Kalenderwoche gegliedert. Fünf Kreise zeigen den Schweregrad an. Nur der passende Kreis leuchtet farbig. Neue Einträge können eine optionale Notiz enthalten, die sich über die Einstellungen im Verlauf ein- und ausblenden lässt.
- Einträge im Verlauf lassen sich bearbeiten und nach Rückfrage entfernen. In der kompakten Ansicht öffnet ein Tipp auf den Eintrag die Aktionen.
- **PDF speichern und drucken** speichert im Verlauf die angezeigten Einträge mit den aktiven Zeitraum- und Symptomfiltern. Wenn Notizen eingeblendet sind, enthält die PDF sie ebenfalls. Nach dem Speichern öffnet sich die Android-Druckvorschau.
- Unter **Einstellungen** lassen sich Farbschema und Listendichte dauerhaft festlegen. Dort exportiert **Gesamtes Protokoll exportieren** alle Einträge als UTF-8-CSV. **CSV importieren** liest bisherige und neue Exporte der App. Der Import ergänzt Einträge und legt deren fehlende Symptome an. Bereits vorhandene Zeilen werden beim erneuten Import anhand von Symptom, Schweregrad, Zeitpunkt und Notiz abgeglichen. Die CSV-Sicherung enthält die Notizen. Ältere Dateien lassen sich ebenfalls importieren. Mehrfache gleiche Einträge bleiben bis zur jeweiligen Anzahl erhalten.

Die App speichert Symptomliste und Verlauf dauerhaft in einer lokalen SQLite-Datenbank. Der Eintragszähler ergibt sich aus dem gespeicherten Verlauf.

## Google Drive

Unter **Einstellungen → Google Drive** in der Android-Dateiauswahl Drive und das gewünschte Konto wählen. Auf dem ersten Gerät **Neue Drive-Datei anlegen** verwenden. Auf weiteren Geräten **Vorhandene Drive-Datei verknüpfen** wählen und dieselbe Datei öffnen. Auch eine CSV-Sicherung aus der vorherigen App-Version lässt sich verknüpfen.

Die App stößt den Abgleich beim Öffnen, nach lokalen Änderungen und in regelmäßigen Abständen im Hintergrund an. Android kann Abgleiche im Hintergrund verschieben. Offline bleiben Daten lokal verfügbar. Haben beide Seiten seit dem letzten Abgleich unterschiedliche Änderungen, bleiben die Stände erhalten und die Einstellungen zeigen den Konflikt. Die verknüpfte Datei hat Versionsinformationen und kann in der App auch über den CSV-Import gelesen werden.

## Lokal bauen

Voraussetzungen sind ein JDK ab Version 17 und das Android SDK mit Plattform 35 und Build Tools 35.0.0. Die App läuft ab Android 8 (API 26).

```sh
./gradlew :app:assembleDebug :app:lintDebug
```

Die installierbare APK liegt unter `app/build/outputs/apk/debug/app-debug.apk`. In GitHub Actions steht sie nach einem erfolgreichen Lauf von **Android Debug-APK** als Artefakt zum Download bereit. Der Name der ZIP-Datei und der enthaltenen APK endet mit dem Kurz-Commit des App-Stands.


## App-Icon

Das adaptive Launcher-Icon zeigt eine große Pulslinie und unten rechts das Original-Logo `brlogo.png`. `ic_brand_badge.xml` positioniert das Logo auf etwa einem Fünftel der sichtbaren Iconbreite und reduziert seine Deckkraft. Für weitere Apps lässt sich die Logoplatzierung wiederverwenden und das Motiv in `ic_launcher_foreground.xml` austauschen.
