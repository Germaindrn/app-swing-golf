# Swing Golf

App Android native de suivi de swing : capture automatique des swings, tracé de la balle, estimations de vitesse et de distance, analyse de la posture.

## Fonctionnement

1. **Filmer** : téléphone sur un support, derrière le golfeur, face à la cible, à 2–3 m, à hauteur de hanche. L'app filme en continu à 240 images/s (1080p ou 720p) et garde les 8 dernières secondes en mémoire.
2. **Capture automatique** : le bruit de l'impact déclenche la sauvegarde d'un clip de 4 s (2,5 s avant, 1,5 s après). En mode manuel, un bouton garde les 5 dernières secondes.
3. **Analyse** (en arrière-plan, ~15 s par swing) :
   - **balle** : repérée au repos sur la première image, impact détecté quand elle quitte sa place, puis suivie image par image ;
   - **vol** : vitesse et angles de départ déduits du déplacement et du rétrécissement de la balle, puis vol simulé (traînée + portance, calé sur les moyennes TrackMan) pour le carry, la hauteur et le tracé prolongé ;
   - **corps** : MediaPipe Pose (33 points) une image sur deux, phases du swing (adresse, sommet, impact, finish) et contrôles : tempo, tête, angle du dos, bassin, bras avant, genou arrière.
4. **Lecteur** : ralenti, image par image, sauts aux phases, tracé de la balle et squelette superposés, résultats.

Toutes les mesures sont des **estimations** (une seule caméra, pas de radar) : utiles pour suivre une progression, pas comme un launch monitor.

Un **diagnostic caméra** reste accessible depuis l'accueil.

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

| Dossier | Rôle |
|---|---|
| `capture/` | Session ralenti Camera2 + encodeur + tampon circulaire (`HighSpeedRecorder`), détection de l'impact au micro (`ImpactDetector`), écran de capture |
| `analysis/` | Décodage image par image (`FrameDecoder`), balle (`BallTracker`), vol (`FlightModel`), corps (`PoseAnalyzer`), file d'analyse (`Analyzer`) |
| `data/` | Réglages, métadonnées des clips, résultats d'analyse (JSON à côté de chaque MP4) |
| `ui/` | Accueil, lecteur, diagnostic |
| `diag/` | Diagnostic caméra |

Le modèle `pose_landmarker_full.task` (MediaPipe, Apache 2.0) est dans `app/src/main/assets/`.
