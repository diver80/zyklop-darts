# Zyklop Darts

Android-App, die Steeldart-Würfe mit **einer** Handykamera erkennt und 301, 501 oder 701 zählt. Ohne Konto, ohne Cloud: Die Bilder bleiben im eigenen Netz. Oberfläche auf Deutsch und Englisch.

![App: Start, Kalibrierung, Spiel](docs/app.png)

- bis zu 8 Spieler, Double-Out, Checkout-Vorschläge, Ansage per Sprachausgabe
- findet die Scheibe selbst; im Kalibriermodus lässt sich die Lage prüfen und von Hand einstellen
- jeder Dart lässt sich antippen und korrigieren, unsichere Treffer sind markiert
- Anzeige mit Ton und Kamerabild im Browser auf Linux, Windows und macOS (Menü → „Anzeige auf Monitor“)

![Monitor-Ansicht im Browser](docs/monitor.png)

## Installieren

APK aus den [Releases](https://github.com/diver80/zyklop-darts/releases) laden und öffnen. Benötigt Android 10 oder neuer und ein 64-Bit-ARM-Gerät.

## Stand

Frühe Version, bisher nur mit Fotos und im Emulator getestet. Mit Fotos des dartscribe-Datensatzes, aus dem vermutlich auch die Trainingsdaten stammen, werden rund 9 von 10 Würfen richtig gezählt. Bei anderen Scheiben und Darts ist mit deutlich mehr Korrekturen zu rechnen.

Die Monitor-Ansicht läuft unverschlüsselt im lokalen Netz. Wer die Adresse mit dem Code kennt, sieht das Kamerabild. Sie ist standardmäßig aus.

## Bauen

JDK 21 und Android SDK 36:

    ./gradlew :core:test :app:assembleRelease

`core/` enthält Geometrie, Erkennung, Spiellogik und Monitor-Server in reinem Kotlin, `app/` die Android-Oberfläche. Die Genauigkeit misst `./gradlew :core:sequence -Pdata=<Ordner mit dartscribe-Fotos> -Pmodels=app/src/main/assets`.

## Lizenz

Der eigene Code steht unter der [MIT-Lizenz](LICENSE).

Die drei Netze `app/src/main/assets/*.onnx` stammen aus [dartscribe](https://huggingface.co/geforcefan/dartscribe) von Ercan Akyürek und stehen unter der [AGPL-3.0](LICENSES/AGPL-3.0.txt). Ein APK, das sie enthält, darf deshalb nur unter den Bedingungen der AGPL-3.0 weitergegeben werden. Die Fotos der Dartscheibe in den Screenshots stammen aus dem [dartscribe-Datensatz](https://huggingface.co/datasets/geforcefan/dartscribe) (CC BY-SA 4.0).
