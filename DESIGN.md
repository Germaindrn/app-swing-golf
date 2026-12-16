# DESIGN.md — SwingLog (nom provisoire)

Appli mobile qui enregistre et analyse les swings de golf.
Lire ce fichier EN ENTIER avant toute création ou modification d'UI.
Ne jamais inventer de couleur, police, espacement ou rayon hors de ce fichier.

## 0. Exceptions validées

- **Liquid glass sur la vidéo (demandé le 16/12/2026).** Sur les écrans vidéo (Enregistrer, Revue, Comparer),
  les contrôles posés sur l'image utilisent un verre liquide (flou + réfraction des bords + reflet fin)
  à la place du scrim uni. Cela prime sur l'interdit 2.10 et sur « sans fond ni bordure » en 4.1, pour ces seuls contrôles.
  - Le verre est teinté avec la couleur de scrim pour garder un contraste texte ≥ 4,5:1.
  - Caméra : le fond du verre est échantillonné à 30 i/s (une image sur 8 à 240 i/s), jamais à la cadence capteur.
  - Sans GPU compatible (Android < 13) : repli sur le scrim uni.
  - Jamais de verre sur les écrans clairs (Historique, réglages) : là, la règle 2.10 s'applique.
- **Mode sombre selon le thème de l'appareil (demandé le 16/12/2026).** Le clair reste le mode par défaut ;
  quand le système est en sombre, les neutres et les statuts passent sur la palette sombre ci-dessous (§3).
  L'accent, video-bg, scrim et tout ce qui est posé sur la vidéo ne changent pas.

## 1. Identité

- Outil d'entraînement précis, pas un réseau social.
- Usage 1 : dehors (plein soleil, gants, une main). Usage 2 : à la maison, analyse au calme.
- Mots-clés : précis, net, lumineux, calme.
- À éviter : néon, dark mode tech, vert gazon plein écran, balle/drapeau/tee en décoration partout.
- Langue de l'UI : français. Séparateur décimal : virgule.

## 2. Interdits absolus

1. Pas d'indigo/violet (#6366f1, #8b5cf6, #7c3aed) ni de dégradé violet-bleu.
2. Pas de dégradé sur du texte. Pas de dégradé de fond décoratif.
3. Pas de noir pur (#000) ni de blanc pur (#FFF) pour le texte et les fonds d'UI.
4. Pas de Inter, Roboto, Arial, Open Sans, ni Space Grotesk.
5. Pas d'emoji dans l'UI (ni comme icône, ni dans les titres, ni dans les boutons).
6. Pas de cartes imbriquées. Pas de carte autour d'un simple texte.
7. Pas de grille de 3 blocs identiques (même taille, même icône, même structure).
8. Pas d'icône au-dessus de chaque titre. Pas d'icône dans une pastille pâle.
9. Pas de bande colorée à gauche d'un bloc (sauf statut ou sélection).
10. Pas de glassmorphism, pas de glow, pas de blobs ni d'illustrations 3D génériques. (Voir exception 0.)
11. Pas de rebond ni d'effet élastique. Pas de parallaxe.
12. Pas de modale par défaut : préférer bottom sheet, panneau inline ou nouvel écran.
13. Pas de lorem ipsum, "John Doe", "Acme", ni de chiffres ronds inventés.
14. Pas de mots creux : "révolutionnaire", "boostez", "libérez", "optimisez votre jeu".
15. Pas de texte centré sur plus de 2 lignes. Pas d'écran entièrement centré.

## 3. Tokens

### Couleurs (mode clair par défaut)

| Token | Valeur | Usage |
|---|---|---|
| bg | #F6F5F2 | Fond d'écran |
| surface | #FCFBF9 | Feuilles, champs |
| ink | #232420 | Texte principal |
| ink-2 | #4A4C46 | Texte secondaire |
| ink-3 | #6B6D65 | Légendes (ratio ≥ 4,5:1 sur bg) |
| line | #E3E1DB | Séparateurs 1 px |
| accent | #C8431D | UNIQUE accent : action principale, élément actif |
| accent-pressed | #A93713 | État appuyé |
| on-accent | #FCFBF9 | Texte sur accent |
| video-bg | #141512 | Fond UNIQUEMENT sur les écrans vidéo (enregistrement, revue) |
| scrim | rgba(20,21,18,0.6) | Fond uni sous texte/contrôles posés sur vidéo |
| ok | #2F7D4F | Statut sémantique uniquement |
| warn | #B7791F | Statut sémantique uniquement |
| error | #B3261E | Erreur système uniquement |

#### Palette sombre (thème sombre de l'appareil)

| Token | Valeur | Contraste sur bg |
|---|---|---|
| bg | #141512 | — |
| surface | #1D1E1A | — |
| ink | #F6F5F2 | 16,8:1 |
| ink-2 | #C9C7C0 | 10,8:1 |
| ink-3 | #9C9E95 | 6,8:1 |
| line | #34352F | séparateur |
| ok | #5DB07E | 7,0:1 |
| warn | #D49A3C | 7,4:1 |
| error | #E8675D | 5,7:1 |

Inchangés en sombre : accent, accent-pressed, on-accent (4,75:1 sur accent), video-bg, scrim.
Texte et icônes sur la vidéo : surface claire #FCFBF9 dans les deux modes.

Règles :
- Un seul accent. Tout le reste est en neutres.
- ok / warn / error ne servent qu'à indiquer un écart mesuré ou un état système. Jamais décoratifs.
- L'accent n'est jamais utilisé en fond de grande surface, bordure ou badge.
- warn (#B7791F) ne tient que 3,3:1 sur bg clair : il colore les grands chiffres (≥ 24 px, seuil 3:1) et les pastilles,
  jamais un petit texte. Un écart en petit texte = pastille warn de 8 + mot en ink-2 (composant StatusNote).
- Contraste texte ≥ 4,5:1, y compris sur la vidéo (utiliser scrim).

### Typographie

- Titres/chiffres : Bricolage Grotesque, poids 600.
- Texte/UI : Instrument Sans, poids 400 / 500 / 600.
- Chiffres qui changent (timer, tempo, angles) : toujours tabular-nums.

| Niveau | Taille / interligne | Police, poids |
|---|---|---|
| metric | 48 / 52 | Bricolage 600 |
| unit | 24 / 28 | Bricolage 500, ink-2 |
| headline | 28 / 34 | Bricolage 600 |
| title | 20 / 26 | Instrument Sans 600 |
| body | 16 / 24 | Instrument Sans 400 |
| label | 12 / 16, MAJUSCULES, letter-spacing 0,04em | Instrument Sans 600 |

- Taille minimale du texte : 12 px (labels en majuscules uniquement). Le reste ≥ 16 px.
- Max 4 niveaux visibles sur un écran. Hiérarchie par poids et espace, pas seulement par taille.
- Phrases en casse normale. Majuscules uniquement pour les labels courts.
- Chiffre + unité : chiffre 48 px, unité 24 px, alignés sur la ligne de base.

### Espacement (grille 8 px)

Valeurs autorisées : 8, 16, 24, 32, 48, 64.
- Entre éléments d'un même groupe : 8 ou 16.
- Entre groupes : 32 minimum.
- Marges d'écran : 24.
- Varier les écarts entre sections (ex. 48 après l'en-tête, 32 ensuite), jamais un pas uniforme partout.

### Rayons

- Champs : 8.
- Vignettes vidéo et feuilles : 12.
- Boutons et pastilles : 9999.
- Rayon imbriqué : intérieur = extérieur − padding.

### Ombres

- Par défaut : aucune. Séparation par espace et lignes 1 px (line).
- Seule exception, bottom sheet : 0 -1px 3px rgba(35,36,32,0.08).

### Mouvement

- Actions courantes : 120 ms. Transitions d'écran/sheet : 240 ms.
- Easing : cubic-bezier(0.4, 0, 0.2, 1). Pas de linear, pas de bounce.
- N'animer que transform et opacity.
- Un seul moment fort dans toute l'appli : le bouton d'enregistrement qui passe de disque à carré arrondi.
- Respecter "réduire les animations" du système.

### Icônes

- Une seule bibliothèque : Lucide, trait 1,75 px, taille 24.
- Jamais d'icône sans nécessité : si le texte suffit, pas d'icône.

### Cibles tactiles

- Minimum 48 × 48 px, 56 px pour les actions clés (usage avec gants), 8 px d'écart minimum entre deux cibles.
- Aucune action importante uniquement par geste.

## 4. Écrans

### 4.1 Enregistrer

- Caméra plein écran, fond video-bg. Portrait et paysage.
- Un seul point focal : le bouton d'enregistrement (disque accent 72 px, en bas au centre en portrait ; à droite en paysage).
- Autres contrôles en secondaire, sans fond ni bordure : retourner caméra, grille de repère, cadence d'images (60 / 120 / 240 i/s), retour.
- Repères d'alignement : lignes blanches 1,5 px, opacité 60 %. Pas de couleur, pas d'animation.
- Pendant l'enregistrement : timer en tabular-nums sur scrim, les autres contrôles disparaissent (opacité, 120 ms).
- Après le swing : miniature de la dernière prise en bas à gauche, 48 px, rayon 12, ouvre la revue.
- Pas de tutoriel en modale. Une phrase d'aide maximum, affichée une seule fois.

### 4.2 Revue du swing

- Vidéo en haut, fond video-bg, ratio réel de la prise.
- Timeline sous la vidéo : barre 4 px, curseur 24 px, repères des phases : Adresse, Montée, Sommet, Impact, Finish (labels en majuscules 12 px, repère = trait 1 px, pas d'icône).
- Contrôles : image précédente / lecture / image suivante, vitesse 0,25× / 0,5× / 1× (segmenté, une seule valeur active en accent).
- Outils de dessin dans une feuille inférieure : ligne, angle, cercle. Un outil actif à la fois. Trait blanc 1,5 px par défaut, accent pour l'élément sélectionné.
- Sous la vidéo, bloc de mesures SANS cartes : une colonne, séparateurs 1 px.
  - Tempo (rapport montée:descente) : valeur 48 px, ex. « 3,1 » avec unité « : 1 » en 24 px.
  - Durée du swing en secondes.
  - Angles dessinés par l'utilisateur.
- Afficher uniquement ce qui est réellement mesuré. Jamais de score inventé ni de note sur 100 sans méthode de calcul.
- Un écart par rapport à la cible = couleur de statut sur la valeur seule. Une valeur dans la cible reste en ink.
- Action principale unique : « Comparer ». Les autres actions (partager, supprimer) en texte simple.

### 4.3 Historique

- Liste groupée par séance (date en titre, nombre de swings en ink-3). Pas de cartes.
- Ligne = vignette 16:9 (rayon 12, 96 px de large) + club + heure + tempo. Séparateur 1 px entre lignes.
- Filtres : segmenté par club en haut. Pas de chips colorées.
- Gros plan visuel sur la séance la plus récente, les anciennes plus compactes (rythme, pas de répétition identique).
- Pas de graphique décoratif. Un graphique n'existe que s'il montre une vraie évolution (ex. tempo sur les 10 dernières séances), axes lisibles, une seule couleur (accent).

### 4.4 Comparer

- Deux vidéos côte à côte (paysage) ou l'une sur l'autre (portrait), lecture synchronisée par phase.
- Un seul curseur de timeline pour les deux. Vitesse commune.
- Sélection d'une prise de référence depuis l'historique via bottom sheet.
- Ne jamais déclarer « meilleur » ou « pire » : afficher les écarts mesurés seulement.

### 4.5 États vides, chargement, erreur

- Chargement : skeleton aux dimensions réelles de l'élément. Pas de spinner plein écran.
- Vide : une phrase concrète + une action. Ex. « Aucun swing enregistré. Posez le téléphone à hauteur de hanche, puis appuyez sur le bouton rouge. » Pas d'illustration générique.
- Erreur : ce qui s'est passé + quoi faire. Ex. « Stockage presque plein : 2 swings ne peuvent pas être enregistrés. Libérez de l'espace ou supprimez d'anciennes prises. »

## 5. Composants

### Bouton
- Primaire : fond accent, texte on-accent, pastille 9999, hauteur 56. UN SEUL par écran.
- Secondaire : fond transparent, bordure 1 px ink, texte ink.
- Tertiaire : texte seul, ink, souligné au toucher.
- États obligatoires : repos, appuyé (accent-pressed), focus (contour 2 px accent, décalage 2), désactivé (opacité 40 %), chargement (texte remplacé par un indicateur 20 px, largeur fixe).

### Champ de saisie
- Hauteur 56, rayon 8, bordure 1 px line, fond surface. Label au-dessus (label 12 px). Erreur : texte error sous le champ, jamais seul en couleur.

### Segmenté
- Fond bg, sélection en surface avec bordure 1 px ink. Pas d'accent, l'accent est réservé à l'action principale et au curseur actif.

### Bottom sheet
- Rayon haut 12, poignée 4 × 32, ombre unique définie plus haut, fermeture au glissement et via bouton explicite.

### Ligne de liste
- Hauteur min 72, séparateur 1 px line, toute la ligne est cliquable.

## 6. Contenu

- Phrases courtes. Un verbe d'action précis : « Enregistrer », « Comparer », « Supprimer la prise ».
- Chaque information apparaît une seule fois. Pas d'intro redondante sous un titre.
- Si retirer 30 % du texte améliore l'écran, continuer à retirer.
- Données d'exemple réalistes : « Driver · 14 mars · 7 swings », « Fer 7 · tempo 3,1 : 1 », « 2,37 s ». Jamais de chiffres ronds, jamais de noms génériques.
- Pas de ton motivationnel ni de félicitations automatiques.

## 7. Accessibilité

- Tout contrôle a un label lisible par lecteur d'écran, y compris les contrôles de la vidéo.
- Aucune information portée par la couleur seule (ajouter un texte ou une forme).
- Respecter la taille de police système jusqu'à 200 % sans perte de fonction.
- Aucune fonction retirée en paysage ou sur petit écran : adapter la mise en page.

## 8. Avant de livrer, vérifier

- [ ] Un seul bouton primaire par écran, un seul point focal.
- [ ] Aucune couleur, taille, espacement ou rayon hors tokens.
- [ ] Aucune carte qui n'est pas un conteneur d'interaction.
- [ ] Aucun interdit de la section 2.
- [ ] Les 5 états (repos, appuyé, focus, désactivé, chargement) existent pour chaque contrôle.
- [ ] Contraste ≥ 4,5:1, cibles ≥ 48 px.
- [ ] Données et textes réalistes, aucun placeholder.
- [ ] Capture d'écran de chaque écran regardée et comparée à ce fichier.
- [ ] Je peux justifier chaque choix par une raison propre à cette appli.
