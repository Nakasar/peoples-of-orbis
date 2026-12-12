# Passage au serveur Hytale 0.8.0 (Hytale 8.0)

Relevé le 2026-12-09 en comparant `com.hypixel.hytale:Server:0.7.7` et `0.8.0-pre.8` (dépôt Maven
`https://maven.hytale.com/pre-release`, identique au `HytaleServer.jar` de la pre-release installée) et les deux
`Assets.zip` (release 0.7.7 et pre-release 8.0).

## Build

- `hytale_version=0.8.0-pre.8` ; `hytale_server_range=>=0.8.0-pre.1 <0.9.0`. Le serveur compare les versions en
  semver : `>=0.8.0` refuse `0.8.0-pre.8` (une pre-release est plus petite que la version finale), d'où le `-pre.1`.
  L'ancienne plage `>=0.7.2 <0.8.0` refuse toute 0.8.
- `settings.gradle.kts` lit aussi `https://maven.hytale.com/pre-release` ; le groupe `com.hypixel.hytale` n'est plus
  cherché sur Maven Central (qui répondait 429 au build).
- Le code ne compile plus contre 0.7.x (NPCComponent n'y existe pas).

## API Java changée

| 0.7.x | 0.8.0 |
|---|---|
| `server.npc.entities.NPCEntity` (rôle, laisse, nom de rôle, apparence...) | `server.npc.components.NPCComponent` : mêmes méthodes. `NPCEntity` reste un composant « legacy » vide, marqué `@Deprecated(forRemoval)` |
| `com.hypixel.hytale.server.worldgen.*` (ChunkGenerator, ZoneBiomeResult, Biome, WaterContainer) | `com.hypixel.hytale.builtin.worldgen.*`, mêmes classes ; les assets du générateur passent de `Server/World/Default/` à `Server/WorldGen/` (mêmes noms de zones `Zone1_Tier1`...) |
| `World.scheduleAfter(task, delay, unit)` | retiré : `HytaleServer.get().getTaskScheduler().schedule(() -> world.execute(task), delay, unit)` (helper `WorldTasks.after`) |
| `HytaleServer.SCHEDULED_EXECUTOR` | `HytaleServer.get().getTaskScheduler()` |
| `ChunkUtil.MIN_SECTION` (valait 0) | retiré ; `HEIGHT_SECTIONS` (10) déprécié |
| `BlockMapMarkersResource.of(world)` | `BlockMapMarkersResource.get(world)` |
| `new UpdateBossBar(id, name, hide, hardMode)` | `+ Float progress` (null = barre de vie) |
| `new DisplayDebug(..., opacity)` | `+ String` (null) |
| `EntityTrackerSystems.FIND_VISIBLE_ENTITIES_GROUP` | retiré : cacher une entité à certains joueurs = un système `EntityVisibilityFilter` (`getQuery`, `appliesTo`, `isHidden`), comme `HiddenPlayersFilter` |
| `NPCComponent.getCanCauseDamage(ref, accessor)` / `onFlockSetTarget(id, ref)` | prennent une Ref et un ComponentAccessor de plus |

Inchangé et revérifié : `NPCPlugin.NPCEntityRegenerateStatsSystem` (même code, toujours enregistré : les
`NoRegenSystem` restent valables), `AvoidanceSystem`, `SteeringSystem`, `BlackboardSystems.InitSystem`.

## Assets

- HytaleGenerator : le fournisseur de positions `Mesh2D` (+ `PointGenerator` `Mesh`) est retiré. Équivalent vanilla :
  `Scaler { Scale } > Jitter2d { Magnitude = ancien Jitter, Seed } > SquareGrid2d` (points en Y = 0), puis
  `Offset { Y = ancien PointsY }`.
- Attaques vanilla des PNJ : `RootInteractions` enveloppées dans `EffectCondition` + `Hit_Interrupt_Begin/Finish_Protected_Attack`
  (nouvel effet `Hit_Interrupt_Stunned`) ; recul `Knockback.Type: Angled` (le format `RelativeX/RelativeZ` reste lu).
  `NPC_Attack_Melee_Damage` n'a plus de recul (Force 0).
- Objets : `Tool_Spyglass` renommé `Tool_Spyglass_Scrap` dans les pre-releases puis rétabli en 0.8.1, nouveaux `Deco_Penguin_Plush`,
  `Plant_Crop_Mushroom_Block_*_Trunk_Full`. Sons stéréo nouveaux : `SFX_Consume_Food_Bites_Local`,
  `SFX_Drink_Gulps_Local`, `SFX_Health_Potion_Drink_Gulps_Local`. 1 124 prefabs vanilla nouveaux ou déplacés
  (`Server/Prefabs/Orbis/...`). Les listes `tools/vanilla-*-0.7.2.txt` ont été complétées (nom de fichier gardé).
- `Common.ui` vanilla : seulement des ajouts (styles `ShrinkTextToFit`, `@DefaultLongTextTooltipStyle`).

## 0.8.1 (version publiée, 2026-12-12)

- `hytale_version=0.8.1` (Maven `https://maven.hytale.com/release`) ; `hytale_server_range=>=0.8.0 <0.9.0` (la
  borne `-pre.1` n'est plus utile). Le dépôt `pre-release` reste déclaré pour tester les prochaines pre-releases.
- API : aucune classe retirée et aucune signature publique changée par rapport à 0.8.0-pre.8 (15 classes modifiées,
  surtout réseau et authentification). Seul changement d'asset côté serveur : `ParticleSystem.BoundingRadius` doit
  être positif ou nul (les mods utilisent 1 à 3).
- Assets (`Assets.zip` 0.8.1 contre pre-release) : `Tool_Spyglass` revient à la place de `Tool_Spyglass_Scrap`,
  bateau et animations d'aviron déplacés (`Common/Items/Vehicles/Boat/`, `Common/Characters/Animations/Row/`),
  traductions. Aucun id ni fichier utilisé par les mods n'est touché.

## À vérifier en jeu

Les validateurs hors jeu passent, mais le client 8.0 (pages .ui, modèles) et le comportement des systèmes ne se
vérifient qu'en jeu : chargement des mods sans erreur dans le journal, villages, barres de boss, Aspects de Kanaxai.
