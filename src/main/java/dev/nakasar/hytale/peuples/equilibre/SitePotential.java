package dev.nakasar.hytale.peuples.equilibre;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import dev.nakasar.hytale.peuples.village.Blocks;
import dev.nakasar.hytale.peuples.village.Terrain;
import dev.nakasar.hytale.peuples.village.Village;
import dev.nakasar.hytale.peuples.village.Villages;

/**
 * Le Potentiel du site d'un village (0 à 100, GDD « Plafonds ») lu sur le terrain autour du cœur : eau (0-30, colonnes
 * couvertes d'un fluide), relief (0-25, plus le sol est égal, mieux c'est), ressources (0-30, couvert des arbres et
 * affleurements de roche) et carrefour (0-15, villages et lieux-dits voisins). Une colonne sur huit dans un disque de
 * {@value #RADIUS} blocs ; il faut que la moitié des colonnes soit chargée, sinon on réessaie quand le village l'est.
 */
public final class SitePotential {

    public static final int RADIUS = 96;
    public static final int STEP = 8;
    public static final int WATER_MAX = 30;
    public static final int RELIEF_MAX = 25;
    public static final int RESOURCES_MAX = 30;
    public static final int CROSSROADS_MAX = 15;
    /** Part de colonnes couvertes d'eau qui vaut tout le score de l'eau (un lac, une rivière). */
    static final double WATER_FULL = 0.08;
    /** Écart-type des hauteurs (blocs) en dessous duquel le relief vaut tout son score, et au-dessus duquel il ne vaut rien. */
    static final double RELIEF_FLAT = 2, RELIEF_ROUGH = 12;
    /** Couvert des arbres qui vaut les 20 points du bois ; affleurements qui valent les 10 points de la pierre. */
    static final double CANOPY_FULL = 0.35, ROCK_FULL = 0.25;
    /** Carrefour : un village à moins de {@value #CROSS_RANGE} blocs vaut 4 points, un lieu-dit à moins de 600 en vaut 2. */
    static final int CROSS_RANGE = 1500;
    /** Valeurs prises tant que le site n'a pas été mesuré (un site moyen, ≈ 55 avec le carrefour). */
    static final int FALLBACK_WATER = 12, FALLBACK_RELIEF = 15, FALLBACK_RESOURCES = 18;

    /** Les quatre parts du Potentiel. */
    public record Parts(int water, int relief, int resources, int crossroads) {
        public int total() {
            return Math.max(0, Math.min(100, water + relief + resources + crossroads));
        }
    }

    private SitePotential() {
    }

    /** Mesure le site sur le terrain chargé, ou null si moins de la moitié des colonnes est chargée. Thread du monde. */
    public static Parts measure(World world, Village v) {
        ChunkStore chunks = world.getChunkStore();
        Terrain terrain = new Terrain(world);
        int total = 0, loaded = 0, water = 0, canopy = 0, rock = 0;
        double sum = 0, sum2 = 0;
        for (int dx = -RADIUS; dx <= RADIUS; dx += STEP) {
            for (int dz = -RADIUS; dz <= RADIUS; dz += STEP) {
                if (dx * dx + dz * dz > RADIUS * RADIUS) {
                    continue;
                }
                total++;
                int x = v.x() + dx, z = v.z() + dz;
                Column c = column(chunks, x, z);
                if (c == null) {
                    continue;
                }
                loaded++;
                sum += c.ground;
                sum2 += (double) c.ground * c.ground;
                if (terrain.hasFluid(x, c.ground + 1, z)) {
                    water++;
                }
                if (c.canopy) {
                    canopy++;
                }
                if (c.top != null && c.top.startsWith("Rock_")) {
                    rock++;
                }
            }
        }
        if (total == 0 || loaded * 2 < total) {
            return null;
        }
        double mean = sum / loaded;
        double sd = Math.sqrt(Math.max(0, sum2 / loaded - mean * mean));
        int w = (int) Math.round(WATER_MAX * Math.min(1.0, (double) water / loaded / WATER_FULL));
        int r = (int) Math.round(RELIEF_MAX * clamp01(1 - (sd - RELIEF_FLAT) / (RELIEF_ROUGH - RELIEF_FLAT)));
        int res = (int) Math.round(20 * Math.min(1.0, (double) canopy / loaded / CANOPY_FULL)
                + 10 * Math.min(1.0, (double) rock / loaded / ROCK_FULL));
        return new Parts(w, r, Math.min(RESOURCES_MAX, res), crossroads(world, v));
    }

    /** Parts d'un site pas encore mesuré : moyennes, et le carrefour (qui ne demande pas le terrain). */
    public static Parts fallback(World world, Village v) {
        return new Parts(FALLBACK_WATER, FALLBACK_RELIEF, FALLBACK_RESOURCES, crossroads(world, v));
    }

    /** Carrefour : villages proches (4 points chacun) et lieux-dits (2 points), jusqu'à {@value #CROSSROADS_MAX}. */
    public static int crossroads(World world, Village v) {
        int score = 0;
        for (Village o : Villages.registry(world).all()) {
            if (o == v || o.id().equals(v.id())) {
                continue;
            }
            double d = Math.sqrt(v.horizontalDistanceSquared(o.x(), o.z()));
            if (o.isHamlet() ? d < 600 : d < CROSS_RANGE) {
                score += o.isHamlet() ? 2 : 4;
            }
        }
        return Math.min(CROSSROADS_MAX, score);
    }

    private record Column(int ground, String top, boolean canopy) {
    }

    /** Sol de la colonne (bloc Soil_/Rock_ le plus haut), son nom, et s'il y a du bois ou du feuillage au-dessus ; null : pas chargée. */
    private static Column column(ChunkStore chunks, int x, int z) {
        boolean canopy = false;
        for (int y = Terrain.TOP; y >= 0; y--) {
            int id = Blocks.id(chunks, x, y, z);
            if (id == Blocks.UNLOADED) {
                continue;
            }
            if (id == BlockType.EMPTY_ID) {
                continue;
            }
            BlockType type = BlockType.getAssetMap().getAsset(id);
            String name = type == null ? null : type.getId();
            if (name == null) {
                continue;
            }
            if (name.startsWith("Plant_Leaves_") || name.startsWith("Wood_") && name.contains("_Trunk")) {
                canopy = true;
            } else if (Terrain.isGround(name)) {
                return new Column(y, name, canopy);
            }
        }
        return null;
    }

    static double clamp01(double v) {
        return Math.max(0, Math.min(1, v));
    }
}
