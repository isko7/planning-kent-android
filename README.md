# KENT Planning pour Android

Le [planning KENT](https://github.com/isko7/planning-kent) en plein écran, sans
se reconnecter, et ses widgets pour l'écran d'accueil : mois, semaine, missions
à venir, prochaine mission, recherche de vol, vols à suivre, à vérifier,
raccourcis. Un chauffeur n'y voit que ses missions. Le thème (automatique, clair
ou sombre) et l'opacité du fond se règlent pour tous les widgets dans les
réglages de l'appli, ou pour un seul par un appui long dessus (Android 12 et
plus) ; ils se choisissent aussi en posant un widget. Dans les calendriers, une
mission touchée ouvre sa fiche ; ailleurs, le site s'ouvre dans la même vue.

L'appli n'est pas sur le Play Store : l'APK est publié dans les *Releases* de ce
dépôt, qui doit être **public** pour que les téléphones le téléchargent. Elle se
met ensuite à jour elle-même.

## Code

Kotlin, sans autre dépendance qu'`androidx.core`, dans
`app/src/main/java/com/kenttransports/planning/` :

- `StartActivity` : le site, la connexion, les PDF (ouverts dans l'appli du
  téléphone), les pièces jointes ; `Screens` : réglages, recherche de vol ;
- `Widgets`, `Grid`, `Lists` : dessin des widgets ; `Look` : leurs couleurs et
  leur opacité, à compléter pour tout nouveau texte ; `Fetch`, `Refresh`,
  `Store` : lecture horaire, redessin, données gardées, effacées à la
  déconnexion ; `Planning` : missions reçues ;
- `FlightApps` : Flightradar24 et Paris Aéroport, dans leur appli si elle est
  installée ; `Update` : mises à jour.

Les missions viennent du site (`app/widgets.py` et `app/routes/widgets.py` de
`planning-kent`) avec un jeton propre aux widgets, qui n'ouvre pas de session.
Changer ce que renvoie `/appli/widgets.json` demande de regarder les deux dépôts.

## Première publication

Une seule fois :

1. Sur un Mac, créer la clé de signature et enregistrer les deux secrets GitHub
   (`ANDROID_KEYSTORE`, `ANDROID_KEYSTORE_PASSWORD`) en suivant le script :

   ```bash
   bash outils/creer-cle.sh
   ```

2. Reporter l'empreinte affichée (elle n'est pas secrète) dans
   `ANDROID_CERT_SHA256`, `app/config.py` de `planning-kent`.
3. Lancer *Actions → Android → Run workflow* sur `main`.

Ensuite, chaque changement poussé sur `main` est testé puis publié
(`.github/workflows/android.yml`), et proposé aux téléphones dans la journée.

L'identifiant `com.kenttransports.planning` et la clé ne doivent jamais changer.
Garder une copie de la clé : sans elle, il faudrait désinstaller l'appli sur
chaque téléphone.

## En local

Java 17 ou plus, SDK Android 36 :

```bash
./gradlew testDebugUnitTest lintRelease
```

Les tests dessinent chaque widget dans `app/build/rendu/`, avec des données
inventées.
