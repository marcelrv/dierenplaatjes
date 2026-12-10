# Dierenplaatjes: Android app for the AH animal cards

Scan the barcode on the back of an AH animal card (dierenkaart) and the app plays the animal's sound and a quiz question about it. The app is in Dutch, made for children.

## Screenshots

| Waiting for a card | Card scanned | Random card | Pick a card |
|---|---|---|---|
| ![Scanner waiting for a card](documentation/scanner.jpg) | ![A scanned card playing](documentation/playing.jpg) | ![Spinning for a random card](documentation/random.jpg) | ![Grid to pick a card](documentation/pick-a-card.jpg) |

The screenshots show the app without card pictures. On a phone, the scanned card itself is shown and flips into view.

## How to use

1. Install the app and start it.
2. The first time, the app downloads all animal sounds once (about 180 MB, preferably over wifi).
3. The camera opens straight away. Hold the barcode on the back of a card in front of it.
4. Choose what to play with the buttons at the top:
   - **Geluid + vraag**: the animal's sound, then a question
   - **Alleen geluid**: only the animal's sound
   - **Alleen vraag**: only the question

No cards at hand? Use the buttons at the bottom:

- **Willekeurig**: the row of cards spins and stops on a random card.
- **Kies een kaart**: pick any of the 96 cards from a grid.

## Card pictures

The app does not contain any card artwork. On the first start it downloads the public card overview PDF from the AH website and cuts out the 96 card pictures on the phone itself. Only the positions of the cards on that page are part of the app, together with a checksum of the PDF.

If the PDF changes or can't be downloaded, the app still works: it shows "Kaart N" instead of the picture.

## Building

- Open the project in Android Studio, or run `gradlew assembleDebug`.
- The card barcodes use a format that standard ZXing doesn't read. The build needs a ZXing core build with AH barcode support installed in your local Maven repository, as `com.google.zxing:core:3.5.4-SNAPSHOT`.
- Signing keys are not part of the repository. Set them in `local.properties` (which is not committed):

  ```properties
  # release builds
  keystore.file=...
  keystore.alias=...
  keystore.password=...
  # optional: sign debug builds with your own key
  debug.keystore.file=...
  debug.keystore.alias=...
  debug.keystore.password=...
  ```

## Disclaimers

Deze app is op geen enkele wijze verbonden met of goedgekeurd door Albert Heijn. Alle namen, merken, logo's en andere handelsmerken die binnen de app worden genoemd, zijn eigendom van hun respectieve eigenaars. Deze app is uitsluitend bedoeld voor informatieve en educatieve doeleinden en heeft geen officiële relatie met Albert Heijn of haar diensten.
