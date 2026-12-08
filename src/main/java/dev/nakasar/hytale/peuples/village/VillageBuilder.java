package dev.nakasar.hytale.peuples.village;

import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.prefab.PrefabRotation;
import com.hypixel.hytale.server.core.prefab.PrefabStore;
import com.hypixel.hytale.server.core.prefab.selection.buffer.PrefabBufferUtil;
import com.hypixel.hytale.server.core.prefab.selection.buffer.impl.IPrefabBuffer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.PrefabUtil;
import org.joml.Vector3i;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BiPredicate;
import java.util.function.Consumer;

/**
 * Bâtit un village à partir de son plan ({@link VillageLayout}) : charge les chunks, aplanit la place et l'emprise de
 * chaque bâtiment du palier atteint, colle les prefabs VANILLA (avec leurs marqueurs d'apparition de Kweebecs), puis
 * pose le cœur du peuple ({@link VillageHeart}), le dépôt, le tableau ({@link Villages#found}) et la bannière de
 * carte aux places que le plan leur donne.
 *
 * <p>Les prefabs se collent par {@link PrefabUtil#paste} comme l'action vanilla {@code PrefabPasteAction} des
 * évènements de monde ; le chemin se résout dans tous les packs ({@link PrefabStore#findAssetPrefabPath}).
 */
public final class VillageBuilder {

    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final String MESSAGES = Villages.MESSAGES;

    /**
     * Écart de hauteur maximal entre un bâtiment et la place. Kevin 2026-11-18 : 4 blocs faisaient de grands déblais et
     * remblais sur les pentes (villages en terrasses) ; chaque bâtiment suit désormais bien plus le relief.
     */
    public static final int MAX_STEP = 10;
    /** Marge plate et fondu autour d'une emprise. */
    private static final int MARGIN = 2;
    private static final int BLEND = 4;

    /** Place : hauteur libre au-dessus (cœur, statues, arbre du rejeton), rayon des coins, largeur du bord effiloché. */
    private static final int PLAZA_CLEARANCE = 10;
    private static final int PLAZA_CORNER = 5;
    private static final int PLAZA_FRAY = 3;

    private VillageBuilder() {
    }

    /** Comme Chantiers.slabAllowed, pour un village pas encore enregistré (cœur en (cx, cz)). */
    private static BiPredicate<Integer, Integer> slabAllowed(VillageLayout layout, int cx, int cz) {
        int p = layout.plazaRadius() + 1;
        List<int[]> rects = new ArrayList<>();
        for (VillageLayout.Building b : layout.buildings()) {
            rects.add(BuildingPaliers.reserved(layout, b));
        }
        for (VillageLayout.Plot plot : layout.plots()) {
            rects.add(plot.rect());
        }
        return (x, z) -> {
            int lx = x - cx, lz = z - cz;
            if (Math.abs(lx) <= p && Math.abs(lz) <= p) {
                return false;
            }
            for (int[] r : rects) {
                if (lx >= r[0] - 1 && lx <= r[1] + 1 && lz >= r[2] - 1 && lz <= r[3] + 1) {
                    return false;
                }
            }
            return true;
        };
    }

    /** Colonnes de la place et des autres emprises (que le retour au relief d'un bâtiment ne touche pas). */
    private static BiPredicate<Integer, Integer> keepOthers(List<int[]> rects, int self, int[] plaza) {
        return (x, z) -> {
            if (x >= plaza[0] && x <= plaza[1] && z >= plaza[2] && z <= plaza[3]) {
                return true;
            }
            for (int j = 0; j < rects.size(); j++) {
                int[] r = rects.get(j);
                if (j != self && x >= r[0] && x <= r[1] && z >= r[2] && z <= r[3]) {
                    return true;
                }
            }
            return false;
        };
    }

    /** Résultat d'une génération : le village, ou le message d'échec. */
    public record Result(Village village, Message error) {
        static Result fail(String key) {
            return new Result(null, Message.translation(MESSAGES + key));
        }
    }

    /**
     * Génère un village du plan `layout` centré en (cx, cz) au palier 0, puis appelle `done` sur le thread du monde. À
     * appeler depuis le thread du monde. `auto` : village posé par {@link VillageSeeder} (et non par une commande).
     */
    public static void generate(World world, VillageLayout layout, String name, int cx, int cz, boolean auto, Consumer<Result> done) {
        Village near = tooClose(world, layout, cx, cz);
        if (near != null) {
            done.accept(new Result(null, Message.translation(MESSAGES + "tooClose").param("name", near.name())
                    .param("distance", (int) Math.sqrt(near.distanceSquared(cx, near.y(), cz))).param("min", spacing(layout))));
            return;
        }
        // Tout le plan (restes de la génération du monde retirés des emprises à venir), talus et couronnes des arbres retirés.
        // Placement libre : le campement peut se poser n'importe où dans le disque du plan.
        int reach = FreePlans.enabled(layout) ? FreePlans.maxRadius(layout) : layout.radiusUpTo(0);
        // Jusqu'à la marge sans structure (WildStructures) : ses chunks sont générés maintenant, avant le village.
        int r = Math.max(Math.max(reach + MARGIN + 2 * BLEND + 18, Footprints.siteRadius(layout) + 2), WildStructures.radius(layout));
        Terrain.load(world, cx - r, cx + r, cz - r, cz + r).whenComplete((ignored, error) -> world.execute(() -> {
            if (error != null) {
                LOGGER.atWarning().withCause(error).log("Nakasar Peuples : chunks du village %s non chargés", name);
                done.accept(Result.fail("loadFailed"));
                return;
            }
            // Kevin 2026-12-08 : aucune structure de la génération du monde (ruines, fermes abandonnées...) près d'un village.
            WildStructures.Found wild = WildStructures.near(world, layout, cx, cz);
            if (wild != null) {
                LOGGER.atInfo().log("Nakasar Peuples : site %d %d refusé pour %s : structure (%s, %d blocs) en %d %d %d à %d blocs",
                        cx, cz, layout.getId(), wild.block(), wild.count(), wild.x(), wild.y(), wild.z(), wild.distance(cx, cz));
                done.accept(new Result(null, Message.translation(MESSAGES + "structureNear").param("distance", wild.distance(cx, cz))
                        .param("min", WildStructures.radius(layout)).param("x", wild.x()).param("y", wild.y()).param("z", wild.z())));
                return;
            }
            if (FreePlans.enabled(layout)) {
                // Placement libre (Kevin, 18 novembre 2026) : chaque bâtiment trouve sa place autour du cœur.
                FreePlanner.Result plan = FreePlans.plan(world, layout, cx, cz);
                if (!plan.ok()) {
                    LOGGER.atInfo().log("Nakasar Peuples : pas de place pour %s (%s) en %d %d", plan.failed(), layout.getId(), cx, cz);
                    done.accept(new Result(null, Message.translation(MESSAGES + "noRoom").param("building", plan.failed())));
                    return;
                }
                String[] placement = FreePlans.encode(plan);
                done.accept(buildNow(world, FreePlans.placed(layout, placement), name, cx, cz, auto, placement));
                return;
            }
            done.accept(buildNow(world, layout, name, cx, cz, auto, new String[0]));
        }));
    }

    /** Distance minimale entre deux cœurs pour qu'un plan entier (tous paliers) tienne sans chevaucher l'autre. */
    public static int spacing(VillageLayout layout) {
        return Math.max(Villages.MIN_SPACING, 2 * FreePlans.siteRadius(layout) + 16);
    }

    /** Village trop proche de (cx, cz) pour y générer ce plan, ou null. */
    public static Village tooClose(World world, VillageLayout layout, int cx, int cz) {
        int min = spacing(layout);
        for (Village other : Villages.registry(world).all()) {
            double dx = other.x() - cx;
            double dz = other.z() - cz;
            if (dx * dx + dz * dz < (double) min * min) {
                return other;
            }
        }
        return null;
    }

    private static Result buildNow(World world, VillageLayout layout, String name, int cx, int cz, boolean auto, String[] placement) {
        if (tooClose(world, layout, cx, cz) != null) {
            return Result.fail("siteTaken");
        }
        Terrain terrain = new Terrain(world);
        int p = layout.plazaRadius();
        int h0 = terrain.medianSurface(cx - p, cx + p, cz - p, cz + p, 1);
        if (h0 == Terrain.NONE) {
            return Result.fail("terrainUnloaded");
        }

        int wild = Footprints.clearWild(world, layout, cx, cz);
        if (wild > 0) {
            LOGGER.atInfo().log("Nakasar Peuples : %d blocs laissés par la génération du monde retirés des emprises de %s", wild, name);
        }

        // Emprises du palier 0 et hauteurs prises sur le relief naturel, avant toute retouche.
        List<VillageLayout.Building> buildings = new ArrayList<>();
        List<int[]> rects = new ArrayList<>();
        List<Integer> heights = new ArrayList<>();
        for (VillageLayout.Building b : layout.buildings()) {
            if (b.tier() > 0) {
                continue;
            }
            int[] r = b.rect();
            int[] rect = {cx + r[0], cx + r[1], cz + r[2], cz + r[3]};
            int h = terrain.medianSurface(rect[0], rect[1], rect[2], rect[3], 2);
            h = h == Terrain.NONE ? h0 : Math.max(h0 - MAX_STEP, Math.min(h0 + MAX_STEP, h));
            buildings.add(b);
            rects.add(rect);
            heights.add(h);
        }
        int[] plaza = {cx - p, cx + p, cz - p, cz + p};
        // Un seul terrassement pour la place et toutes les emprises : talus doux entre elles, arbres retirés en entier.
        // Place aux coins arrondis et au bord effiloché (Kevin 2026-11-16 : plus de « carré de terre » autour du cœur),
        // arbres gardés quand seule leur couronne passe au-dessus d'un bâtiment, marches adoucies de demi-blocs.
        BiPredicate<Integer, Integer> slabOk = slabAllowed(layout, cx, cz);
        Grading grading = new Grading(world).slabs(layout.people().slabs(), slabOk)
                .pad(plaza[0], plaza[1], plaza[2], plaza[3], h0, 1, layout.people().plaza(), PLAZA_CLEARANCE, PLAZA_CORNER, PLAZA_FRAY);
        for (int i = 0; i < buildings.size(); i++) {
            int[] rect = rects.get(i);
            grading.pad(rect[0], rect[1], rect[2], rect[3], heights.get(i), MARGIN, layout.people().ground(),
                    buildings.get(i).height() + 1, 2, 0);
        }
        grading.apply(BLEND, layout.people().ground(), null);

        Store<EntityStore> store = world.getEntityStore().getStore();
        List<String> built = new ArrayList<>();
        List<Integer> builtHeights = new ArrayList<>();
        for (int i = 0; i < buildings.size(); i++) {
            VillageLayout.Building b = buildings.get(i);
            if (paste(world, store, b.prefab(), cx + b.x(), heights.get(i), cz + b.z(), b.rotation())) {
                built.add(b.id());
                builtHeights.add(heights.get(i));
            }
        }
        // Une fois tout collé : le terrain que les prefabs n'occupent pas reprend le relief alentour.
        for (int i = 0; i < buildings.size(); i++) {
            VillageLayout.Building b = buildings.get(i);
            if (!built.contains(b.id())) {
                continue;
            }
            int[] rect = rects.get(i);
            BiPredicate<Integer, Integer> keep = keepOthers(rects, i, plaza);
            new Grading(world).slabs(layout.people().slabs(), slabOk)
                    .settle(rect[0], rect[1], rect[2], rect[3], heights.get(i), layout.people().ground(), keep,
                            Footprints.at(b.prefab(), b.rotation(), cx + b.x(), cz + b.z()));
        }

        // Cœur du peuple (palier 0) : pièces vanilla et blocs de la place, puis dépôt, tableau et bannière à leurs places.
        VillageLayout.Heart heart = layout.heart();
        Villages.Founding founding;
        if (heart != null) {
            VillageHeart.apply(world, layout, null, cx, h0, cz, -1, 0, true);
            founding = Villages.found(world, name, layout.people(), cx, h0 + 1, cz,
                    VillageHeart.at(heart.deposit(), cx, h0, cz), VillageHeart.at(heart.board(), cx, h0, cz));
        } else {
            founding = Villages.found(world, name, layout.people(), cx, h0 + 1, cz);
        }
        if (founding.village() == null) {
            return new Result(null, founding.error());
        }
        Village village = founding.village();
        village.markGenerated(layout.getId(), auto, built.toArray(String[]::new));
        village.setPlacement(placement);
        for (int i = 0; i < built.size(); i++) {
            village.setSiteY(built.get(i), builtHeights.get(i));
        }
        int[] banner = heart == null ? null : VillageHeart.at(heart.banner(), cx, h0, cz);
        if (banner != null) {
            village.setHeartTier(0);
            Villages.placeBanner(world, village, banner[0], banner[1], banner[2], banner[3]);
        } else {
            Villages.placeBanner(world, village, cx + layout.bannerX(), h0 + 1, cz + layout.bannerZ());
        }
        LOGGER.atInfo().log("Nakasar Peuples : village %s (%s, plan %s) généré en %d %d %d, %d/%d bâtiments collés%s",
                name, layout.people().id(), layout.getId(), cx, h0 + 1, cz, built.size(), buildings.size(), auto ? " (automatique)" : "");
        return new Result(village, null);
    }

    /**
     * Boîte {@code [x0, x1, y0, y1, z0, z1]} que couvrirait le prefab `prefab` collé en (x, y, z), un peu élargie
     * (l'ancre peut ne pas être comptée dans les bornes du buffer), ou null s'il est introuvable.
     */
    public static int[] bounds(String prefab, int x, int y, int z, int rotation) {
        IPrefabBuffer buffer = buffer(prefab);
        if (buffer == null) {
            return null;
        }
        PrefabRotation rot = PrefabRotation.VALUES[Math.floorMod(rotation, 4)];
        int ax = buffer.getAnchorX();
        int ay = buffer.getAnchorY();
        int az = buffer.getAnchorZ();
        int reach = Math.max(Math.abs(ax), Math.abs(az));
        return new int[]{
                x + buffer.getMinX(rot) - reach - 1, x + buffer.getMaxX(rot) + reach + 1,
                y + Math.min(buffer.getMinY(), buffer.getMinY() - ay) - 1, y + Math.max(buffer.getMaxY(), buffer.getMaxY() - ay) + 1,
                z + buffer.getMinZ(rot) - reach - 1, z + buffer.getMaxZ(rot) + reach + 1};
    }

    /** Dossier des prefabs du mod ; les prefabs vanilla employés y sont copiés sous leur chemin d'origine. */
    public static final String MOD_PREFABS = "Nakasar/Peuples/";

    /**
     * Id du mod d'un prefab : le mod ne colle jamais de prefab vanilla (Kevin, 21 novembre 2026), il colle leurs copies
     * {@code Nakasar/Peuples/<chemin vanilla>} (tools/mod_prefabs.py). Un chemin vanilla encore gardé dans l'état d'un
     * monde sauvé avant ce changement (vestiges, campements, auberges) est lu comme sa copie.
     */
    public static String modPrefab(String prefab) {
        return prefab.startsWith("Nakasar/") ? prefab : MOD_PREFABS + prefab;
    }

    static IPrefabBuffer buffer(String prefab) {
        prefab = modPrefab(prefab);
        Path path = PrefabStore.get().findAssetPrefabPath(prefab + ".prefab.json");
        if (path == null) {
            path = PrefabStore.get().findAssetPrefabPath(prefab);
        }
        return path == null ? null : PrefabBufferUtil.getCached(path);
    }

    /**
     * Colle le prefab du mod `prefab` (chemin sous Server/Prefabs/ sans extension, {@link #modPrefab}), son ancre (niveau du sol du
     * prefab) en (x, y, z). Faux si le prefab est introuvable ou que la zone n'est pas chargée.
     */
    public static boolean paste(World world, Store<EntityStore> store, String prefab, int x, int y, int z, int rotation) {
        prefab = modPrefab(prefab);
        Path path = PrefabStore.get().findAssetPrefabPath(prefab + ".prefab.json");
        if (path == null) {
            path = PrefabStore.get().findAssetPrefabPath(prefab);
        }
        if (path == null) {
            LOGGER.atWarning().log("Nakasar Peuples : prefab introuvable %s", prefab);
            return false;
        }
        IPrefabBuffer buffer = PrefabBufferUtil.getCached(path);
        if (buffer == null) {
            LOGGER.atWarning().log("Nakasar Peuples : prefab illisible %s", path);
            return false;
        }
        PrefabRotation rot = PrefabRotation.VALUES[Math.floorMod(rotation, 4)];
        Vector3i origin = new Vector3i(x, y, z);
        PrefabUtil.PasteRegion region = PrefabUtil.loadPasteRegionIfInMemory(buffer, world, origin, rot);
        if (region == null || !region.isFullyLoaded()) {
            LOGGER.atWarning().log("Nakasar Peuples : zone du prefab %s en %d %d %d pas chargée", prefab, x, y, z);
            return false;
        }
        PrefabUtil.paste(buffer, world, origin, rot.getRotation(), ThreadLocalRandom.current(), 1, 0, region,
                PrefabUtil.NOOP_BLOCK_ENTITY_CONSUMER, PrefabUtil.NOOP_ENTITY_CONSUMER, store);
        return true;
    }
}
