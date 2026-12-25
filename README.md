# PatreonDL

App Android personnelle pour archiver le contenu Patreon auquel ton compte a déjà accès : connexion, liste de tes créateurs, un bouton DL par créateur.

## Installation

1. Télécharge l'APK de la [dernière release](https://github.com/OkilSaber/patreonDL/releases/latest) et installe-le. Pour le compiler toi-même : `gradlew :app:assembleDebug` (SDK Android 36, JDK 17 ou plus).
2. Connecte-toi **par email** dans l'app, puis choisis le dossier de destination au premier DL.

## Ce qui est téléchargé

```
<dossier choisi>/<Créateur>/
  posts/2026-10-14 - Titre (123456)/
    images/, attachments/, audio/, video/, links.txt
  shop/<Produit (id)>/
  rapport.txt
```

Images, pièces jointes, audio, vidéos Patreon (MP4 direct ou HLS converti en MP4 sans réencodage) et produits de boutique que tu as achetés. Relancer DL ne récupère que ce qui manque.

Les archives ZIP sont extraites à côté du fichier, dans un dossier du même nom. Les noms japonais (Shift-JIS) sont reconnus.

## Galerie

Touche un créateur pour voir tous ses médias. Touche une vignette pour les parcourir un par un en défilant verticalement. Un appui long sur une vignette ou le bouton de sélection du lecteur permet de choisir des médias, puis `Télécharger` les ajoute à la file. La galerie charge les posts au fil du défilement : `Tout sélectionner` ne porte que sur ce qui est déjà chargé. Le menu en haut à droite trie des plus récents aux plus anciens, ou l'inverse.

Une archive téléchargée apparaît comme un dossier à ouvrir, ou son contenu se mélange aux autres médias : c'est un réglage. Les aperçus viennent des fichiers déjà téléchargés, sinon d'un cache que tu peux vider dans les réglages.

## Mises à jour

À l'ouverture, au plus une fois par heure, l'app compare sa version à la dernière release GitHub. Le téléchargement peut être automatique (désactivé par défaut) ; Android demande toujours confirmation pour installer. L'APK est vérifié avec l'empreinte SHA-256 publiée par GitHub.

Pour publier une version : augmente `versionCode` et `versionName`, puis crée une release dont le tag est `v<versionName>`, avec l'APK signé par la même clé.

## Limites

- **Connexion Google :** Google refuse les connexions faites dans une WebView, et une app ne peut pas lire les cookies de ton navigateur. Il faut un mot de passe ou un code par email sur ton compte Patreon.
- **API non officielle :** l'app utilise l'API web de Patreon, qui peut changer sans préavis. Le code qui en dépend est dans `api/PatreonParser.kt` et `api/PatreonApi.kt`.
- **Vidéos protégées par DRM :** ignorées et notées dans `rapport.txt`.
- **Vidéos YouTube, Vimeo, etc. :** seul le lien est gardé, dans `links.txt`.
- **Texte des posts :** non conservé.
- **Posts verrouillés pour ton palier :** ignorés, notés dans le rapport et revérifiés au prochain DL.
- **Commentaires :** non téléchargés.
- **Archives :** seul le ZIP est extrait, sans mot de passe. Les RAR et 7z sont téléchargés tels quels.
- **Fichiers supprimés à la main :** l'app se souvient de ce qu'elle a déjà récupéré et ne les retélécharge pas. Pour tout reprendre, change de dossier dans les réglages.
- **Longs téléchargements :** Android limite ce type de tâche à environ 6 h par 24 h ; la file reprend ensuite là où elle en était.

Le cookie de session donne accès à tout ton compte : il est chiffré par le Keystore, exclu des sauvegardes, envoyé uniquement à patreon.com et effacé à la déconnexion. Garde tes archives pour ton usage personnel et vérifie que cet usage te convient au regard des conditions de Patreon et des créateurs.

## Tests

```bash
gradlew :app:testDebugUnitTest
```

Pour essayer l'app sans compte réel sur un émulateur, il y a un faux serveur :

```bash
node tools/fake-patreon/server.mjs <dossier contenant hls/, sample.mp4 et éventuellement update.apk>
gradlew :app:installDebug -PpatreonBaseUrl=http://10.0.2.2:8787 -PupdateBaseUrl=http://10.0.2.2:8787
```

## Crédits

Réécriture en Kotlin, sans reprise de code, à partir du fonctionnement observé dans [gallery-dl](https://github.com/mikf/gallery-dl) et [patreon-dl](https://github.com/patrickkfkan/patreon-dl). Police [Bricolage Grotesque](https://fonts.google.com/specimen/Bricolage+Grotesque) (SIL OFL).
