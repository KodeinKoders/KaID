
# KaID · Spécifications fonctionnelles
2026-12-19 · Salomon BRYS
## Contexte et périmètre
KaID (Kodein Agentic Image Development) est une application de bureau qui génère et retouche des images avec les API Nano Banana de Google, organisées en arbre de discussions où chaque nœud garde l’historique d’une suite de retouches.
Elle est écrite en Kotlin avec Compose Desktop et JetBrains Jewel, sur le même socle visuel que KaSH et KaTTY (barre de titre macOS, thème Int UI sombre par défaut, thème clair disponible).
Fonctions couvertes, selon le modèle choisi :
- 
génération d’images à partir d’un prompt, de 1 à 4 en parallèle
- 
retouche par variation d’une image existante
- 
édition avec un masque binaire, avec plusieurs sélections
- 
décomposition d’une image en couches
- 
segmentation d’objets
- 
upscaling
- 
affichage des pensées du modèle (include_thoughts)
Le design correspondant est le canvas KaID · Kodein Agentic Image Development. Ce document décrit le comportement attendu tel que le design le montre. Les capacités exactes de chaque modèle sont à vérifier auprès de la documentation Google (section Hypothèses).
## Concepts et vocabulaire
Un projet contient plusieurs discussions ; chaque discussion est un arbre dont la racine est une conversation et dont les autres nœuds sont des bandes d’images.
 | 
Terme | 
Définition
 | 
Projet | 
Un dossier sur disque. Il contient l’arbre de toutes ses discussions et leurs images.
 | 
Discussion | 
Une racine (le root) et tous ses nœuds descendants. Elle est affichée dans l’arbre latéral.
 | 
Root | 
Nœud racine d’une discussion. C’est une conversation qui alterne prompts et images créées de zéro, pas une bande.
 | 
Tour | 
Un prompt du root et les 1 à 4 images qu’il a produites en parallèle.
 | 
Bande | 
Un nœud non-root : une suite ordonnée d’images, comme une pellicule de cinéma. Il ne s’agit pas d’une animation.
 | 
Image | 
Un élément d’une bande. La première est le point de départ, les suivantes sont ses retouches successives.
 | 
Version | 
Une des 2 à 4 variantes d’une même image, obtenues en lançant une retouche plusieurs fois en parallèle.
 | 
Branche | 
Un nœud enfant, accroché à la dernière image d’une bande (ou à une image choisie du root).
 | 
Coupe | 
Opération qui sépare une bande en deux nœuds lorsqu’on repart d’une image intermédiaire.
Un nœud affiche son nom, son modèle Nano Banana et son origine, par exemple « image 4 » pour un nœud issu de la quatrième image de son parent.
## Premier lancement, clé d’API et réglages
KaID ne s’utilise pas sans clé d’API Gemini : l’écran d’accueil la demande avant tout le reste.
### Premier lancement
- 
L’écran de bienvenue explique que KaID appelle les modèles Nano Banana et lui demande une clé d’API Gemini.
- 
Un bouton « Tester la clé » vérifie la clé et liste les modèles accessibles avec elle.
- 
Un lien mène à Google AI Studio pour obtenir une clé.
- 
La clé reste sur l’ordinateur, dans le trousseau du système, jamais dans le fichier du projet.
- 
Le bouton « Commencer » ouvre l’application.
### Réglages
La fenêtre de réglages compte cinq sections.
 | 
Section | 
Contenu
 | 
Clé d’API | 
Voir la clé masquée, saisir une nouvelle clé, la tester, la supprimer, ouvrir la gestion des clés dans Google AI Studio. Le résultat du test indique combien de modèles sont accessibles.
 | 
Modèles | 
Modèle proposé par défaut pour une nouvelle discussion. Les actions qu’un modèle ne gère pas sont grisées dans l’interface.
 | 
Pensées et contexte | 
Affichage des pensées du modèle, et contexte envoyé pour les nœuds enfants (historique de la branche).
 | 
Apparence | 
Thème sombre ou clair.
 | 
Stockage | 
Dossier des projets (par défaut ~/Pictures/KaID), avec les actions « Changer… » et « Ouvrir ».
Le modèle et ses paramètres ne sont pas des réglages globaux : ils se choisissent à chaque génération (section suivante).
## Modèles et paramètres de génération
Le modèle et ses paramètres se choisissent à chaque génération, dans le panneau de droite de la fenêtre principale et dans la fenêtre « Nouvelle discussion ». Les options et les outils qu’un modèle ne gère pas sont grisés, avec une info-bulle qui nomme le modèle requis.
### Capacités par modèle
 | 
Modèle | 
Résolutions | 
thinking_level | 
Fond transparent | 
Outils
 | 
Nano Banana 3 | 
1K, 2K, 4K, 8K | 
minimal, medium, high | 
Oui (PNG RGBA) | 
Variation, masque, couches, segmentation, upscaling
 | 
Nano Banana 2.1 | 
1K, 2K, 4K | 
minimal, medium, high | 
Non | 
Variation, masque
 | 
Nano Banana 2 Lite | 
1K | 
minimal, high | 
Non | 
Variation, masque
Si le modèle change et que la valeur courante n’existe plus pour le nouveau (par exemple 8K), l’application retient la première valeur disponible.
### Paramètres d’un appel
- 
Prompt : le texte de la demande.
- 
Modèle : l’un des trois ci-dessus.
- 
Format : 1:1, 3:2, 4:3, 16:9, 9:16 ou 21:9.
- 
Résolution (image_size) : selon le modèle.
- 
Niveau de réflexion (thinking_level) : selon le modèle.
- 
Afficher les pensées (include_thoughts) : résumés de réflexion, voir la section sur les pensées.
- 
Fond transparent : Nano Banana 3 uniquement, sortie PNG RGBA.
- 
Images de référence : par glisser-déposer ou parcourir, 3 sur 14 au maximum dans le design. Le plafond dépend du modèle.
- 
Nombre d’images ou de versions en parallèle : de 1 à 4 (sections sur le root et sur les versions).
La fenêtre « Nouvelle discussion » affiche aussi un aperçu de l’appel : le corps de la requête tel qu’il sera envoyé, avec la mention du nombre d’appels indépendants lancés en parallèle.
## Fenêtre principale
La fenêtre principale se compose de trois zones : l’arbre à gauche, le viewer au centre, le panneau de paramètres à droite. La barre de titre affiche le nom du projet et porte le bouton de thème et l’accès aux réglages.
### Arbre latéral
- 
Une ligne par discussion (le root), repliable, puis ses nœuds enfants indentés selon leur profondeur.
- 
Chaque ligne montre une miniature, le nom du nœud, son type (Génération, Variation, Segmentation, Upscaling…), son modèle et son origine (« ↳ image 4 »). Un nœud qui contient des versions ou plusieurs images est représenté par une miniature empilée.
- 
Le bouton « + » en tête crée une nouvelle discussion.
- 
Le pied de l’arbre résume le projet : nombre de discussions, de bandes et d’images.
### Viewer
- 
Une barre d’actions sur l’image affichée : Variation, Éditer avec un masque, Couches, Segmenter, Upscaler. Le format, la résolution et le modèle sont rappelés à côté.
- 
L’image affichée, avec son rang (« Image 3 sur 3 ») et, s’il y a des versions, la version affichée. Un nœud de segmentation propose « Afficher la segmentation ».
- 
Pour une bande : la pellicule sous l’image (section sur les bandes). Pour le root : la conversation à la place de l’image seule (section sur le root).
- 
En bas, le composer : une pastille indique de quelle image part la demande, puis le champ de prompt et le bouton d’action, dont le libellé dépend du cas.
### Panneau de droite
Trois onglets : Paramètres (modèle, format, résolution, niveau de réflexion, pensées, fond transparent), Pensées (résumés du modèle pour le nœud) et Infos (type, modèle, prompt, nombre d’images, branches).
### Menu d’un nœud
Le clic droit sur un nœud ouvre un menu :
- 
Créer une variation (Entrée)
- 
Éditer avec un masque… (M)
- 
Décomposer en couches, Segmenter les objets, Upscaler : grisés si le modèle n’est pas Nano Banana 3
- 
Dupliquer la branche
- 
Renommer (F2)
- 
Exporter l’image…
- 
Copier le prompt
- 
Supprimer le nœud et ses enfants, en rouge
Le vocabulaire de ce menu n’est pas encore aligné sur les bandes et les versions dans le design (voir les questions ouvertes).
## Le root : une discussion
Le root se comporte comme une conversation : il alterne des prompts et des images créées de zéro, et ne s’affiche jamais comme une bande. Comme il ne part d’aucune image, on peut y changer de prompt sans créer de nœud enfant.
### Affichage
- 
Chaque tour montre une bulle de prompt, avec le modèle, le format, la résolution et le nombre d’images en parallèle, puis ses images dans une grille.
- 
Les images d’un tour se répartissent sur une grille de 12 colonnes : 1 ou 2 images en demi-largeur, 3 images par tiers, 4 images par quart.
- 
Une image encore en calcul apparaît comme une carte de chargement. Les autres s’affichent dès qu’elles arrivent.
- 
Une image se sélectionne et s’agrandit dans une vue plein cadre (« Agrandir »).
- 
Si une image a des enfants, sa carte porte un badge avec leur nombre.
### Reprompter, de zéro
C’est le mode par défaut du composer. Un nouveau prompt ajoute un tour à la conversation, sans créer de nœud.
- 
Le champ « Images en parallèle » propose 1, 2, 3 ou 4.
- 
Avec N images, KaID lance N appels indépendants, en parallèle, avec le même prompt et les mêmes paramètres. Chaque appel renvoie une image.
- 
Chaque appel est indépendant et sans contexte : seul le prompt compte, pas les images précédentes de la conversation.
- 
Le bouton indique le nombre d’images, par exemple « Générer 3 images ».
### Partir de cette image
Un contrôle segmenté bascule le composer en mode « Partir de cette image ». Dès qu’une action part d’une image du root, un nœud enfant est créé.
- 
Les actions concernées sont la variation, l’édition avec un masque, les couches, la segmentation et l’upscaling.
- 
L’enfant est accroché à cette image précise. La conversation du root ne change pas.
- 
Il n’y a ni coupe ni règle des zéro ou deux enfants sous un root : une image du root peut n’avoir qu’un seul enfant.
- 
Le contexte envoyé au modèle se limite à l’image choisie et à son prompt.
- 
La retouche peut être lancée en 1 à 4 versions parallèles (section sur les versions). Le bouton devient par exemple « Créer un nœud enfant · 3 versions ».
## Les bandes
Tout nœud sauf le root est une bande : retoucher une image ajoute une image à la même bande plutôt que de creuser l’arbre d’un cran, et toutes les images restent accessibles pour repartir en arrière.
Exemple : l’utilisateur ajoute une mouette, puis une lune. La lune est une image de plus dans la bande de la mouette, pas un nœud enfant.
Le root (à gauche) est une conversation. Partir de son image 3 crée la bande A. La dernière image de A a deux enfants, les bandes B et C.
### Règles
- 
Un nœud est une bande : une suite ordonnée d’images. La première est le point de départ, les suivantes sont ses retouches successives. Le root fait exception.
- 
Seule la dernière image porte des enfants. Les images intermédiaires servent de points de reprise. Le root fait exception.
- 
Zéro enfant, ou au moins deux. Un nœud n’a jamais exactement un enfant : ce serait une bande déguisée. Le root fait exception.
- 
Retoucher la dernière image d’une bande sans enfants ajoute une image à la bande. C’est le cas courant : variation, édition avec masque, upscaling. Le bouton s’appelle « Générer ».
- 
Partir d’une image intermédiaire coupe la bande. Les images qui suivent l’image choisie deviennent un nœud, et la nouvelle image devient un nœud frère de celui-ci. La bande d’origine s’arrête à l’image choisie. Le bouton s’appelle « Couper et générer » et une note à fond ambre annonce la coupe avant l’action.
- 
Partir de la dernière image d’une bande qui a déjà des enfants crée un enfant de plus, frère des précédents. Le bouton s’appelle « Créer une branche ».
- 
Les couches et la segmentation créent plusieurs nœuds enfants. Si le résultat ne contient qu’une seule image, elle est ajoutée à la bande, pour respecter la règle des zéro ou deux enfants.
- 
Supprimer une branche peut fusionner deux bandes. Si le parent n’a plus qu’un enfant, la bande de cet enfant est rattachée à la fin de celle du parent. Sous un root, l’enfant reste un nœud.
- 
Le contexte envoyé au modèle suit la branche : les images des bandes ancêtres, puis celles de la bande jusqu’à l’image choisie.
### La pellicule
La pellicule affiche toutes les images de la bande, comme une bande de film avec ses perforations.
- 
Chaque image est une vignette numérotée et titrée. Cliquer l’affiche dans le viewer.
- 
Un emplacement en pointillés « + image N », en fin de bande, indique où la prochaine retouche viendra.
- 
Quand l’image choisie n’est pas la dernière, un marqueur en forme de ciseaux montre l’endroit de la coupe.
- 
Un en-tête rappelle le nom de la bande, son nombre d’images et son nombre de branches.
## Les versions d’une image
Une retouche peut être lancée 2, 3 ou 4 fois en parallèle (par exemple « ajouter une mouette »). Chaque image d’une pellicule existe alors en plusieurs versions, nommées A, B, C et D.
### Lancer des versions
- 
Le composer propose « Versions en parallèle » de 1 à 4, pour toute retouche d’une bande et pour la création d’un enfant depuis le root. Le bouton l’indique, par exemple « Générer · 3 versions ».
- 
L’éditeur de masque propose le même choix, et son bouton devient « Appliquer · 3 versions ».
- 
Comme pour le root, ce sont N appels indépendants, lancés en parallèle avec le même prompt et le même contexte. Une version encore en calcul est indiquée par une roue.
### Quelle version s’affiche
- 
La pellicule n’affiche qu’une version par image : celle dont la bande continue, la version retenue. Tant qu’aucune n’a de suite, c’est la première.
- 
La vignette d’une image qui a plusieurs versions est empilée et porte un badge « ×N ».
- 
Sous la pellicule, une rangée de miniatures A, B, C permet de consulter chaque version dans le viewer. La version retenue porte la pastille « suite ».
- 
Les versions non retenues restent consultables.
### Prolonger une version
Partir d’une version, c’est partir de cette image comme dans la section sur les bandes, avec ce résultat :
 | 
Version affichée | 
Bouton | 
Résultat
 | 
N’importe laquelle, sur la dernière image d’une bande sans enfants | 
« Générer » | 
La version devient la version retenue de l’image. La nouvelle image est ajoutée à la bande.
 | 
La version retenue, sur une image qui a déjà une suite | 
« Couper et générer » ou « Créer une branche » | 
Règles 5 et 6 de la section sur les bandes.
 | 
Une autre version que la version retenue, sur une image qui a déjà une suite | 
« Créer une branche sœur » | 
La bande est coupée avant cette image. Les deux versions deviennent la première image de deux nœuds frères, enfants de l’image précédente de la bande (ou du nœud parent si c’était la première image).
Dans le dernier cas, une note à fond ambre l’annonce avant l’action : « Cette version n’est pas celle de la suite de la bande. Générer coupe la bande avant l’image k… ».
En résumé : tant qu’une seule version a une suite, la bande reste une bande. Dès que deux versions ont chacune une suite, elles deviennent des nœuds frères, de parent l’image précédente.
## Outils sur une image
Cinq actions partent d’une image, depuis la barre d’actions du viewer ou le menu du nœud. La variation et l’édition avec masque sont disponibles pour les trois modèles ; les trois autres demandent Nano Banana 3.
### Variation
Un prompt appliqué à l’image choisie produit une nouvelle image, qui prolonge la bande ou crée une branche selon les règles des bandes.
### Édition avec un masque
L’éditeur s’ouvre en fenêtre au-dessus de l’application. Il sert à désigner, avec une ou plusieurs sélections, la zone que le modèle peut modifier.
- 
Outils de sélection : pinceau, gomme, rectangle, ellipse, lasso, et « clic sur un objet » (segmentation par IA). Il n’y a pas de baguette magique.
- 
Pinceau : taille en pixels et dureté en pourcentage.
- 
Opérations : ajouter ou soustraire à la sélection, inverser la sélection, tout effacer, annuler et rétablir.
- 
Sélections multiples : chaque sélection a sa couleur et peut être masquée ou réaffichée. Elles sont réunies dans un seul masque.
- 
Deux vues : « Image et masque » (sélections colorées sur l’image) et « Masque binaire » (ce que le modèle reçoit).
- 
Masque envoyé : un PNG sans perte, aux dimensions exactes de l’image. Blanc : zone modifiée. Noir : zone conservée.
- 
Image de base : opaque, de préférence sous la limite de 2K. Un avertissement s’affiche au-delà.
- 
Prompt : « Que faut-il changer dans la zone ? », puis « Appliquer » (avec le choix du nombre de versions) ou « Annuler ».
- 
Zoom, et déplacement par Espace plus glisser.
### Segmentation d’objets
Nano Banana 3 détecte les objets de l’image. Chaque objet devient un détourage PNG RGBA sur fond transparent. Le résultat s’affiche en surcouche sur l’image, avec le bouton « Afficher la segmentation ». Une action « Utiliser comme masque » envoie un objet vers l’éditeur de masque.
Pour une scène chargée, l’utilisateur peut entourer ou pointer l’objet voulu avec une boîte ou une flèche rouge : le modèle s’en sert comme repère.
### Décomposition en couches
Nano Banana 3 décompose l’image en un fond et plusieurs couches RGBA pleine taille, de 3 à 6 au total. Le panneau de résultat propose de créer les couches comme nœuds enfants et d’exporter en SVG en couches.
### Upscaling
Nano Banana 3 agrandit l’image sans prompt, jusqu’en 8K. Le panneau de résultat montre l’avant et l’après, avec un comparateur, et demande la taille cible avant de créer l’image agrandie.
## Pensées, contexte et stockage
### Pensées du modèle
- 
Avec l’option « Afficher les pensées » (include_thoughts), les résumés de réflexion du modèle sont récupérés avec l’image.
- 
Ils s’affichent dans l’onglet « Pensées » du nœud, dans le panneau de droite.
- 
Pendant une génération, ils apparaissent en direct dans le panneau de génération, avec le chrono et un bouton « Annuler ».
- 
Le nœud en cours de création est déjà visible dans l’arbre.
### Contexte envoyé au modèle
- 
Pour un nœud enfant, le contexte est l’historique de la branche : les images des bandes ancêtres, puis celles de la bande jusqu’à l’image choisie, avec les pensées.
- 
Pour une image du root, le contexte se limite à son prompt.
- 
Les versions d’une image partagent le même contexte.
### Stockage
- 
Un projet est un dossier sur disque. Il contient un fichier project.json pour l’arbre (discussions, tours, bandes, versions, paramètres, pensées) et les images en PNG.
- 
Le dossier racine des projets est réglable (~/Pictures/KaID par défaut).
- 
La clé d’API n’est jamais dans le dossier du projet : elle reste dans le trousseau du système.
## États, erreurs et accessibilité
### Génération en cours
Un panneau indique le modèle (« Nano Banana 3 réfléchit et dessine… »), un chrono et un bouton « Annuler ». Les pensées s’affichent en direct. Le futur nœud ou la future image est déjà dans l’arbre, en chargement.
### Erreurs et avertissements
 | 
Cas | 
Message | 
Action proposée
 | 
Clé d’API refusée | 
Google a rejeté la clé enregistrée : elle a peut-être été révoquée ou appartient à un projet désactivé. | 
Ouvrir les réglages
 | 
Limite de requêtes atteinte | 
Trop de générations en peu de temps. KaID peut relancer l’appel automatiquement. | 
Réessayer dans 30 s
 | 
Image non générée | 
Le modèle n’a pas renvoyé d’image pour ce prompt (filtre de sécurité). | 
Modifier le prompt
 | 
Hors ligne | 
Impossible de joindre l’API Gemini. Les nœuds existants restent consultables. | 
Réessayer
### Accessibilité
- 
Les contrôles à choix (modèle, format, nombre de versions, mode du root) sont des groupes de boutons radio, utilisables au clavier.
- 
La conversation du root est un journal (role=log) et la pellicule une liste d’options sélectionnables.
- 
Raccourcis du menu de nœud : Entrée (variation), M (masque), F2 (renommer), ⌘E (exporter), ⌫ (supprimer).
- 
Deux thèmes sont prévus, sombre par défaut et clair, basés sur les couleurs Jewel.
## Hypothèses à vérifier et questions ouvertes
### Hypothèses à vérifier
Ces points viennent de la documentation Google consultée pendant la conception, en partie déduite. Aucun n’a été testé contre l’API.
- 
Les identifiants de modèle (gemini-nano-banana-3, gemini-nano-banana-2.1, gemini-3.1-flash-lite-image) et la matrice de capacités par modèle, notamment les résolutions maximales.
- 
La segmentation d’objets, la décomposition en couches et l’upscaling propres à Nano Banana 3.
- 
Le format du masque : blanc pour la zone modifiée, PNG sans perte, image de base opaque de 2K au plus.
- 
Le plafond d’images de référence par modèle.
- 
Le parallèle : N appels d’une image chacun, et non un appel qui renverrait N images.
### Décisions à confirmer
- 
Un root peut avoir un seul enfant, car la règle des zéro ou deux enfants ne s’y applique pas.
- 
Les versions non retenues d’une image restent consultables sans limite de durée. Doit-on pouvoir en supprimer une, ou les retirer quand une autre est prolongée ?
- 
Si un lot de N appels parallèles en échoue un, les autres sont conservés et l’image en erreur propose de réessayer. Ce comportement n’est pas encore dessiné.
- 
Le coût et les quotas : un lot de 4 versions envoie 4 appels d’un coup, ce qui peut déclencher la limite de requêtes.
### Écarts connus du design
- 
Le panneau de résultats parle encore de « créer N nœuds enfants » pour les couches, et de « créer le nœud Upscale ». Selon les règles des bandes, l’upscaling ajoute une image à la bande.
- 
La segmentation s’affiche en surcouche dans le panneau de résultats, alors que la règle 7 des bandes la compte parmi les actions qui créent des nœuds enfants. Il faut trancher.
- 
Le menu de nœud (dupliquer la branche, supprimer le nœud et ses enfants) ne distingue pas encore une image, une version et une bande.