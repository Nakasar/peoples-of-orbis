# Les routes commerciales

<Infobox pending title="Routes commerciales" kind="Système">
<Info label="Qui">les villages dès le palier 1, les lieux-dits</Info>
<Info label="Quoi">importer et exporter des ressources, réunir des luxes</Info>
<Info label="Où">onglet Commerce du panneau du village</Info>
<Info label="Commande">/monde route</Info>
</Infobox>

Un village ne produit pas tout ce dont il a besoin. Les marchands de passage s'installent aussi sur sa [place du marché](marche.md), où l'on peut leur passer commande. Une **route commerciale** le relie à un voisin ou à un [lieu-dit](lieux-dits.md) : des caravanes y font l'aller et le retour, chargées de ce que chaque bout exporte.

## L'onglet Commerce

En haut, cinq tuiles résument le commerce du village : ses routes (prises sur ses places), la prochaine caravane, ce qui
lui manque, ses luxes pour le palier suivant, et vos faveurs. Chaque route est une carte : le partenaire, son niveau en
pastilles, si elle est **équilibrée** (ou le poids qui manque), une jauge de la caravane, puis ses cases en icônes. Le
bouton **...** montre son bilan et **Fermer la route**. À droite : ce dont le village manque, ce qu'on lui commande et
l'étal des importations ; en bas, le bandeau des neuf luxes.

Le sous-onglet **Registre** garde les 24 derniers événements du commerce du village (caravanes arrivées ou pillées,
manques, commandes, achats, routes), filtrables par sorte.

## Ouvrir une route

Dans l'onglet **Commerce** du panneau, la liste des partenaires possibles montre les villages de ses liaisons (jusqu'à 2400 blocs, pas rivaux) et les lieux-dits posés (sans embargo contre lui). Il faut être **Ami** du village, **Toléré** du partenaire, et verser **5 faveurs** du village.

Un village a autant de routes que son palier (1, 2 puis 3), plus une par niveau de sa [Halle marchande](emplacements.md#les-categories) ; un lieu-dit en accepte 2, ou 3 s'il est animé. Les villages en ouvrent aussi d'eux-mêmes, au conseil du matin, quand il leur reste une place.

## Les niveaux

| Niveau | Cases de chaque côté | Caravane | Pour y monter (5 faveurs) |
|---|---|---|---|
| I | 1 | tous les 3 jours | à l'ouverture |
| II | 2 | tous les 2 jours | route balisée de bout en bout, 8 caravanes arrivées, palier 2 des deux côtés |
| III | 3 | chaque jour | 20 caravanes arrivées, palier 3 d'un des deux, une auberge sur une liaison de plus de 400 blocs |

Trois caravanes perdues d'affilée font redescendre la route d'un niveau. Si les deux villages deviennent rivaux (ou si le lieu-dit les met sous embargo), la route est suspendue ; au bout de 14 jours, elle est rompue.

## Ce qui s'échange

Toute ressource s'échange, pas seulement les luxes. Cliquez sur une case **Envoie** ou **Reçoit** d'une route : une grille montre ce que l'expéditeur peut envoyer (avec le chargement par caravane et sa classe, filtrable par classe) et le poids envoyé et reçu par la route. Un clic pose la marchandise, **Laisser vide** vide la case. L'expéditeur peut envoyer :

- les lots et livraisons de ses [avant-postes de métier](avant-postes-de-metier.md) ;
- les spécialités de ses ateliers au niveau II et plus ;
- le tribut des lieux-dits qu'il tient ;
- le luxe de son terroir, dès le palier 1, tant que son bâtiment du terroir est debout ;
- ce que font ses ateliers d'artisanat de luxe ;
- tout ce qu'il importe déjà par une autre route (réexportation).

Les Kweebecs n'échangent aucun métal.

Chaque marchandise a une classe : **commune** (16, 24 puis 32 par chargement), **fine** (planches, lingots, outils, mets cuisinés... : 6, 9 puis 12) ou **luxe** (2, 3 puis 4). Les exportations d'un village doivent peser autant que ses importations (commune 1, fine 2, luxe 3) ; sinon, versez des faveurs au crédit de la route (une faveur vaut 3, ou 4 avec les Courtiers de la Halle marchande), faute de quoi la case la plus lourde reste à quai.

La caravane prend ses marchandises au dépôt ; si le dépôt est trop loin de tout joueur pour être chargé, elle part avec un chargement plein de sa production. À l'arrivée, tout va au **dépôt** : pour les chantiers, les ateliers et la réexportation.

## Accès et luxes

Une marchandise livrée donne au village **l'accès** à cette ressource pour 7 jours (10 avec les Entrepôts de la Halle marchande). L'**étal des importations** de l'onglet Commerce en vend un petit lot contre une faveur (rang Toléré).

Neuf ressources sont des **luxes** :

| Luxe | Terroir |
|---|---|
| Fruits azur | Kweebecs |
| Cuir épais | Trorks |
| Épices | Feran |
| Fromage | Renoncés |
| Cristaux pourpres | Slothians |
| Or, soie, poisson rare, tartes | aucun peuple |

Un luxe compte tant que le village y a accès ; celui de son terroir compte pour lui dès le palier 2 (il l'exporte dès le palier 1, ce qui permet au premier village d'un monde de trouver son luxe). Il en faut **1** pour le chantier du palier 2, **3** pour celui du palier 3 et **4** pour qu'un colon vienne. Chaque luxe en plus donne **+5 % d'essor** (+25 % au plus). Un village ne perd jamais son palier faute de luxes.

## Artisanat de luxe

Chaque peuple a un projet d'artisanat (terrains E1 à E3) qui transforme chaque matin un luxe importé en un luxe sans terroir, que le village peut exporter à son tour :

| Peuple | Atelier | Consomme | Produit |
|---|---|---|---|
| Kweebecs | Herboristerie | 1 épices | 2 tartes aux pommes |
| Trorks | Forge de guerre | 1 cristaux pourpres | 1 lingot d'or |
| Feran | Tissage | 1 fruits azur | 1 rouleau de soie |
| Renoncés | Fumoir | 1 épices | 2 poissons rares |
| Slothians | Taillerie | 1 cuir épais | 1 lingot d'or |

La production est multipliée par le niveau de l'atelier, jusqu'à 4 matins de production d'avance au dépôt. Il faut d'abord recevoir le luxe consommé pour bâtir l'atelier ; le conseil le choisit dès qu'il le reçoit.

## Routes au long cours

Un village qui manque d'un luxe et ne trouve aucun partenaire utile à portée (2 400 blocs) ouvre une route au long cours vers un village d'un autre peuple, le plus proche d'abord, hors rivaux. Le conseil ferme une route qui ne lui apporte plus rien de neuf pour en ouvrir une plus utile.

Deux luxes posés au dépôt prolongent l'accès de 3 jours quand il touche à sa fin. Les demandes **Luxe d'ailleurs** du tableau (à partir du palier 2) vous demandent un luxe qui manque au village : une fois remplie, le village y a accès 3 jours.

## Les villages demandent, les voyageurs répètent

Chaque matin, un village fait la liste de ce qui lui manque (trois choses au plus) : les ressources du jour de ses
ateliers qu'il ne produit ni n'importe, un luxe quand il lui en manque pour grandir, et ce qu'attend un bâtiment qu'il a
promis de bâtir pour un autre village. L'onglet **Commerce** du panneau affiche ces besoins (et quel village en envoie) et
les commandes que d'autres villages lui ont passées, dans la colonne de droite.

Personne ne connaît ces besoins d'office : ce sont les gens de passage qui les portent. Un voyageur, une caravane de
commerce ou un marchand de lieu-dit part avec les besoins de son village et ce qu'on y a appris ; à son arrivée, le
village l'apprend à son tour, et y repense chaque jour où on le lui redit. Les lieux-dits servent de relais : ils retiennent ce que leur disent les marchands et le
racontent aux suivants. Le **Klops errant** porte les nouvelles d'un arrêt à l'autre, aussi loin soient-ils. Une
nouvelle passe par quatre mains au plus et s'oublie au bout de 20 jours. Demandez des nouvelles aux voyageurs : ils
parlent volontiers de ce qu'ils portent (« À Givrelande, on manque de sel… »).

Quand un village apprend un besoin qu'il peut couvrir, et que le demandeur est un partenaire possible (liaison,
relation au-dessus de Rival, ou lieu-dit à portée), il s'engage :

- s'il produit déjà la ressource (avant-poste, atelier, lieu-dit tenu, boutique d'un de ses bâtiments), il l'exporte ;
- sinon, un atelier de niveau II sans spécialité prend celle qui la produit ;
- sinon, le conseil **réserve un terrain libre** pour un projet qui la vend et **lance le chantier seul** dès que ses
  matériaux sont au dépôt. Vous pouvez encore changer ce projet tant que les travaux n'ont pas commencé ; la promesse
  tombe alors. Si le projet attend lui-même une ressource (le Caravansérail feran demande du fer), cette ressource
  devient un besoin du village : des chaînes d'échanges naissent ainsi.

L'export passe par la route qui relie déjà les deux villages, ou par une route que le fournisseur ouvre seul s'il a une
place libre. Une **commande** a toujours sa case et ne compte pas dans l'équilibre de la route : le demandeur la reçoit
même s'il n'a rien d'aussi lourd à rendre. Le bâtiment qui la produit remplit la case. Chaque livraison d'une commande
rapproche les deux villages (+2 de relation). Un besoin n'a qu'un fournisseur, le premier qui l'apprend, et un village
tient deux commandes au plus. La commande s'arrête si le fournisseur ne produit plus pendant 7 jours ou si la route est
fermée (le conseil ne la rouvre pas de lui-même) ; la promesse tombe si aucune route ne peut s'ouvrir en 14 jours ou si le chantier n'a pas commencé en 21 jours.

## Sur la route

Les caravaniers voyagent de jour. Parlez-leur : ils troquent comme les voyageurs de leur peuple et disent ce qu'ils portent. À mi-chemin, une caravane sur six tombe dans une embuscade (une sur douze sur une route balisée, et moitié moins sur le territoire d'un village). Si vous êtes là, défendez-la ; sinon, elle perd un tiers de sa cargaison. Une caravane détruite laisse sa cargaison sur la route.

### Escorter une caravane

Demandez au caravanier ce qu'il porte, puis proposez-lui votre escorte. Un seul joueur escorte une caravane. Restez près des bêtes jusqu'au bout : à plus de 48 blocs pendant une minute, l'escorte est perdue.

- À l'arrivée, si vous êtes là : **+25** de réputation au village d'où part la caravane et **+12** à celui qui la reçoit.
- Si vous repoussez l'embuscade de mi-chemin : une **faveur** du peuple de départ.
