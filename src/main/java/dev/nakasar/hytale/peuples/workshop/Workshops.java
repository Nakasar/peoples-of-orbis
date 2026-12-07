package dev.nakasar.hytale.peuples.workshop;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.NotificationStyle;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.NotificationUtil;
import dev.nakasar.hytale.peuples.PeuplesPlugin;
import dev.nakasar.hytale.peuples.player.PeuplesPlayer;
import dev.nakasar.hytale.peuples.request.GameClock;
import dev.nakasar.hytale.peuples.request.PlayerRequest;
import dev.nakasar.hytale.peuples.request.RequestTemplate;
import dev.nakasar.hytale.peuples.request.RequestType;
import dev.nakasar.hytale.peuples.request.Requests;
import dev.nakasar.hytale.peuples.request.VillageRequest;
import dev.nakasar.hytale.peuples.reputation.Rank;
import dev.nakasar.hytale.peuples.reputation.Reputations;
import dev.nakasar.hytale.peuples.village.Blocks;
import dev.nakasar.hytale.peuples.village.Chantiers;
import dev.nakasar.hytale.peuples.village.Terrain;
import dev.nakasar.hytale.peuples.village.Village;
import dev.nakasar.hytale.peuples.village.VillageLayout;
import dev.nakasar.hytale.peuples.village.Villages;
import dev.nakasar.hytale.peuples.village.WorkshopState;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Les bâtiments de métier d'un village (GDD des bâtiments de métier, étape 1) : quels bâtiments sont ouverts, leurs
 * commandes du jour (tirées à {@value GameClock#MORNING} h comme celles du tableau, 2 par bâtiment, 3 au niveau III),
 * le savoir-faire qu'elles donnent, et le panneau posé devant chaque bâtiment. Tout se passe sur le thread du monde.
 *
 * <p>Les commandes sont des {@link RequestTemplate} ordinaires (mêmes types, même suivi, même dépôt) marqués
 * {@code Workshop} : seule leur fin diffère ({@link #fulfilled}), le savoir-faire allant au bâtiment en plus de l'essor
 * au village, une fois par commande comme l'essor d'une demande du tableau.
 */
public final class Workshops {

    public static final String KEYS = "nakasar_peuples.workshop.";
    /** Niveau le plus haut d'un bâtiment. */
    public static final int MAX_LEVEL = 3;
    /** Demandes et commandes qu'un joueur peut suivre à la fois (hors étapes de chaîne), tous tableaux confondus. */
    public static final int MAX_FOLLOWED = 3;
    /** Rang à partir duquel on prend une commande de bâtiment. */
    public static final Rank TAKE_RANK = Rank.TOLERE;
    /** Rang qu'il faut pour choisir ou changer la spécialité d'un bâtiment (étape 3 ; Kevin : « Ami suffira »). */
    public static final Rank SPECIALTY_RANK = Rank.AMI;
    /** Niveau où se choisit la spécialité. */
    public static final int SPECIALTY_LEVEL = 2;
    /** Jours de jeu entre deux reconversions d'un bâtiment. */
    public static final int RECONVERT_DAYS = 7;

    private Workshops() {
    }

    /** Savoir-faire qu'il faut au niveau `level` pour passer au suivant (0 au niveau III). */
    public static int threshold(int level) {
        return switch (level) {
            case 1 -> 200;
            case 2 -> 400;
            default -> 0;
        };
    }

    /** Commandes du jour au niveau `level`. */
    public static int slots(int level) {
        return level >= 3 ? 3 : 2;
    }

    /** Palier du village qu'il faut pour que le bâtiment atteigne le niveau `level` (II au village, III au bourg). */
    public static int tierFor(int level) {
        return level <= 1 ? 0 : level;
    }

    /** Bâtiments de métier du village (debout ou non), d'après son plan. */
    public static List<Workshop> all(Village village) {
        List<Workshop> out = new ArrayList<>(Workshop.forLayout(village.layout()));
        // Avant-postes de métier du village (annex/), fondés ou en travaux.
        for (dev.nakasar.hytale.peuples.village.AnnexState a : village.annexes()) {
            Workshop w = Workshop.get(a.id());
            if (w != null && w.isAnnex() && !a.granted()) {
                out.add(w);
            }
        }
        // Lieux-dits rattachés au village (world/Hamlets) : leur état naît quand le lieu-dit est posé.
        for (WorkshopState s : village.workshops()) {
            Workshop w = s == null ? null : Workshop.get(s.id());
            if (w != null && w.isHamlet()) {
                out.add(w);
            }
        }
        return out;
    }

    /** Le village a l'état du bâtiment (sans le créer). */
    public static boolean known(Village village, String workshopId) {
        for (WorkshopState s : village.workshops()) {
            if (s != null && s.id().equals(workshopId)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Le bâtiment est ouvert : son bâtiment du plan est debout et son métier existe au palier du village (le villageois
     * peut être absent jusqu'au matin, le panneau reste ouvert).
     */
    public static boolean open(Village village, Workshop w) {
        if (w.isHamlet()) {
            return known(village, w.getId()); // posé : son état existe
        }
        if (w.isAnnex()) {
            dev.nakasar.hytale.peuples.village.AnnexState a = village.annex(w.getId());
            return a != null && a.built() && !a.occupied(); // un ouvrage pris par un rival est fermé au propriétaire
        }
        if (!village.isStanding(w.building())) {
            return false;
        }
        if (w.isMarket()) {
            return true; // place du marché : le marchand du village la tient dès qu'elle est debout
        }
        VillageLayout layout = Chantiers.layout(village);
        if (layout == null) {
            return false;
        }
        for (VillageLayout.Job job : layout.jobs()) {
            if (job.id().equals(w.job())) {
                return job.tier() <= village.tier();
            }
        }
        return false;
    }

    /** Bâtiments ouverts du village. */
    public static List<Workshop> opened(Village village) {
        List<Workshop> out = new ArrayList<>();
        for (Workshop w : all(village)) {
            if (open(village, w)) {
                out.add(w);
            }
        }
        return out;
    }

    /** Métier du plan qui tient le bâtiment, ou null. */
    public static VillageLayout.Job job(Village village, Workshop w) {
        if (w.isHamlet()) {
            return null; // le tenancier du lieu-dit (world/Hamlets) tient la boutique
        }
        if (w.isAnnex()) {
            // Le premier villageois de l'avant-poste tient sa boutique.
            return w.annex().workers().length == 0 ? null : w.annex().workers()[0];
        }
        VillageLayout layout = Chantiers.layout(village);
        if (layout == null) {
            return null;
        }
        for (VillageLayout.Job job : layout.jobs()) {
            if (job.id().equals(w.job())) {
                return job;
            }
        }
        return null;
    }

    // ---- Le pas d'un village : tirage du matin et panneaux ----

    /** Tire les commandes du jour des bâtiments ouverts et pose leurs panneaux manquants (chaque seconde, RequestSystem). */
    public static void refresh(World world, Store<EntityStore> store, Village village) {
        if (village.layout() == null && !village.isHamlet()) {
            return;
        }
        long now = GameClock.seconds(store);
        for (Workshop w : opened(village)) {
            WorkshopState state = village.workshop(w.getId());
            if (state.specialty() != null && w.specialty(state.specialty()) == null) {
                // Spécialité retirée (Garnison de l'Ambassade, partie à la Caserne) : nouveau choix gratuit.
                PeuplesPlugin.get().getLogger().atInfo().log("Peuples : spécialité %s retirée de %s (%s), choix gratuit",
                        state.specialty(), w.getId(), village.name());
                state.setSpecialty(null);
                state.setReconverted(Long.MIN_VALUE);
            }
            if (w.inputs().length > 0 && state.inputDay() != GameClock.day(store)) {
                // Prélèvement du jour pas encore fait (dépôt pas chargé au changement de jour) : on réessaie ici.
                Inputs.consume(world, village, w, GameClock.day(store));
            }
            if (state.upgrading() && now >= state.upgradeEnd()) {
                finishUpgrade(world, store, village, w, state);
            }
            draw(store, village, w, state, false);
            if (!w.isAnnex() && !w.isHamlet()
                    && dev.nakasar.hytale.peuples.village.Repairs.boardGone(world.getChunkStore(), village, state)) {
                // Panneau retiré avec les ruines d'un bâtiment rebâti (mondes sauvés avant la réparation) : reposé.
                state.clearBoard();
            }
            if (!state.hasBoard()) {
                placeBoard(world, village, w, state);
            } else if (!w.isHamlet() && !RAISED.contains(village.id() + "/" + w.getId()) && raiseBoard(world, village, state)) {
                RAISED.add(village.id() + "/" + w.getId());
            }
        }
    }

    /** Tire les commandes du jour si le matin est passé (ou si `force`). Rend vrai si le panneau a changé. */
    public static boolean draw(Store<EntityStore> store, Village village, Workshop w, WorkshopState state, boolean force) {
        long day = GameClock.day(store);
        int slots = slots(state.level());
        if (!force && state.requestDay() == day && state.requests().length == slots) {
            return false;
        }
        Random random = new Random(village.id().hashCode() * 31L + w.getId().hashCode() * 17L + day);
        VillageRequest[] drawn = new VillageRequest[slots];
        List<String> used = new ArrayList<>();
        for (int i = 0; i < slots; i++) {
            RequestTemplate t = pick(state, w, random, used);
            if (t != null) {
                drawn[i] = new VillageRequest(UUID.randomUUID().toString(), t.getId(), day);
                used.add(t.getId());
            }
        }
        state.setRequests(drawn, day);
        return true;
    }

    /** Remplace la commande de la case `slot` (remplie). */
    public static void redraw(Store<EntityStore> store, Village village, Workshop w, WorkshopState state, int slot) {
        List<String> used = new ArrayList<>();
        for (VillageRequest r : state.requests()) {
            if (r != null) {
                used.add(r.templateId());
            }
        }
        RequestTemplate t = pick(state, w, ThreadLocalRandom.current(), used);
        state.setRequest(slot, t == null ? null : new VillageRequest(UUID.randomUUID().toString(), t.getId(), GameClock.day(store)));
    }

    /** Une commande au poids, d'abord parmi celles pas encore au panneau. */
    private static RequestTemplate pick(WorkshopState state, Workshop w, Random random, List<String> used) {
        List<RequestTemplate> all = RequestTemplate.forWorkshop(w.orders(), state.level(), state.specialty());
        List<RequestTemplate> pool = new ArrayList<>();
        for (RequestTemplate t : all) {
            if (!used.contains(t.getId())) {
                pool.add(t);
            }
        }
        if (pool.isEmpty()) {
            pool = all;
        }
        int total = 0;
        for (RequestTemplate t : pool) {
            total += t.weight();
        }
        if (total <= 0) {
            return null;
        }
        int roll = random.nextInt(total);
        for (RequestTemplate t : pool) {
            roll -= t.weight();
            if (roll < 0) {
                return t;
            }
        }
        return pool.get(pool.size() - 1);
    }

    /** Panneaux déjà vérifiés par {@link #raiseBoard} depuis le chargement du mod. */
    private static final java.util.Set<String> RAISED = java.util.concurrent.ConcurrentHashMap.newKeySet();
    /** Blocs pleins (racines, mousse, souches) que le panneau peut enjamber au-dessus du sol. */
    private static final int STAND_CLIMB = 3;

    /**
     * Pose le panneau du bâtiment à la place du plan, si la case (ou une voisine le long de la face) est libre ou ne
     * porte que de la végétation non pleine : on n'écrase jamais un bloc plein. Kevin (2026-11-15) : posé au niveau de
     * la terre, le panneau s'enfonçait sous les racines et la mousse des villages kweebecs ; il se pose maintenant sur
     * le premier bloc plein du dessus ({@link #standY}). Sans effet tant que la zone n'est pas chargée.
     */
    public static void placeBoard(World world, Village village, Workshop w, WorkshopState state) {
        if (w.isAnnex()) {
            dev.nakasar.hytale.peuples.annex.Annexes.placeBoard(world, village, w, state);
            return;
        }
        if (w.isHamlet()) {
            dev.nakasar.hytale.peuples.world.Hamlets.placeBoard(world, village, w, state);
            return;
        }
        // Le panneau suit le bâtiment quand il grandit (dev.nakasar.hytale.peuples.village.BuildingPaliers#board).
        int[] spot = dev.nakasar.hytale.peuples.village.BuildingPaliers.board(village, w);
        if (spot == null) {
            return;
        }
        ChunkStore chunks = world.getChunkStore();
        int yaw = spot.length > 2 ? spot[2] : 0;
        int[] at;
        int site = spot.length > 3 ? village.siteY(w.building()) : Integer.MIN_VALUE;
        if (site != Integer.MIN_VALUE) {
            // Panneau placé à la main sur la carte de revue : sa case exacte, hauteur comptée depuis la pose du bâtiment.
            at = new int[] {village.x() + spot[0], site + spot[3], village.z() + spot[1]};
            if (Blocks.id(chunks, at[0], at[1], at[2]) == Blocks.UNLOADED) {
                return;
            }
        } else {
            at = boardSpot(chunks, new Terrain(world), village.x() + spot[0], village.z() + spot[1], yaw);
        }
        if (at == null) {
            return;
        }
        if (Blocks.set(chunks, at[0], at[1], at[2], village.people().boardBlock(), yaw)) {
            state.setBoard(at[0], at[1], at[2]);
            hangBoard(chunks, village, at[0], at[1], at[2], yaw);
            PeuplesPlugin.get().getLogger().atInfo().log("Peuples : panneau du bâtiment %s posé en %d %d %d (%s)",
                    w.getId(), at[0], at[1], at[2], village.name());
        }
    }

    /**
     * Case du panneau d'un bâtiment de métier prévu en (x, z) du monde, face `yaw` : la case (ou une voisine le long de
     * la face) libre ou de végétation non pleine, plaquée contre le mur derrière elle ({@link #flushSpot}). Si la façade
     * est pleine à cet endroit (mur, version plus grande du bâtiment), le panneau entre dans le bâtiment : première case
     * libre derrière la façade, contre le mur suivant (Kevin, 17 novembre 2026). Null si la zone n'est pas chargée ou
     * s'il n'y a pas de place. Sert aussi à la carte de revue ({@code ReviewMap}), pour le montrer où il apparaît.
     */
    public static int[] boardSpot(ChunkStore chunks, Terrain terrain, int sx, int sz, int yaw) {
        // Décalages le long de la face : est-ouest pour une face nord ou sud (lacets 0, 2), nord-sud sinon.
        boolean alongX = yaw == 0 || yaw == 2;
        for (int d : new int[] {0, 1, -1}) {
            int x = sx + (alongX ? d : 0);
            int z = sz + (alongX ? 0 : d);
            int y = standY(chunks, terrain, x, z);
            if (y == UNLOADED_SPOT) {
                return null;
            }
            if (y == Terrain.NONE) {
                continue;
            }
            return flushSpot(chunks, terrain, x, y, z, yaw);
        }
        int[] b = back(yaw);
        for (int step = 1; step <= INSIDE_REACH; step++) {
            int x = sx + b[0] * step;
            int z = sz + b[1] * step;
            int y = standY(chunks, terrain, x, z);
            if (y == UNLOADED_SPOT) {
                return null;
            }
            if (y == Terrain.NONE || Blocks.solid(chunks, x, y + 1, z)) {
                continue;
            }
            return flushSpot(chunks, terrain, x, y, z, yaw);
        }
        return null;
    }

    /** Profondeur où chercher, derrière une façade pleine, une case libre pour le panneau. */
    static final int INSIDE_REACH = 8;

    public static final int UNLOADED_SPOT = Integer.MIN_VALUE + 1;

    /**
     * Hauteur où poser le panneau dans la colonne (x, z) : au-dessus du sol et des blocs pleins posés dessus (racines,
     * mousse, au plus {@value #STAND_CLIMB}), sur une case vide ou de végétation non pleine. {@link Terrain#NONE} si la
     * colonne ne convient pas (tronc, mur), {@link #UNLOADED_SPOT} si elle n'est pas chargée.
     */
    public static int standY(ChunkStore chunks, Terrain terrain, int x, int z) {
        int ground = terrain.surface(x, z);
        if (ground == Terrain.NONE) {
            return UNLOADED_SPOT;
        }
        int y = ground + 1;
        for (int climb = 0; climb <= STAND_CLIMB; climb++, y++) {
            if (Blocks.id(chunks, x, y, z) == Blocks.UNLOADED) {
                return UNLOADED_SPOT;
            }
            if (Blocks.solid(chunks, x, y, z)) {
                continue;
            }
            String current = Blocks.name(chunks, x, y, z);
            return current == null || Terrain.isVegetation(current) ? y : Terrain.NONE;
        }
        return Terrain.NONE;
    }

    /**
     * Remonte un panneau déjà posé trop bas (avant le correctif du 2026-11-15, il a pris la place d'une racine ou d'un
     * bloc de mousse) : tant qu'au moins deux de ses voisins ont un bloc plein à son niveau, on rebouche sa case avec le
     * bloc d'un voisin et le panneau monte d'un cran (au plus {@value #STAND_CLIMB}). Rend faux tant que la zone
     * n'est pas chargée (à revoir), vrai une fois vérifié.
     */
    static boolean raiseBoard(World world, Village village, WorkshopState state) {
        int[] at = state.board();
        ChunkStore chunks = world.getChunkStore();
        String board = village.people().boardBlock();
        if (Blocks.id(chunks, at[0], at[1], at[2]) == Blocks.UNLOADED) {
            return false;
        }
        if (!Blocks.is(Blocks.name(chunks, at[0], at[1], at[2]), board)) {
            return true;
        }
        int yaw = Blocks.rotation(chunks, at[0], at[1], at[2]);
        int y = at[1];
        for (int climb = 0; climb < STAND_CLIMB; climb++) {
            String filler = neighbourFill(chunks, at[0], y, at[2]);
            String above = Blocks.name(chunks, at[0], y + 1, at[2]);
            if (filler == null || Blocks.id(chunks, at[0], y + 1, at[2]) == Blocks.UNLOADED
                    || !(above == null || Terrain.isVegetation(above) && !Blocks.solid(chunks, at[0], y + 1, at[2]))) {
                break;
            }
            Blocks.set(chunks, at[0], y, at[2], filler, 0);
            y++;
        }
        if (y != at[1]) {
            Blocks.set(chunks, at[0], y, at[2], board, yaw);
            state.setBoard(at[0], y, at[2]);
        }
        if (y != at[1]) {
            PeuplesPlugin.get().getLogger().atInfo().log("Peuples : panneau remonté de %d en %d %d %d (%s)", y - at[1], at[0], y, at[2],
                    village.name());
        }
        // Kevin (2026-11-15) : panneaux posés loin du bâtiment avant le correctif, poutre flottante : on retire la poutre,
        // on recolle le panneau au bâtiment (flushSpot) et on le suspend de nouveau.
        unhangBoard(chunks, new int[] {at[0], y, at[2]}, yaw);
        int[] flush = flushSpot(chunks, new Terrain(world), at[0], y, at[2], yaw);
        if (flush == null) {
            return false;
        }
        if (flush[0] != at[0] || flush[1] != y || flush[2] != at[2]) {
            Blocks.clearIf(chunks, at[0], y, at[2], board);
            Blocks.set(chunks, flush[0], flush[1], flush[2], board, yaw);
            state.setBoard(flush[0], flush[1], flush[2]);
            PeuplesPlugin.get().getLogger().atInfo().log("Peuples : panneau recollé au bâtiment en %d %d %d (%s)", flush[0], flush[1],
                    flush[2], village.name());
        }
        hangBoard(chunks, village, flush[0], flush[1], flush[2], yaw);
        return true;
    }

    /** Poutre vanilla sous laquelle pend le panneau kweebec (Kevin, 2026-11-15 : le panneau kweebec est suspendu). */
    public static final String HANG_BEAM = "Wood_Hardwood_Beam";
    /** Corde vanilla entre le panneau et la poutre quand celle-ci s'accroche plus haut au bâtiment. */
    public static final String HANG_ROPE = "Deco_Rope";
    /** Pas au plus vers le bâtiment pour coller le panneau à son mur (emprise irrégulière des maisons-arbres). */
    private static final int REACH = 8;
    /** Hauteur au plus (au-dessus du panneau) où la poutre cherche le bâtiment. */
    private static final int HANG_UP = 4;

    /**
     * Kevin (2026-11-15) : le panneau doit toucher son bâtiment. La place du plan est un bloc hors du rectangle du
     * bâtiment, souvent loin du tronc d'une maison-arbre : on avance vers le bâtiment (côté arrière du panneau), au plus
     * {@value #REACH} pas, tant que la case suivante est libre au niveau du panneau et sur 2 blocs au-dessus, sans
     * marche de plus d'un bloc. Rend {x, y, z} (inchangé si aucun mur n'est trouvé), ou null si une colonne n'est pas
     * chargée.
     */
    public static int[] flushSpot(ChunkStore chunks, Terrain terrain, int x, int y, int z, int yaw) {
        int[] b = back(yaw);
        int cx = x, cy = y, cz = z;
        for (int step = 1; step <= REACH; step++) {
            int nx = cx + b[0], nz = cz + b[1];
            for (int h = 0; h <= 2; h++) {
                if (Blocks.id(chunks, nx, cy + h, nz) == Blocks.UNLOADED) {
                    return null;
                }
                if (Blocks.solid(chunks, nx, cy + h, nz) && (h > 0 || Blocks.solid(chunks, nx, cy + 1, nz))) {
                    return new int[] {cx, cy, cz}; // mur (ou avancée) du bâtiment juste derrière : le panneau y touche
                }
            }
            int ny = standY(chunks, terrain, nx, nz);
            if (ny == UNLOADED_SPOT) {
                return null;
            }
            if (ny == Terrain.NONE || Math.abs(ny - cy) > 1) {
                return new int[] {cx, cy, cz};
            }
            cx = nx;
            cy = ny;
            cz = nz;
        }
        return new int[] {x, y, z}; // pas de mur à portée : on garde la place du plan
    }

    /**
     * Le panneau kweebec est un panneau suspendu (ses cordes montent vers un bloc au-dessus). Kevin (2026-11-15) : la
     * poutre doit partir du bâtiment et le panneau pendre dessous. On cherche, juste derrière le panneau, le bloc plein
     * du bâtiment le plus bas entre y+1 et y+{@value #HANG_UP} : la poutre couchée se pose au-dessus du panneau à cette
     * hauteur (elle touche le bâtiment) et une corde vanilla descend d'elle jusqu'au panneau. Sans bloc plein derrière,
     * la poutre part de y+1 et recule vers le bâtiment (au plus {@value #HANG_UP} blocs) jusqu'à le toucher. Seulement
     * dans l'air ou la végétation non pleine ; sans effet pour les autres peuples ou si un bloc plein couvre déjà le
     * panneau.
     */
    public static void hangBoard(ChunkStore chunks, Village village, int x, int y, int z, int yaw) {
        hangBoard(chunks, village.people().id(), x, y, z, yaw);
    }

    /** {@link #hangBoard(ChunkStore, Village, int, int, int, int)} pour le peuple d'id `people`. */
    public static void hangBoard(ChunkStore chunks, String people, int x, int y, int z, int yaw) {
        if (!"Kweebec".equals(people) || Blocks.solid(chunks, x, y + 1, z)) {
            return;
        }
        int[] b = back(yaw);
        // Poutre couchée : rotation 4 le long de Z, 5 le long de X (troncs couchés des prefabs vanilla).
        int rot = b[0] == 0 ? 4 : 5;
        int beamY = -1;
        for (int h = y + 1; h <= y + HANG_UP; h++) {
            if (Blocks.solid(chunks, x + b[0], h, z + b[1])) {
                beamY = h;
                break;
            }
            if (!free(chunks, x, h, z)) {
                break; // quelque chose au-dessus du panneau : on n'y monte pas
            }
        }
        if (beamY > 0) {
            if (!free(chunks, x, beamY, z)) {
                return;
            }
            Blocks.set(chunks, x, beamY, z, HANG_BEAM, rot);
            for (int h = y + 1; h < beamY; h++) {
                Blocks.set(chunks, x, h, z, HANG_ROPE, 0);
            }
            log(x, y, z, "poutre à " + beamY + ", accrochée au bâtiment");
            return;
        }
        int laid = 0;
        for (int k = 0; k <= HANG_UP; k++) {
            int bx = x + b[0] * k, bz = z + b[1] * k;
            if (Blocks.solid(chunks, bx, y + 1, bz) || !free(chunks, bx, y + 1, bz)) {
                break;
            }
            Blocks.set(chunks, bx, y + 1, bz, HANG_BEAM, rot);
            laid++;
        }
        log(x, y, z, laid + " bloc(s) de poutre à " + (y + 1) + ", sans bâtiment touché à moins de " + HANG_UP + " blocs");
    }

    private static boolean free(ChunkStore chunks, int x, int y, int z) {
        if (Blocks.id(chunks, x, y, z) == Blocks.UNLOADED || Blocks.solid(chunks, x, y, z)) {
            return false;
        }
        String current = Blocks.name(chunks, x, y, z);
        return current == null || Terrain.isVegetation(current);
    }

    private static void log(int x, int y, int z, String what) {
        PeuplesPlugin.get().getLogger().atInfo().log("Peuples : panneau suspendu en %d %d %d : %s", x, y, z, what);
    }

    /** Retire la poutre et la corde d'un panneau suspendu (démolition, village dissous, panneau déplacé). */
    public static void unhangBoard(ChunkStore chunks, int[] at, int yaw) {
        int[] b = back(yaw);
        for (int h = at[1] + 1; h <= at[1] + HANG_UP; h++) {
            Blocks.clearIf(chunks, at[0], h, at[2], HANG_ROPE);
            for (int k = 0; k <= HANG_UP; k++) {
                Blocks.clearIf(chunks, at[0] + b[0] * k, h, at[2] + b[1] * k, HANG_BEAM);
            }
        }
    }

    /** Vers l'arrière du panneau (côté bâtiment) : lacet 0 regarde le sud (+Z), 1 l'est, 2 le nord, 3 l'ouest. */
    private static int[] back(int yaw) {
        return switch (yaw & 3) {
            case 0 -> new int[] {0, -1};
            case 1 -> new int[] {-1, 0};
            case 2 -> new int[] {0, 1};
            default -> new int[] {1, 0};
        };
    }

    /** Bloc plein partagé par au moins deux des quatre voisins de (x, y, z), ou null. */
    private static String neighbourFill(ChunkStore chunks, int x, int y, int z) {
        java.util.Map<String, Integer> count = new java.util.HashMap<>();
        for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
            if (Blocks.solid(chunks, x + d[0], y, z + d[1])) {
                count.merge(Blocks.name(chunks, x + d[0], y, z + d[1]), 1, Integer::sum);
            }
        }
        int total = count.values().stream().mapToInt(Integer::intValue).sum();
        if (total < 2) {
            return null;
        }
        return count.entrySet().stream().max(java.util.Map.Entry.comparingByValue()).map(java.util.Map.Entry::getKey).orElse(null);
    }

    // ---- Ce que voit et fait un joueur ----

    /** Bâtiment dont le panneau est en (x, y, z) dans ce village, ou null. */
    public static Workshop atBoard(Village village, int x, int y, int z) {
        WorkshopState state = village.workshopAt(x, y, z);
        return state == null ? null : Workshop.get(state.id());
    }

    /** Vrai si le joueur peut prendre les commandes du bâtiment (rang Toléré). */
    public static boolean canTake(Store<EntityStore> store, Ref<EntityStore> ref, Village village) {
        return Reputations.rank(store, ref, village).atLeast(TAKE_RANK);
    }

    /**
     * Vrai si le joueur peut prendre la commande de la case `slot` : rang Toléré, ou, dans un lieu-dit, la première case
     * à tout rang (comme la première demande d'un village) : sans elle, un Honni ou un Étranger ne pourrait jamais y
     * remonter (Kevin, 16 novembre 2026).
     */
    public static boolean canTake(Store<EntityStore> store, Ref<EntityStore> ref, Village village, int slot) {
        return canTake(store, ref, village) || village.isHamlet() && slot == REDEEM_SLOT;
    }

    /** Case du panneau d'un lieu-dit ouverte sous Toléré, pour se racheter. */
    public static final int REDEEM_SLOT = 0;

    /** Demandes et commandes suivies par le joueur, hors étapes de chaîne (qui n'expirent pas). */
    public static int followed(PeuplesPlayer state) {
        int n = 0;
        for (PlayerRequest r : state.requests()) {
            if (r.expires() != Long.MAX_VALUE) {
                n++;
            }
        }
        return n;
    }

    /** Le joueur prend la commande de la case `slot` du bâtiment. Rend vrai si elle est prise. */
    public static boolean take(World world, Store<EntityStore> store, Ref<EntityStore> ref, PlayerRef player, Village village,
                               Workshop w, int slot) {
        if (!open(village, w)) {
            player.sendMessage(Message.translation(KEYS + "notHere"));
            return false;
        }
        WorkshopState ws = village.workshop(w.getId());
        draw(store, village, w, ws, false);
        VillageRequest[] board = ws.requests();
        if (slot < 0 || slot >= board.length || board[slot] == null || board[slot].template() == null) {
            player.sendMessage(Message.translation(Requests.KEYS + "noSuchSlot").param("slot", slot + 1));
            return false;
        }
        if (!canTake(store, ref, village, slot)) {
            player.sendMessage(Message.translation(KEYS + "locked").param("rank", Message.translation(TAKE_RANK.nameKey())));
            return false;
        }
        if (village.isHamlet() && dev.nakasar.hytale.peuples.world.Allegiance.refusesOrders(world, store, ref, player, village)) {
            return false; // conquête : embargo du lieu-dit contre les Étrangers de son propriétaire
        }
        VillageRequest request = board[slot];
        RequestTemplate t = request.template();
        PeuplesPlayer state = PeuplesPlayer.ensure(store, ref);
        switch (Requests.status(state, request)) {
            case TAKEN -> {
                player.sendMessage(Message.translation(Requests.KEYS + "alreadyTaken").param("title", Requests.title(t)));
                return false;
            }
            case DONE -> {
                player.sendMessage(Message.translation(Requests.KEYS + "alreadyDone").param("title", Requests.title(t)));
                return false;
            }
            default -> {
            }
        }
        int count = followed(state);
        if (count >= MAX_FOLLOWED) {
            player.sendMessage(Message.translation(KEYS + "limit").param("count", count));
            return false;
        }
        return Requests.start(world, store, ref, player, state, village, t, request.id(), GameClock.expiryFromNow(store));
    }

    /**
     * Une commande de bâtiment est remplie ({@link Requests#fulfil}) : si elle est encore au panneau, le bâtiment gagne
     * son savoir-faire (borné à la jauge du niveau), le village son essor, et la case reçoit une nouvelle commande.
     * Rend l'essor réellement gagné (0 si un autre joueur l'a déjà remplie).
     */
    public static int fulfilled(World world, Store<EntityStore> store, PlayerRef player, Village village, RequestTemplate t, String requestId) {
        Workshop w = holder(village, t.workshop(), requestId);
        if (w == null) {
            return 0;
        }
        WorkshopState ws = village.workshop(w.getId());
        if (t.master()) {
            // Commande de maître : une fois pour le village, si elle est bien celle du niveau en cours.
            if (!requestId.equals(masterId(village, w, ws)) || ws.masterDone()) {
                return 0;
            }
            ws.setMasterDone(true);
            Message m = Message.translation(KEYS + "masterDone").param("building", Message.translation(w.nameKey()))
                    .param("player", player.getUsername());
            Chantiers.announce(world, village, m, null, NotificationStyle.Success);
            dev.nakasar.hytale.peuples.equilibre.Prosperity.helped(village, dev.nakasar.hytale.peuples.equilibre.Prosperity.GAIN_MASTER, 1,
                    GameClock.day(store));
            return Villages.addEssor(village, t.essor());
        }
        int slot = ws.slotOf(requestId);
        if (slot < 0) {
            return 0;
        }
        int gained = Villages.addEssor(village, t.essor());
        int max = threshold(ws.level());
        if (max > 0 && t.knowledge() > 0) {
            int before = ws.knowledge();
            ws.setKnowledge(Math.min(max, before + Projects.knowledge(village, t.knowledge())));
            int added = ws.knowledge() - before;
            if (added > 0) {
                Message name = Message.translation(w.nameKey());
                Message m = Message.translation(KEYS + "knowledgeGained").param("building", name).param("knowledge", added)
                        .param("value", ws.knowledge()).param("max", max);
                player.sendMessage(m);
                if (ws.knowledge() >= max) {
                    Message ready = Message.translation(KEYS + "knowledgeReady").param("building", name)
                            .param("level", Message.translation(KEYS + "levelShort." + (ws.level() + 1)));
                    Chantiers.announce(world, village, ready, null, NotificationStyle.Success);
                }
            }
        }
        redraw(store, village, w, ws, slot);
        PeuplesPlugin.get().getLogger().atInfo().log("Peuples : commande %s du bâtiment %s remplie par %s (%s, savoir-faire %d/%d)",
                t.getId(), w.getId(), player.getUsername(), village.name(), ws.knowledge(), max);
        return gained;
    }

    /**
     * Le bâtiment du village qui porte la commande `requestId` du modèle de commandes `orders` : celui-ci, ou une autre
     * place du même ouvrage (places 2 et suivantes, champ Orders). Par défaut le bâtiment `orders`.
     */
    static Workshop holder(Village village, String orders, String requestId) {
        Workshop base = Workshop.get(orders);
        if (base == null || !base.isAnnex() || !base.annex().infrastructure()) {
            return base;
        }
        for (Workshop o : Workshop.slots(village.people(), base.annex().type())) {
            WorkshopState os = village.workshopIfPresent(o.getId());
            if (os != null && (os.slotOf(requestId) >= 0 || requestId.equals(masterId(village, o, os)))) {
                return o;
            }
        }
        return base;
    }

    // ---- Montée de niveau (étape 2) : commande de maître puis chantier d'amélioration ----

    /** Id (par village, bâtiment, niveau et reconversion) de la commande de maître du niveau en cours. */
    public static String masterId(Village village, Workshop w, WorkshopState state) {
        return "master-" + village.id() + "-" + w.getId() + "-" + state.level() + "-" + state.round();
    }

    /** Commande de maître du niveau en cours, ou null. */
    public static RequestTemplate master(Workshop w, WorkshopState state) {
        return RequestTemplate.master(w.orders(), state.level(), state.specialty());
    }

    /** Ce qui manque au bâtiment pour son prochain niveau. */
    public enum Next { MAX, KNOWLEDGE, TIER, MASTER, MATERIALS, WORKS }

    /** Prochaine étape de la montée de niveau du bâtiment. */
    public static Next next(Village village, WorkshopState state) {
        if (state.level() >= MAX_LEVEL) {
            return Next.MAX;
        }
        if (state.upgrading()) {
            return Next.WORKS;
        }
        if (state.knowledge() < threshold(state.level())) {
            return Next.KNOWLEDGE;
        }
        if (village.tier() < tierFor(state.level() + 1)) {
            return Next.TIER;
        }
        return state.masterDone() ? Next.MATERIALS : Next.MASTER;
    }

    /** Le joueur prend la commande de maître (jauge pleine, palier du village atteint, rang Toléré). */
    public static boolean takeMaster(World world, Store<EntityStore> store, Ref<EntityStore> ref, PlayerRef player, Village village, Workshop w) {
        WorkshopState ws = village.workshop(w.getId());
        if (next(village, ws) != Next.MASTER) {
            player.sendMessage(Message.translation(KEYS + "masterNotYet"));
            return false;
        }
        if (!canTake(store, ref, village)) {
            player.sendMessage(Message.translation(KEYS + "locked").param("rank", Message.translation(TAKE_RANK.nameKey())));
            return false;
        }
        RequestTemplate t = master(w, ws);
        if (t == null) {
            player.sendMessage(Message.translation(KEYS + "masterMissing"));
            return false;
        }
        PeuplesPlayer state = PeuplesPlayer.ensure(store, ref);
        String id = masterId(village, w, ws);
        if (state.request(id) != null) {
            player.sendMessage(Message.translation(Requests.KEYS + "alreadyTaken").param("title", Requests.title(t)));
            return false;
        }
        // Comme une étape de chaîne : elle n'expire pas et ne compte pas dans les 3 suivies.
        boolean started = Requests.start(world, store, ref, player, state, village, t, id, Long.MAX_VALUE);
        if (started) {
            // Village autonome : le conseil ne la tiendra pas pour faite à la place du joueur.
            dev.nakasar.hytale.peuples.world.Autonomy.masterTaken(world, store, village, w);
        }
        return started;
    }

    /** Matériaux qui manquent au dépôt pour le chantier d'amélioration (id → quantité), ou null si le dépôt manque. */
    public static java.util.Map<String, Integer> missing(World world, Village village, Workshop.Upgrade up) {
        java.util.Map<String, Integer> deposit = Villages.depositContents(world, village);
        if (deposit == null) {
            return null;
        }
        java.util.Map<String, Integer> out = new java.util.LinkedHashMap<>();
        for (VillageLayout.Material m : up.materials()) {
            int have = deposit.getOrDefault(m.itemId(), 0);
            if (have < m.quantity()) {
                out.put(m.itemId(), m.quantity() - have);
            }
        }
        return out;
    }

    /** Lance le chantier d'amélioration : matériaux pris au dépôt, travaux pendant {@code Hours} heures de jeu. */
    public static boolean startUpgrade(World world, Store<EntityStore> store, Ref<EntityStore> ref, PlayerRef player, Village village, Workshop w) {
        WorkshopState ws = village.workshop(w.getId());
        if (next(village, ws) != Next.MATERIALS) {
            player.sendMessage(Message.translation(KEYS + "upgradeNotYet"));
            return false;
        }
        if (!canTake(store, ref, village)) {
            player.sendMessage(Message.translation(KEYS + "locked").param("rank", Message.translation(TAKE_RANK.nameKey())));
            return false;
        }
        Workshop.Upgrade up = w.upgrade(ws.level() + 1);
        if (up == null) {
            return false;
        }
        java.util.Map<String, Integer> missing = missing(world, village, up);
        if (missing == null) {
            player.sendMessage(Message.translation("nakasar_peuples.board.depositMissing"));
            return false;
        }
        if (!missing.isEmpty()) {
            Message list = Message.empty();
            boolean first = true;
            for (java.util.Map.Entry<String, Integer> e : missing.entrySet()) {
                if (!first) {
                    list.insert(", ");
                }
                first = false;
                list.insert(Message.translation(KEYS + "materialLine").param("count", e.getValue())
                        .param("item", dev.nakasar.hytale.peuples.village.VillageBoard.itemName(e.getKey())));
            }
            player.sendMessage(Message.translation(KEYS + "upgradeMissing").param("list", list));
            return false;
        }
        com.hypixel.hytale.server.core.inventory.container.ItemContainer chest = Villages.depositChest(world, village);
        for (VillageLayout.Material m : up.materials()) {
            Requests.take(chest, m.itemId(), m.quantity());
        }
        long now = GameClock.seconds(store);
        ws.startUpgrade(now, now + up.hours() * 3600L);
        Message m = Message.translation(KEYS + "upgradeStarted").param("building", Message.translation(w.nameKey()))
                .param("level", Message.translation(KEYS + "levelShort." + up.level())).param("hours", up.hours());
        Chantiers.announce(world, village, m, null, NotificationStyle.Default);
        PeuplesPlugin.get().getLogger().atInfo().log("Peuples : chantier du bâtiment %s vers le niveau %d lancé par %s (%s)",
                w.getId(), up.level(), player.getUsername(), village.name());
        return true;
    }

    /** Fin du chantier d'amélioration : niveau suivant, jauge à zéro, commandes retirées, décor posé, annonce. */
    public static void finishUpgrade(World world, Store<EntityStore> store, Village village, Workshop w, WorkshopState ws) {
        int level = Math.min(MAX_LEVEL, ws.level() + 1);
        ws.clearUpgrade();
        ws.setLevel(level);
        ws.setKnowledge(0);
        ws.setMasterDone(false);
        draw(store, village, w, ws, true);
        Workshop.Upgrade up = w.upgrade(level);
        if (up != null && ws.hasBoard()) {
            if (w.isAnnex()) {
                dev.nakasar.hytale.peuples.annex.Annexes.placeDecor(world, village, w, ws.board(), up.decor());
            } else {
                placeDecor(world, ws.board(), up.decor(), decorTurn(village, w));
            }
        }
        // Nouvelle apparence du bâtiment pour son niveau (Kevin, 2026-11-17 : un bâtiment à niveaux ne change d'apparence
        // qu'à sa propre montée de niveau) : prefab plus grand recollé sur place, panneau et décor reposés.
        if (w.isAnnex()) {
            dev.nakasar.hytale.peuples.annex.Annexes.afterLevel(world, village, w);
        } else if (!w.isHamlet()) {
            dev.nakasar.hytale.peuples.village.Rebuilds.afterLevel(world, village, w);
        }
        Message name = Message.translation(w.nameKey());
        Message levelName = Message.translation(KEYS + "level." + level);
        Chantiers.announce(world, village, Message.translation(KEYS + "levelUp").param("building", name).param("level", levelName),
                Message.translation(KEYS + "levelUpTitle").param("building", name).param("level", levelName), NotificationStyle.Success);
        PeuplesPlugin.get().getLogger().atInfo().log("Peuples : bâtiment %s au niveau %d (%s)", w.getId(), level, village.name());
    }

    /** Pose le décor vanilla d'un niveau ({@code "dx dy dz lacet Bloc"} relatifs au panneau), seulement dans l'air. */
    public static void placeDecor(World world, int[] origin, String[] decor) {
        placeDecor(world, origin, decor, 0);
    }

    /**
     * Quarts de tour du bâtiment de métier `w` depuis le plan type (village à placement libre) : son décor, situé par
     * rapport au panneau dans les données, tourne avec lui.
     */
    public static int decorTurn(Village village, Workshop w) {
        dev.nakasar.hytale.peuples.village.VillageLayout layout = dev.nakasar.hytale.peuples.village.Chantiers.layout(village);
        dev.nakasar.hytale.peuples.village.Placing t = layout == null ? null : layout.placing(w.building());
        return t == null ? 0 : t.rot();
    }

    /** Comme {@link #placeDecor(World, int[], String[])}, décalages et lacets tournés de `turn` quarts de tour. */
    public static void placeDecor(World world, int[] origin, String[] decor, int turn) {
        ChunkStore chunks = world.getChunkStore();
        for (String line : decor) {
            String[] p = line.trim().split("\\s+");
            if (p.length < 5) {
                continue;
            }
            try {
                int[] off = dev.nakasar.hytale.peuples.village.Placing.rotate(Integer.parseInt(p[0]), Integer.parseInt(p[2]), turn);
                int x = origin[0] + off[0];
                int y = origin[1] + Integer.parseInt(p[1]);
                int z = origin[2] + off[1];
                int rot = Integer.parseInt(p[3]);
                if (turn != 0 && rot >= 0 && rot < 4) {
                    rot = (rot + turn) & 3;
                }
                String current = Blocks.name(chunks, x, y, z);
                if (Blocks.id(chunks, x, y, z) != Blocks.UNLOADED && (current == null || Terrain.isVegetation(current))
                        && Blocks.name(chunks, x, y - 1, z) != null) {
                    Blocks.set(chunks, x, y, z, p[4], rot);
                }
            } catch (NumberFormatException ignored) {
                // Ligne mal formée : ValidateAssets la signale.
            }
        }
    }

    // ---- Spécialités (étape 3) ----

    /** Pourquoi le joueur ne peut pas (re)choisir la spécialité : clé de message, ou null s'il le peut. */
    public static Message specialtyBlock(Store<EntityStore> store, Ref<EntityStore> ref, Village village, WorkshopState ws) {
        if (ws.level() < SPECIALTY_LEVEL) {
            return Message.translation(KEYS + "specialtyLevel");
        }
        if (!Reputations.rank(store, ref, village).atLeast(SPECIALTY_RANK)) {
            return Message.translation(KEYS + "specialtyRank").param("rank", Message.translation(SPECIALTY_RANK.nameKey()));
        }
        if (ws.upgrading()) {
            return Message.translation(KEYS + "specialtyWorks");
        }
        int left = reconvertDaysLeft(store, ws);
        if (ws.specialty() != null && left > 0) {
            return Message.translation(KEYS + "specialtyCooldown").param("days", left);
        }
        return null;
    }

    /** Jours avant la prochaine reconversion possible (0 : maintenant). */
    public static int reconvertDaysLeft(Store<EntityStore> store, WorkshopState ws) {
        if (ws.reconverted() == Long.MIN_VALUE) {
            return 0;
        }
        return (int) Math.max(0, ws.reconverted() + RECONVERT_DAYS - GameClock.day(store));
    }

    /**
     * Le joueur choisit la spécialité `specialtyId` du bâtiment (niveau II, rang Ami), pour tout le village. Changer une
     * spécialité déjà choisie est une reconversion : une fois tous les {@value #RECONVERT_DAYS} jours, le savoir-faire du
     * niveau retombe à 0 et la commande de maître est à refaire. Les bêtes de l'enclos changent aussitôt.
     */
    public static boolean chooseSpecialty(World world, Store<EntityStore> store, Ref<EntityStore> ref, PlayerRef player, Village village,
                                          Workshop w, String specialtyId) {
        WorkshopState ws = village.workshop(w.getId());
        Workshop.Specialty spec = w.specialty(specialtyId);
        if (spec == null) {
            player.sendMessage(Message.translation(KEYS + "specialtyUnknown").param("id", String.valueOf(specialtyId)));
            return false;
        }
        if (spec.id().equals(ws.specialty())) {
            return false;
        }
        Message block = specialtyBlock(store, ref, village, ws);
        if (block != null) {
            player.sendMessage(block);
            return false;
        }
        Message lacking = Projects.specialtyMissing(world, village, spec);
        if (lacking != null) {
            player.sendMessage(Message.translation(KEYS + "specialtyRequires").param("list", lacking));
            return false;
        }
        Workshop twin = twinWith(village, w, spec.id());
        if (twin != null) {
            player.sendMessage(Message.translation(KEYS + "specialtyTwin").param("building", Message.translation(twin.nameKey())));
            return false;
        }
        // Équilibre : une spécialité rare (la troisième d'un bâtiment) est un choix ambitieux, payé en Ambition.
        boolean rare = dev.nakasar.hytale.peuples.equilibre.Prosperity.rare(w, spec.id())
                && dev.nakasar.hytale.peuples.equilibre.Prosperity.applies(village);
        if (rare && !dev.nakasar.hytale.peuples.equilibre.Prosperity.spend(village, dev.nakasar.hytale.peuples.equilibre.Prosperity.COST_RARE)) {
            player.sendMessage(Message.translation(dev.nakasar.hytale.peuples.equilibre.Prosperity.KEYS + "why.ambition")
                    .param("cost", dev.nakasar.hytale.peuples.equilibre.Prosperity.COST_RARE));
            return false;
        }
        if (rare) {
            dev.nakasar.hytale.peuples.equilibre.Prosperity.helped(village, 0, 0, GameClock.day(store));
        }
        boolean reconvert = ws.specialty() != null;
        ws.setSpecialty(spec.id());
        if (reconvert) {
            ws.setReconverted(GameClock.day(store));
            ws.setKnowledge(0);
            ws.setMasterDone(false);
            ws.nextRound();
        }
        draw(store, village, w, ws, true);
        Livestock.changed(store, village, w);
        Message m = Message.translation(KEYS + (reconvert ? "specialtyConverted" : "specialtyChosen"))
                .param("player", player.getUsername()).param("building", Message.translation(w.nameKey()))
                .param("specialty", Message.translation(spec.nameKey()));
        Chantiers.announce(world, village, m, null, NotificationStyle.Success);
        PeuplesPlugin.get().getLogger().atInfo().log("Peuples : %s choisit la spécialité %s pour %s (%s, reconversion %s)",
                player.getUsername(), spec.id(), w.getId(), village.name(), reconvert);
        return true;
    }

    /**
     * Les élevages du même genre (enclos de base et deuxièmes élevages des emplacements libres) qui ont déjà la
     * spécialité `specialtyId` : le premier trouvé, ou null. GDD : chaque élevage a une spécialité différente.
     */
    public static Workshop twinWith(Village village, Workshop w, String specialtyId) {
        String root = w.twin() != null ? w.twin() : w.getId();
        for (Workshop other : Workshop.forLayout(village.layout())) {
            if (other == w || !(root.equals(other.getId()) || root.equals(other.twin()))) {
                continue;
            }
            if (!village.isBuilt(other.building())) {
                continue;
            }
            if (specialtyId.equals(village.workshop(other.getId()).specialty())) {
                return other;
            }
        }
        return null;
    }

    // ---- Boutiques et Part de l'Hôte (étape 4) ----

    /** Rang qui ouvre le lot quotidien de la Part de l'Hôte (niveau III). */
    public static final Rank SHARE_RANK = Rank.HOTE;

    /** Niveau de boutique ouvert par le rang : Toléré I, Ami II, Hôte (et au-delà) III ; 0 en dessous de Toléré. */
    public static int rankLevel(Rank rank) {
        if (rank.atLeast(Rank.HOTE)) {
            return 3;
        }
        if (rank.atLeast(Rank.AMI)) {
            return 2;
        }
        return rank.atLeast(Rank.TOLERE) ? 1 : 0;
    }

    /** Niveau de boutique que voit le joueur : son rang, sans dépasser le niveau du bâtiment (0 : fermée). */
    public static int shopLevel(Store<EntityStore> store, Ref<EntityStore> ref, Village village, WorkshopState ws) {
        return Math.min(ws.level(), rankLevel(Reputations.rank(store, ref, village)));
    }

    /** Boutique du niveau `level` du bâtiment : celle de la spécialité aux niveaux II et III, sinon la base. */
    public static String shop(Workshop w, WorkshopState ws, int level) {
        if (level <= 0) {
            return null;
        }
        Workshop.Specialty spec = level >= 2 ? w.specialty(ws.specialty()) : null;
        String id = spec == null ? null : spec.shop(level);
        return id != null ? id : w.baseShop();
    }

    /** Vrai si la boutique tient : son villageois est là (il revient au matin). */
    public static boolean keeperPresent(Village village, Workshop w) {
        if (w.isHamlet()) {
            return true; // le tenancier vit au lieu-dit (il apparaît quand un joueur approche)
        }
        if (w.isMarket()) {
            return dev.nakasar.hytale.peuples.request.Criers.merchantPresent(village);
        }
        VillageLayout.Job job = job(village, w);
        if (job != null && w.isAnnex()) {
            return dev.nakasar.hytale.peuples.village.Villagers.presentAt(village, w.getId(), job.id());
        }
        return job != null && dev.nakasar.hytale.peuples.village.Villagers.present(village, job.id());
    }

    /** Ouvre la boutique du bâtiment au niveau que voit le joueur. Thread du monde. */
    public static boolean openShop(Store<EntityStore> store, Ref<EntityStore> ref, PlayerRef player, Village village, Workshop w) {
        WorkshopState ws = village.workshop(w.getId());
        if (!keeperPresent(village, w)) {
            player.sendMessage(Message.translation(KEYS + "shopAbsent").param("hour", GameClock.MORNING));
            return false;
        }
        if (!Inputs.running(village, w)) {
            // Atelier à l'arrêt : ses ressources du matin manquaient au dépôt.
            player.sendMessage(Message.translation(KEYS + "shopStopped").param("list", Inputs.list(Inputs.needs(village, w))));
            return false;
        }
        int level = shopLevel(store, ref, village, ws);
        Message lacking = level >= 2 ? Projects.specialtyMissing(store.getExternalData().getWorld(), village, w.specialty(ws.specialty())) : null;
        if (lacking != null) {
            // La ressource de la spécialité manque (accès perdu) : seule la boutique de base reste ouverte.
            player.sendMessage(Message.translation(KEYS + "shopRequires").param("list", lacking));
            level = 1;
        }
        String id = shop(w, ws, level);
        if (id == null) {
            player.sendMessage(Message.translation(KEYS + "shopRank").param("rank", Message.translation(Rank.TOLERE.nameKey())));
            return false;
        }
        return dev.nakasar.hytale.peuples.reputation.Shops.open(store, ref, player, village, id);
    }

    /** Lot du jour de la Part de l'Hôte, ou null (niveau III avec une spécialité qui en a un). */
    public static Workshop.Specialty shareSpecialty(Workshop w, WorkshopState ws) {
        Workshop.Specialty spec = ws.level() >= 3 ? w.specialty(ws.specialty()) : null;
        return spec != null && spec.shareItem() != null ? spec : null;
    }

    /** Pourquoi le joueur ne peut pas prendre sa Part de l'Hôte, ou null s'il le peut. */
    public static Message shareBlock(Store<EntityStore> store, Ref<EntityStore> ref, PlayerRef player, Village village, Workshop w) {
        WorkshopState ws = village.workshop(w.getId());
        if (shareSpecialty(w, ws) == null) {
            return Message.translation(KEYS + "shareLevel");
        }
        if (!Inputs.running(village, w)) {
            return Message.translation(KEYS + "shopStopped").param("list", Inputs.list(Inputs.needs(village, w)));
        }
        Message lacking = Projects.specialtyMissing(store.getExternalData().getWorld(), village, w.specialty(ws.specialty()));
        if (lacking != null) {
            return Message.translation(KEYS + "shopRequires").param("list", lacking);
        }
        if (!Reputations.rank(store, ref, village).atLeast(SHARE_RANK)) {
            return Message.translation(KEYS + "shareRank").param("rank", Message.translation(SHARE_RANK.nameKey()));
        }
        if (ws.shareTaken(GameClock.day(store), player.getUuid().toString())) {
            return Message.translation(KEYS + "shareTaken").param("hour", GameClock.MORNING);
        }
        return null;
    }

    /**
     * Le joueur prend son lot du jour dans la caisse de la Part de l'Hôte (GDD, étape 4 ; Kevin : « une caisse où le
     * bâtiment dépose chaque matin un petit lot de sa production pour les Hôtes ») : niveau III, rang Hôte, un lot par
     * joueur et par jour de jeu. Le lot tombe à ses pieds si son inventaire est plein. Thread du monde.
     */
    public static boolean takeShare(Store<EntityStore> store, Ref<EntityStore> ref, PlayerRef player, Village village, Workshop w) {
        Message block = shareBlock(store, ref, player, village, w);
        if (block != null) {
            player.sendMessage(block);
            return false;
        }
        WorkshopState ws = village.workshop(w.getId());
        Workshop.Specialty spec = shareSpecialty(w, ws);
        ws.takeShare(GameClock.day(store), player.getUuid().toString());
        Requests.give(store, ref, new com.hypixel.hytale.server.core.inventory.ItemStack(spec.shareItem(), spec.shareQuantity()));
        notify(player, Message.translation(KEYS + "shareGiven").param("quantity", spec.shareQuantity())
                .param("item", dev.nakasar.hytale.peuples.village.VillageBoard.itemName(spec.shareItem())), NotificationStyle.Success);
        return true;
    }

    // ---- Spécialités de garde en raid (étape 5) ----

    /** Renfort d'un village en raid : gardes de plus au cœur, points où poster des gardes, PV des gardes. */
    public record RaidBonus(int guards, List<int[]> posts, float health) {
        public static final RaidBonus NONE = new RaidBonus(0, List.of(), 1f);
    }

    /**
     * Renfort des spécialités de garde du village : pour chaque bâtiment ouvert au niveau II ou plus avec une spécialité
     * qui a un effet en raid. Au niveau III, ses gardes (au cœur ou postés) prennent +1. Les PV se multiplient.
     * Les postes sont le centre du bâtiment, en coordonnées du monde (x, z).
     */
    public static RaidBonus raidBonus(Village village) {
        int guards = 0;
        float health = 1f;
        List<int[]> posts = new ArrayList<>();
        VillageLayout layout = Chantiers.layout(village);
        for (Workshop w : opened(village)) {
            WorkshopState ws = village.workshop(w.getId());
            Workshop.Specialty spec = ws.level() >= SPECIALTY_LEVEL ? w.specialty(ws.specialty()) : null;
            Workshop.Raid raid = spec == null ? null : spec.raid();
            if (raid == null) {
                continue;
            }
            int extra = ws.level() >= 3 ? 1 : 0;
            if (raid.guards() > 0) {
                guards += raid.guards() + extra;
            }
            health *= raid.health();
            if (raid.posted() > 0 && layout != null) {
                for (VillageLayout.Building b : layout.buildings()) {
                    if (b.id().equals(w.building())) {
                        int[] r = dev.nakasar.hytale.peuples.village.BuildingPaliers.current(village, layout, b).rect();
                        int cx = village.x() + Math.floorDiv(r[0] + r[1], 2);
                        int cz = village.z() + Math.floorDiv(r[2] + r[3], 2);
                        for (int i = 0; i < raid.posted() + extra; i++) {
                            posts.add(new int[] {cx, cz});
                        }
                    }
                }
            }
        }
        guards += Projects.raidGuards(village); // Caserne : 1 + son niveau
        return guards == 0 && posts.isEmpty() && health == 1f ? RaidBonus.NONE : new RaidBonus(guards, posts, health);
    }

    /** Ligne de type d'une commande pour la version texte. */
    static Message typeName(RequestType type) {
        return Message.translation(type.nameKey());
    }

    /** Notification courte au joueur. */
    static void notify(PlayerRef player, Message m, NotificationStyle style) {
        NotificationUtil.sendNotification(player.getPacketHandler(), m, style);
    }
}
