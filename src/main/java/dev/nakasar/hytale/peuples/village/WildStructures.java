package dev.nakasar.hytale.peuples.village;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Structures laissées par la génération du monde (ruines, fermes et camps abandonnés, épouvantails, puits, tours...)
 * autour d'un site de village. Kevin 2026-12-08 : « les structures générées ne doivent pas pouvoir apparaître trop près
 * des villages ». Un village n'est donc fondé que si aucune structure ne se trouve dans tout son plan (paliers à venir
 * compris) ni à moins de {@value #MARGIN} blocs au-delà ; les chunks de cette zone sont générés à la fondation
 * ({@link VillageBuilder#generate}), si bien qu'aucune structure ne peut y apparaître ensuite.
 *
 * <p>Une structure, c'est au moins {@value #MIN_BLOCKS} blocs construits ({@link Chantiers#natural} faux : planches,
 * pavés, briques, meubles, déco...) au-dessus du sol ou à moins de {@value #DEPTH} blocs dessous (les donjons et mines
 * enfouis ne comptent pas). La recherche lit la palette de chaque section : seules les sections qui contiennent un bloc
 * construit sont parcourues bloc à bloc.
 */
public final class WildStructures {

    /** Marge sans structure autour du plan entier du village. */
    public static final int MARGIN = 24;
    /** Blocs construits qu'il faut pour parler de structure (un bloc isolé ne gêne pas). */
    public static final int MIN_BLOCKS = 4;
    /** Profondeur sous le sol au-delà de laquelle un bloc construit est enfoui (mine, donjon, grotte). */
    public static final int DEPTH = 6;

    /** Bloc construit (vrai) ou naturel (faux), par index de bloc. */
    private static final Map<Integer, Boolean> BUILT = new ConcurrentHashMap<>();

    /** Structure trouvée : son bloc construit le plus proche du centre, et le nombre de blocs construits comptés. */
    public record Found(int x, int y, int z, String block, int count) {
        /** Distance horizontale de (cx, cz) au bloc le plus proche. */
        public int distance(int cx, int cz) {
            return (int) Math.round(Math.hypot(x - cx, z - cz));
        }
    }

    private WildStructures() {
    }

    /** Rayon autour du cœur où aucune structure ne doit se trouver pour ce plan. */
    public static int radius(VillageLayout layout) {
        return Footprints.siteRadius(layout) + MARGIN;
    }

    /** La structure la plus proche dans le rayon du plan autour de (cx, cz), ou null. Thread du monde, terrain chargé. */
    public static Found near(World world, VillageLayout layout, int cx, int cz) {
        return find(world, cx, cz, radius(layout));
    }

    /**
     * Blocs construits non enfouis à moins de `radius` blocs de (cx, cz) : null s'il y en a moins de {@value #MIN_BLOCKS},
     * sinon le plus proche et leur nombre. Les sections non chargées sont sautées. Thread du monde.
     */
    public static Found find(World world, int cx, int cz, int radius) {
        ChunkStore chunks = world.getChunkStore();
        Terrain terrain = new Terrain(world);
        Map<Long, Integer> surfaces = new HashMap<>();
        long r2 = (long) radius * radius;
        int count = 0;
        long best = Long.MAX_VALUE;
        int[] at = null;
        String block = null;
        int size = ChunkUtil.SIZE;
        for (int sx = ChunkUtil.chunkCoordinate(cx - radius); sx <= ChunkUtil.chunkCoordinate(cx + radius); sx++) {
            for (int sz = ChunkUtil.chunkCoordinate(cz - radius); sz <= ChunkUtil.chunkCoordinate(cz + radius); sz++) {
                int x0 = sx * size;
                int z0 = sz * size;
                // Section entièrement hors du disque : sautée.
                long nx = Math.max(x0, Math.min(cx, x0 + size - 1)) - cx;
                long nz = Math.max(z0, Math.min(cz, z0 + size - 1)) - cz;
                if (nx * nx + nz * nz > r2) {
                    continue;
                }
                for (int sy = ChunkUtil.MIN_SECTION; sy < ChunkUtil.MIN_SECTION + ChunkUtil.HEIGHT_SECTIONS; sy++) {
                    Ref<ChunkStore> ref = chunks.getChunkSectionReference(sx, sy, sz);
                    if (ref == null || !ref.isValid()) {
                        continue;
                    }
                    BlockSection section = chunks.getStore().getComponent(ref, BlockSection.getComponentType());
                    if (section == null || !hasBuilt(section)) {
                        continue;
                    }
                    int y0 = sy * size;
                    for (int x = x0; x < x0 + size; x++) {
                        for (int z = z0; z < z0 + size; z++) {
                            long dx = x - cx;
                            long dz = z - cz;
                            long d = dx * dx + dz * dz;
                            if (d > r2) {
                                continue;
                            }
                            for (int y = y0; y < y0 + size; y++) {
                                int id = section.get(x, y, z);
                                if (!built(id)) {
                                    continue;
                                }
                                final int fx = x;
                                final int fz = z;
                                int ground = surfaces.computeIfAbsent(Footprints.pack(x, z), k -> terrain.surface(fx, fz));
                                if (ground != Terrain.NONE && y < ground - DEPTH) {
                                    continue;
                                }
                                count++;
                                if (d < best) {
                                    best = d;
                                    at = new int[] {x, y, z};
                                    BlockType type = BlockType.getAssetMap().getAsset(id);
                                    block = type == null ? "?" : type.getId();
                                }
                            }
                        }
                    }
                }
            }
        }
        return count < MIN_BLOCKS || at == null ? null : new Found(at[0], at[1], at[2], block, count);
    }

    /** Vrai si la palette de la section contient un bloc construit. */
    private static boolean hasBuilt(BlockSection section) {
        for (int id : section.values()) {
            if (built(id)) {
                return true;
            }
        }
        return false;
    }

    /** Vrai pour un bloc construit (ni vide, ni relief, ni plante, ni arbre). */
    static boolean built(int id) {
        if (id == BlockType.EMPTY_ID || id < 0) {
            return false;
        }
        return BUILT.computeIfAbsent(id, i -> {
            BlockType type = BlockType.getAssetMap().getAsset(i);
            String name = type == null ? null : type.getId();
            return name != null && !name.isEmpty() && !Chantiers.natural(name) && !wild(name);
        });
    }

    /** Blocs que la génération du monde sème hors de toute structure : sources, sève, stalactites, demi-blocs volcaniques. */
    private static boolean wild(String name) {
        String base = name.startsWith("*") ? name.substring(1) : name;
        return base.endsWith("_Source") || base.startsWith("Tree_Sap") || base.startsWith("Stalactite_")
                || base.startsWith("Geyzer") || base.equals("Rock_Volcanic_Half");
    }
}
