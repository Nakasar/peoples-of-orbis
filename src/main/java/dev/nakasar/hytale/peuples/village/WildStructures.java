package dev.nakasar.hytale.peuples.village;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.prefab.PrefabRotation;
import com.hypixel.hytale.server.core.prefab.selection.buffer.impl.IPrefabBuffer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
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

    /** Rayon sans structure autour d'un village existant (plan type de son peuple, comme à sa fondation). */
    public static int radius(Village village) {
        VillageLayout base = VillageLayout.get(village.people().layout());
        VillageLayout layout = base != null ? base : Chantiers.layout(village);
        return layout == null ? Villages.RADIUS + MARGIN : radius(layout);
    }

    /**
     * Le village trop proche pour poser en (x, z) une structure du mod (vestige, campement, arbres d'un raid perdu) qui
     * s'étend sur `extent` blocs autour de son point de pose, ou null. Même règle que pour les structures du monde.
     */
    public static Village villageNear(World world, int x, int z, int extent) {
        for (Village v : Villages.registry(world).all()) {
            int min = radius(v) + extent;
            if (v.horizontalDistanceSquared(x, z) < (double) min * min) {
                return v;
            }
        }
        return null;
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

    /**
     * Retire un prefab du mod collé en (x, ?, z) sans que sa hauteur ait été notée (vestige posé trop près d'un village
     * avant la règle du 8 décembre 2026). La hauteur est celle où le plus de blocs du prefab sont encore en place ; seuls
     * les blocs encore identiques au prefab sont retirés (ce qu'un joueur a changé reste), jamais le sol (terre, pierre).
     * Thread du monde, zone chargée.
     *
     * @return blocs retirés, 0 si le prefab n'a pas été retrouvé, -1 s'il est introuvable
     */
    public static int unpaste(World world, String prefab, int x, int z, int rotation) {
        IPrefabBuffer buffer = VillageBuilder.buffer(prefab);
        if (buffer == null) {
            return -1;
        }
        PrefabRotation rot = PrefabRotation.VALUES[Math.floorMod(rotation, 4)];
        List<int[]> cells = new ArrayList<>();
        List<String> names = new ArrayList<>();
        buffer.forEachRaw(IPrefabBuffer.iterateAllColumns(), (bx, by, bz, ignored, id, f, holder, c1, c2, c3, t) -> {
            if (id == BlockType.EMPTY_ID) {
                return;
            }
            BlockType type = BlockType.getAssetMap().getAsset(id);
            String name = type == null ? null : type.getId();
            if (name == null || name.startsWith("Soil_") || name.startsWith("Rock_") && !built(id)) {
                return;
            }
            cells.add(new int[] {rot.getX(bx, bz), by, rot.getZ(bx, bz)});
            names.add(name);
        }, (bx, by, bz, id, level, t) -> { }, (bx, bz, e, t) -> { }, null);
        if (cells.isEmpty()) {
            return 0;
        }
        ChunkStore chunks = world.getChunkStore();
        int ground = new Terrain(world).surface(x, z);
        if (ground == Terrain.NONE) {
            return 0;
        }
        int bestY = Integer.MIN_VALUE;
        int bestCount = 0;
        for (int y = ground - 16; y <= ground + 4; y++) {
            int n = 0;
            for (int i = 0; i < cells.size(); i++) {
                int[] c = cells.get(i);
                if (names.get(i).equals(Blocks.name(chunks, x + c[0], y + c[1], z + c[2]))) {
                    n++;
                }
            }
            if (n > bestCount) {
                bestCount = n;
                bestY = y;
            }
        }
        // Moins de la moitié des blocs retrouvés : ce n'est pas (ou plus) ce prefab, on n'y touche pas.
        if (bestCount * 2 < cells.size()) {
            return 0;
        }
        int removed = 0;
        for (int i = 0; i < cells.size(); i++) {
            int[] c = cells.get(i);
            if (names.get(i).equals(Blocks.name(chunks, x + c[0], bestY + c[1], z + c[2]))
                    && Blocks.set(chunks, x + c[0], bestY + c[1], z + c[2], null, 0)) {
                removed++;
            }
        }
        return removed;
    }
}
