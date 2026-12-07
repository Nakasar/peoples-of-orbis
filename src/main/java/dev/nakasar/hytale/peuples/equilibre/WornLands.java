package dev.nakasar.hytale.peuples.equilibre;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import dev.nakasar.hytale.peuples.village.AnnexState;
import dev.nakasar.hytale.peuples.village.Blocks;
import dev.nakasar.hytale.peuples.village.Terrain;
import dev.nakasar.hytale.peuples.village.Village;
import dev.nakasar.hytale.peuples.village.Villages;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * L'usure des gisements se voit (Kevin, 7 décembre 2026, question 8 du GDD : « Ce serait bien qu'elle se remarque ») :
 * chaque demi-point de Potentiel perdu par un village de palier 2 ou 3 abat un arbre naturel dans un anneau de
 * {@value #RING_MIN} à {@value #RING_MAX} blocs autour du cœur — la souche reste, le tronc, les branches et le feuillage
 * de la même essence disparaissent. Quand le village redevient petit (palier 0 ou 1), le Potentiel repousse et une
 * pousse vanilla de la même essence ({@code Plant_Sapling_<Essence>}) est plantée à côté d'une souche. Seulement quand
 * le village est chargé (joueur proche ou tenue de la veille), un arbre ou une pousse par passage. Jamais dans un
 * village, un avant-poste ou près d'eux. Thread du monde.
 */
public final class WornLands {

    public static final int RING_MIN = 64;
    public static final int RING_MAX = 128;
    /** Distance gardée autour des autres villages, lieux-dits et avant-postes. */
    static final int KEEP_AWAY = 72;
    /** Places essayées par passage pour trouver un arbre (chacune : un carré de 7 × 7 colonnes). */
    static final int TRIES = 6;
    static final int LOOK = 3;
    /** Un passage au plus toutes les {@value} ms par village (lecture du terrain). */
    static final long COOLDOWN_MS = 20_000;
    private static final java.util.Map<String, Long> LAST = new java.util.concurrent.ConcurrentHashMap<>();
    /** Blocs d'un arbre abattus au plus, et rayon autour du tronc. */
    static final int TREE_MAX = 900;
    static final int TREE_RADIUS = 8;
    /** Feuilles qu'il faut au moins pour reconnaître un arbre naturel. */
    static final int MIN_LEAVES = 8;
    static final String FALLBACK_SAPLING = "Plant_Sapling_Oak";

    private WornLands() {
    }

    /** Oubli des passages (rechargement du mod). */
    public static void clearAll() {
        LAST.clear();
    }

    /** Un arbre abattu ou une pousse plantée si le village en doit. */
    static void step(World world, Village v) {
        EquilibreState s = v.equilibre();
        if (s.fells <= 0 && (s.plants <= 0 || s.stumps.length == 0)) {
            return;
        }
        long now = System.currentTimeMillis();
        Long last = LAST.get(v.id());
        if (last != null && now - last < COOLDOWN_MS) {
            return;
        }
        LAST.put(v.id(), now);
        if (s.fells > 0) {
            if (fell(world, v, s)) {
                s.fells--;
                s.felled++;
            }
        } else if (s.plants > 0 && s.stumps.length > 0) {
            if (plant(world, v, s)) {
                s.planted++;
            }
            s.plants--;
        }
    }

    private static boolean fell(World world, Village v, EquilibreState s) {
        ChunkStore chunks = world.getChunkStore();
        Terrain terrain = new Terrain(world);
        ThreadLocalRandom random = ThreadLocalRandom.current();
        for (int i = 0; i < TRIES; i++) {
            double a = random.nextDouble() * Math.PI * 2;
            double r = RING_MIN + random.nextDouble() * (RING_MAX - RING_MIN);
            int cx = v.x() + (int) Math.round(Math.cos(a) * r);
            int cz = v.z() + (int) Math.round(Math.sin(a) * r);
            if (!far(world, v, cx, cz)) {
                continue;
            }
            int x = 0, z = 0, ground = Terrain.NONE;
            String kind = null;
            search:
            for (int dx = -LOOK; dx <= LOOK; dx++) {
                for (int dz = -LOOK; dz <= LOOK; dz++) {
                    int g = terrain.surface(cx + dx, cz + dz);
                    if (g == Terrain.NONE) {
                        continue;
                    }
                    String k = essence(Blocks.name(chunks, cx + dx, g + 1, cz + dz));
                    String soil = Blocks.name(chunks, cx + dx, g, cz + dz);
                    if (k != null && soil != null && soil.startsWith("Soil_")) {
                        x = cx + dx;
                        z = cz + dz;
                        ground = g;
                        kind = k;
                        break search;
                    }
                }
            }
            if (kind == null) {
                continue;
            }
            int removed = clear(chunks, x, ground + 2, z, kind);
            if (removed <= 0) {
                continue; // une souche seule (déjà abattu), ou pas un arbre naturel
            }
            s.stumps = EquilibreState.with(s.stumps, x + "," + (ground + 1) + "," + z + "," + kind);
            if (s.stumps.length > 64) {
                s.stumps = java.util.Arrays.copyOfRange(s.stumps, s.stumps.length - 64, s.stumps.length);
            }
            Prosperity.log("%s : arbre (%s) abattu en %d %d (%d blocs)", v.id(), kind, x, z, removed);
            return true;
        }
        return false;
    }

    /** Essence d'un bloc de tronc naturel ({@code Wood_<Essence>_Trunk}), ou null. */
    static String essence(String name) {
        if (name == null || !name.startsWith("Wood_") || !name.endsWith("_Trunk") || name.startsWith("Wood_Burnt_")) {
            return null;
        }
        return name.substring("Wood_".length(), name.length() - "_Trunk".length());
    }

    /** Vrai si le bloc appartient à l'arbre de cette essence (tronc, branches, racines, feuillage). */
    static boolean partOf(String name, String kind) {
        if (name == null) {
            return false;
        }
        return name.startsWith("Wood_" + kind + "_") && (name.contains("_Trunk") || name.contains("_Branch") || name.endsWith("_Roots"))
                || name.equals("Plant_Leaves_" + kind) || name.startsWith("Plant_Leaves_" + kind + "_") && !name.endsWith("_Floor");
    }

    /** Retire l'arbre de proche en proche depuis (x, y, z) : tronc au-dessus de la souche, branches, feuillage. */
    private static int clear(ChunkStore chunks, int x0, int y0, int z0, String kind) {
        Deque<int[]> open = new ArrayDeque<>();
        Set<Long> seen = new HashSet<>();
        List<int[]> tree = new ArrayList<>();
        open.add(new int[] {x0, y0, z0});
        while (!open.isEmpty() && tree.size() < TREE_MAX) {
            int[] c = open.poll();
            long key = ((long) c[0] & 0x3FFFFFL) << 42 | ((long) c[1] & 0xFFFFFL) << 22 | ((long) c[2] & 0x3FFFFFL);
            if (!seen.add(key) || Math.abs(c[0] - x0) > TREE_RADIUS || Math.abs(c[2] - z0) > TREE_RADIUS || c[1] < y0) {
                continue;
            }
            if (!partOf(Blocks.name(chunks, c[0], c[1], c[2]), kind)) {
                continue;
            }
            tree.add(c);
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx != 0 || dy != 0 || dz != 0) {
                            open.add(new int[] {c[0] + dx, c[1] + dy, c[2] + dz});
                        }
                    }
                }
            }
        }
        // Un arbre naturel porte son feuillage ; des rondins sans feuilles (cabane, palissade d'un joueur) ou un ensemble
        // trop grand ne sont jamais abattus.
        int leaves = 0;
        for (int[] c : tree) {
            String n = Blocks.name(chunks, c[0], c[1], c[2]);
            if (n != null && n.startsWith("Plant_Leaves_")) {
                leaves++;
            }
        }
        if (leaves < MIN_LEAVES || tree.size() >= TREE_MAX) {
            return 0;
        }
        for (int[] c : tree) {
            Blocks.set(chunks, c[0], c[1], c[2], null, 0);
        }
        return tree.size();
    }

    private static boolean plant(World world, Village v, EquilibreState s) {
        ChunkStore chunks = world.getChunkStore();
        String stump = s.stumps[0];
        s.stumps = java.util.Arrays.copyOfRange(s.stumps, 1, s.stumps.length);
        String[] p = stump.split(",");
        if (p.length < 4) {
            return false;
        }
        int x, y, z;
        try {
            x = Integer.parseInt(p[0]);
            y = Integer.parseInt(p[1]);
            z = Integer.parseInt(p[2]);
        } catch (NumberFormatException e) {
            return false;
        }
        String sapling = "Plant_Sapling_" + p[3];
        if (BlockType.getAssetMap().getAsset(sapling) == null) {
            sapling = FALLBACK_SAPLING;
        }
        // À côté de la souche : la première case libre posée sur un sol naturel.
        int[][] around = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {2, 1}, {-2, -1}, {1, -2}, {-1, 2}};
        for (int[] d : around) {
            int px = x + d[0], pz = z + d[1];
            String below = Blocks.name(chunks, px, y - 1, pz);
            if (below != null && below.startsWith("Soil_") && Blocks.isEmpty(chunks, px, y, pz) && Blocks.isEmpty(chunks, px, y + 1, pz)) {
                if (Blocks.set(chunks, px, y, pz, sapling, 0)) {
                    Prosperity.log("%s : pousse (%s) plantée en %d %d", v.id(), sapling, px, pz);
                    return true;
                }
            }
        }
        return false;
    }

    /** Loin des villages, lieux-dits et avant-postes (le sien compris, au-delà de l'anneau intérieur). */
    private static boolean far(World world, Village self, int x, int z) {
        for (Village o : Villages.registry(world).all()) {
            if (!o.id().equals(self.id()) && o.horizontalDistanceSquared(x, z) < (double) KEEP_AWAY * KEEP_AWAY) {
                return false;
            }
            for (AnnexState a : o.annexes()) {
                if (a != null && a.distanceSquared(x, z) < (double) KEEP_AWAY * KEEP_AWAY) {
                    return false;
                }
            }
        }
        return true;
    }
}
