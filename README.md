# Swing Golf

App Android native de suivi de swing : capture automatique des swings, tracé de la balle, estimations de vitesse et de distance, analyse de la posture.

## État actuel : diagnostic caméra

La première version mesure ce que le téléphone permet vraiment à une app tierce :

- les caméras visibles **et cachées** (ultra grand-angle, téléobjectif), avec leur focale ;
- les cadences annoncées en vidéo normale et en **ralenti** (120, 240… images/s) ;
- le réglage manuel du temps de pose et de l'ISO.

Les **essais en direct** enregistrent 3 secondes dans chaque mode et comptent les images réellement obtenues, dans le fichier vidéo et au niveau du capteur. Ils relèvent aussi le temps de pose effectif. Le bouton **Copier le rapport** donne un texte à coller pour la suite du développement.

## Compiler et installer

Prérequis : Android Studio (JDK 21 inclus), SDK Android 36.

- **Android Studio** : *File → Open* sur ce dossier, brancher le téléphone (mode développeur + débogage USB), puis ▶️ Run.
- **Ligne de commande** :
  ```bash
  ./gradlew assembleDebug        # APK dans app/build/outputs/apk/debug/
  ./gradlew installDebug         # installe sur le téléphone branché
  ```

Versions : AGP 9.1, Gradle 9.3, Kotlin 2.2 (intégré à AGP), Jetpack Compose, minSdk 29.

## Organisation du code

| Fichier | Rôle |
|---|---|
| `diag/CameraStatic.kt` | Lecture des caractéristiques de chaque caméra (Camera2), y compris les caméras cachées et physiques |
| `diag/LiveTest.kt` | Plan des essais et enregistrement (session normale ou ralenti), mesure des cadences |
| `diag/DiagnosticViewModel.kt` | État, verdict, texte du rapport |
| `ui/DiagnosticScreen.kt` | Écran Compose |
