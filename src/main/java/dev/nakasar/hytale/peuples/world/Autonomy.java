package dev.nakasar.hytale.peuples.world;

import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.NotificationStyle;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import dev.nakasar.hytale.peuples.PeuplesPlugin;
import dev.nakasar.hytale.peuples.annex.Annexes;
import dev.nakasar.hytale.peuples.request.GameClock;
import dev.nakasar.hytale.peuples.request.Requests;
import dev.nakasar.hytale.peuples.village.AnnexState;
import dev.nakasar.hytale.peuples.village.ChantierState;
import dev.nakasar.hytale.peuples.village.Chantiers;
import dev.nakasar.hytale.peuples.village.PlotState;
import dev.nakasar.hytale.peuples.village.Plots;
import dev.nakasar.hytale.peuples.village.Repairs;
import dev.nakasar.hytale.peuples.village.Terrain;
import dev.nakasar.hytale.peuples.village.Tiers;
import dev.nakasar.hytale.peuples.village.Village;
import dev.nakasar.hytale.peuples.village.VillageLayout;
import dev.nakasar.hytale.peuples.village.Villages;
import dev.nakasar.hytale.peuples.village.WorkshopState;
import dev.nakasar.hytale.peuples.workshop.Inputs;
import dev.nakasar.hytale.peuples.workshop.Livestock;
import dev.nakasar.hytale.peuples.workshop.Projects;
import dev.nakasar.hytale.peuples.workshop.Workshop;
import dev.nakasar.hytale.peuples.workshop.Workshops;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Les villages qui grandissent seuls (Kevin, 22 novembre 2026 : « qu'un village puisse progresser par lui-même en
 * accumulant les ressources nécessaires, établisse ses routes commerciales, construise ses bâtiments, monte de palier,
 * progresse son essor »). Document de conception : https://claude.ai/artifact/WYnNUNiD3EvpegixLFt1m7.
 * <ul>
 *   <li><b>Récolte</b> (chaque matin, dépôts chargés par la veille) : le village verse à son dépôt les matériaux de
 *   construction de son peuple qu'il met de côté (chantier du palier suivant, montée d'atelier prête, projet de terrain
 *   choisi par le conseil, avant-poste prévu) au rythme de {@link #days} jours par palier, plus les ressources du jour de
 *   ses ateliers quand ce sont des matériaux de son peuple. Jamais de luxe : les luxes viennent des routes.</li>
 *   <li><b>Essor</b> : {@link #essorPerDay} par jour, pour qu'un village seul passe les paliers en 20, 55 puis 100 jours de
 *   jeu (Kevin). Les demandes des joueurs, les caravanes et les lieux-dits s'y ajoutent.</li>
 *   <li><b>Conseil du matin</b> : savoir-faire des ateliers qui tournent ({@value #KNOWLEDGE_PER_DAY} par jour),
 *   commande de maître tenue pour faite au bout de {@value #MASTER_DAYS} jours, montée lancée quand les matériaux sont
 *   là, spécialité et projet de terrain choisis selon les besoins (les siens, ceux qu'il a appris, ceux de ses
 *   partenaires) puis ses relations commerciales, et au plus {@value #ANNEX_MAX} avant-postes fondés seuls au bourg.
 *   Un bâtiment brûlé passe avant tout : ses matériaux de réparation sont mis de côté en premier et le conseil lance
 *   la réparation dès qu'ils sont au dépôt ({@link Repairs}, Kevin, 23 novembre 2026).
 *   Les joueurs gardent la main : {@value #PLAYER_DAYS} jours pour choisir avant le conseil, et un choix de joueur n'est
 *   jamais défait.</li>
 * </ul>
 * Réglage par monde ({@code /monde veille --autonomie on|off}, partie Calendar du registre) ; sans réglage, la propriété
 * JVM {@value #PROP_ON}, sinon active.
 *
 * <p>État sauvé ({@link WorldLifeRegistry.Part#AUTONOMY}) : {@code M:village|atelier} jour où la commande de maître est
 * devenue possible, {@code S:village|atelier} jour où la spécialité est devenue possible, {@code O:village|terrain} jour
 * où le terrain s'est ouvert libre, {@code P:village|terrain} projet réservé par le conseil, {@code PL:village} dernier
 * terrain réservé, {@code A:village} avant-poste prévu (atelier|essai), {@code AL:village} dernier avant-poste fondé.
 */
public final class Autonomy {

    public static final String KEYS = WorldLife.KEYS + "autonomy.";
    public static final String PROP_ON = "nakasar.peuples.autonomie";
    /** Propriétaire d'un avant-poste fondé par le conseil (champ Owner de l'avant-poste). */
    public static final String OWNER = "village";

    private static final String KEY_ON = "autonomie";

    /**
     * Jours de jeu visés par palier sans joueur : 0 → 1, 1 → 2, 2 → 3. Kevin (1er décembre 2026) : ~175 jours jusqu'au
     * bourg, environ une semaine réelle (un jour de jeu dure 48 minutes réelles).
     */
    private static final int[] DAYS = {20, 55, 100};
    /** Savoir-faire gagné par jour par un atelier qui tourne. */
    public static final int KNOWLEDGE_PER_DAY = 10;
    /** Jours d'attente de la commande de maître avant que le conseil la tienne pour faite. */
    public static final int MASTER_DAYS = 5;
    /** Jours pendant lesquels une commande de maître prise par un joueur lui reste (le conseil ne la tient pas pour faite). */
    public static final int MASTER_TAKEN_DAYS = 10;
    /** Jours d'échec du chantier d'un terrain du conseil avant qu'il le rende. */
    public static final int PLOT_FAIL_DAYS = 3;
    /** Jours laissés aux joueurs pour choisir une spécialité ou un projet avant le conseil. */
    public static final int PLAYER_DAYS = 3;
    /** Jours entre deux terrains réservés par le conseil. */
    public static final int PLOT_EVERY = 3;
    /** Avant-postes fondés seuls au plus par village (Kevin). */
    public static final int ANNEX_MAX = 2;
    /** Palier où le conseil fonde des avant-postes. */
    public static final int ANNEX_TIER = 3;
    /** Jours entre deux avant-postes fondés seuls. */
    public static final int ANNEX_EVERY = 4;
    /** Directions essayées autour du village pour un avant-poste. */
    static final int ANNEX_TRIES = 12;
    /** Routes autonomes au plus par village (au lieu du plafond du monde). */
    public static final int ROUTES_PER_VILLAGE = 2;

    /** Matériaux de construction de chaque peuple, par plan (calculés une fois). */
    private static final Map<String, Set<String>> HARVESTABLE = new ConcurrentHashMap<>();
    /** Terrains du conseil sans matériaux ce jour (pas de nouvelle tenue pour ça avant demain). */
    private static final Map<String, Long> SHORT = new ConcurrentHashMap<>();

    private Autonomy() {
    }

    // ---- Réglages ----

    public static boolean on(World world) {
        String v = WorldLife.registry(world).get(WorldLifeRegistry.Part.CALENDAR, KEY_ON);
        if (v == null) {
            v = System.getProperty(PROP_ON);
        }
        return v == null || !v.trim().equalsIgnoreCase("false");
    }

    public static void setOn(World world, boolean value) {
        WorldLife.registry(world).put(WorldLifeRegistry.Part.CALENDAR, KEY_ON, Boolean.toString(value));
    }

    /** Jours de jeu visés sans joueur pour passer du palier `tier` au suivant. */
    public static int days(int tier) {
        return DAYS[Math.max(0, Math.min(DAYS.length - 1, tier))];
    }

    /** Essor gagné seul chaque jour au palier `tier` (0 au bourg). */
    public static int essorPerDay(int tier) {
        int threshold = Tiers.threshold(tier);
        return threshold <= 0 ? 0 : (threshold + days(tier) - 1) / days(tier);
    }

    private static WorldLifeRegistry reg(World world) {
        return WorldLife.registry(world);
    }

    /** Dernier contenu lu du dépôt d'un village (récolte sans dépôt chargé). */
    private static final String SEEN = "D:";

    static String encode(Map<String, Integer> items) {
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, Integer> e : items.entrySet()) {
            if (e.getValue() > 0) {
                b.append(b.length() == 0 ? "" : ",").append(e.getKey()).append(':').append(e.getValue());
            }
        }
        return b.toString();
    }

    static Map<String, Integer> decode(String s) {
        Map<String, Integer> out = new HashMap<>();
        if (s == null || s.isEmpty()) {
            return out;
        }
        for (String part : s.split(",")) {
            int cut = part.lastIndexOf(':');
            if (cut > 0) {
                try {
                    out.merge(part.substring(0, cut), Integer.parseInt(part.substring(cut + 1)), Integer::sum);
                } catch (NumberFormatException ignored) {
                    // entrée abîmée
                }
            }
        }
        return out;
    }

    private static String get(World world, String key) {
        return reg(world).get(WorldLifeRegistry.Part.AUTONOMY, key);
    }

    private static void put(World world, String key, String value) {
        reg(world).put(WorldLifeRegistry.Part.AUTONOMY, key, value);
    }

    private static long getLong(World world, String key) {
        return reg(world).getLong(WorldLifeRegistry.Part.AUTONOMY, key, Long.MIN_VALUE);
    }

    /** Jours écoulés depuis le jour noté sous `key` ; {@link Long#MAX_VALUE} si rien n'est noté (jamais arrivé). */
    private static long elapsed(World world, String key, long day) {
        long d = getLong(world, key);
        return d == Long.MIN_VALUE ? Long.MAX_VALUE : day - d;
    }

    /** Jour noté sous `key`, noté à `day` s'il ne l'était pas. */
    private static long since(World world, String key, long day) {
        long d = getLong(world, key);
        if (d == Long.MIN_VALUE) {
            put(world, key, Long.toString(day));
            return day;
        }
        return d;
    }

    private static boolean grows(Village v) {
        return !v.isHamlet() && Chantiers.layout(v) != null;
    }

    // ---- Récolte et essor (matin, avant les besoins) ----

    /** Récolte et essor du jour de chaque village. Thread du monde, dépôts chargés. */
    static void harvest(World world, Store<EntityStore> store, long day) {
        if (!on(world)) {
            return;
        }
        for (Village v : new ArrayList<>(Villages.registry(world).all())) {
            if (!grows(v)) {
                continue;
            }
            Map<String, Integer> goods = harvestOf(world, v);
            if (!goods.isEmpty()) {
                List<ItemStack> stacks = new ArrayList<>();
                for (Map.Entry<String, Integer> e : goods.entrySet()) {
                    stacks.add(new ItemStack(e.getKey(), e.getValue()));
                }
                TradeRoutes.deliver(world, v, stacks);
                log("récolte de %s : %s", v.id(), goods);
            }
            if (v.tier() < Tiers.MAX) {
                // Prospérité : essor plein au-dessus de 50, moitié de 30 à 50, arrêté dessous ou conseil paralysé.
                int essor = dev.nakasar.hytale.peuples.equilibre.Prosperity.essorToday(v, essorPerDay(v.tier()), day);
                if (essor > 0) {
                    Villages.addEssor(v, essor);
                }
            }
        }
    }

    /** Ce que le village récolte ce matin (objet → quantité). */
    public static Map<String, Integer> harvestOf(World world, Village v) {
        Map<String, Integer> out = new LinkedHashMap<>();
        Set<String> ours = harvestable(v);
        if (ours.isEmpty()) {
            return out;
        }
        Map<String, Integer> deposit = Villages.depositContents(world, v);
        if (deposit == null) {
            // Dépôt pas lisible (section pas chargée, sans joueur) : on compte sur le dernier contenu vu ; la récolte
            // attend alors dans la boîte du village (TradeRoutes.deliver) et entre au dépôt dès qu'il est chargé.
            deposit = decode(get(world, SEEN + v.id()));
        } else {
            put(world, SEEN + v.id(), encode(deposit));
        }
        Map<String, Integer> have = new HashMap<>(deposit);
        TradeRoutes.inbox(world, v).forEach((k, q) -> have.merge(k, q, Integer::sum));
        int days = days(v.tier());
        Map<String, Integer> target = new LinkedHashMap<>();
        for (VillageLayout.Material m : saving(world, v)) {
            if (ours.contains(m.itemId())) {
                target.merge(m.itemId(), m.quantity(), Integer::sum);
            }
        }
        Map<String, Integer> rate = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> e : target.entrySet()) {
            rate.put(e.getKey(), Math.max(1, (e.getValue() + days - 1) / days));
        }
        // Ressources du jour des ateliers ouverts, quand ce sont des matériaux du peuple : deux jours d'avance.
        for (Workshop w : Workshops.opened(v)) {
            for (Map.Entry<String, Integer> e : Inputs.needs(v, w).entrySet()) {
                if (ours.contains(e.getKey())) {
                    target.merge(e.getKey(), 2 * e.getValue(), Integer::sum);
                    rate.merge(e.getKey(), e.getValue(), Integer::sum);
                }
            }
        }
        // Concurrence : les voisins proches puisent aux mêmes gisements (part des ressources, equilibre/Prosperity).
        double share = dev.nakasar.hytale.peuples.equilibre.Prosperity.share(world, v);
        for (Map.Entry<String, Integer> e : target.entrySet()) {
            int missing = e.getValue() - have.getOrDefault(e.getKey(), 0);
            if (missing > 0) {
                int r = Math.max(1, (int) Math.round(rate.getOrDefault(e.getKey(), 1) * share));
                out.put(e.getKey(), Math.min(missing, r));
            }
        }
        return out;
    }

    /** Matériaux que le village met de côté : chantier du palier suivant, montées prêtes, projets et avant-poste du conseil. */
    static List<VillageLayout.Material> saving(World world, Village v) {
        List<VillageLayout.Material> out = new ArrayList<>();
        VillageLayout layout = Chantiers.layout(v);
        if (layout == null) {
            return out;
        }
        // Bâtiment brûlé : sa réparation d'abord (Kevin, 23 novembre 2026), avant le palier suivant.
        VillageLayout.Building ruin = ruinToRepair(v);
        if (ruin != null) {
            out.addAll(Repairs.cost(v, layout, ruin));
        }
        if (v.tier() < Tiers.MAX && v.chantier() == null) {
            VillageLayout.Chantier c = layout.chantier(v.tier() + 1);
            if (c != null) {
                out.addAll(List.of(c.materials()));
            }
        }
        for (Workshop w : Workshops.opened(v)) {
            WorkshopState ws = v.workshopIfPresent(w.getId());
            if (ws == null || w.isHamlet()) {
                continue;
            }
            Workshops.Next next = Workshops.next(v, ws);
            if (next == Workshops.Next.MASTER || next == Workshops.Next.MATERIALS) {
                Workshop.Upgrade up = w.upgrade(ws.level() + 1);
                if (up != null) {
                    out.addAll(List.of(up.materials()));
                }
            }
        }
        for (VillageLayout.Plot plot : Plots.plots(v)) {
            String reserved = get(world, "P:" + v.id() + "|" + plot.id());
            PlotState s = v.plot(plot.id());
            if (reserved != null && reserved.equals(s.project()) && !s.working()) {
                out.addAll(List.of(plot.materials()));
            }
        }
        // Terrains réservés par un engagement des échanges nés des besoins (TradeNeeds, état BUILD).
        for (TradeNeeds.Pledge pl : TradeNeeds.pledgesOf(world, v)) {
            if (pl.state != TradeNeeds.State.BUILD) {
                continue;
            }
            for (VillageLayout.Plot plot : Plots.plots(v)) {
                PlotState s = v.plot(plot.id());
                if (pl.building.equals(s.project()) && !s.working() && get(world, "P:" + v.id() + "|" + plot.id()) == null) {
                    out.addAll(List.of(plot.materials()));
                }
            }
        }
        AnnexPlan plan = AnnexPlan.of(get(world, "A:" + v.id()));
        Workshop annex = plan == null ? null : Workshop.get(plan.workshop);
        if (annex != null && annex.isAnnex() && !plan.paid) {
            out.addAll(List.of(annex.annex().materials()));
        }
        return out;
    }

    /** Avant-poste prévu : atelier, essais faits, matériaux déjà pris au dépôt. Sauvé « atelier|essai|payé ». */
    static final class AnnexPlan {
        final String workshop;
        int attempt;
        boolean paid;

        AnnexPlan(String workshop, int attempt, boolean paid) {
            this.workshop = workshop;
            this.attempt = attempt;
            this.paid = paid;
        }

        static AnnexPlan of(String value) {
            if (value == null) {
                return null;
            }
            String[] p = value.split("\\|");
            return new AnnexPlan(p[0], p.length > 1 ? parse(p[1]) : 0, p.length > 2 && "1".equals(p[2]));
        }

        String encode() {
            return workshop + "|" + attempt + "|" + (paid ? "1" : "0");
        }
    }

    /** Matériaux de construction du peuple du village : chantiers, terrains, montées d'ateliers, avant-postes ; sans luxe. */
    static Set<String> harvestable(Village v) {
        VillageLayout layout = Chantiers.layout(v);
        if (layout == null) {
            return Set.of();
        }
        return HARVESTABLE.computeIfAbsent(v.layout() + "|" + v.people().name(), k -> {
            Set<String> out = new LinkedHashSet<>();
            for (int t = 1; t <= Tiers.MAX; t++) {
                VillageLayout.Chantier c = layout.chantier(t);
                if (c != null) {
                    for (VillageLayout.Material m : c.materials()) {
                        out.add(m.itemId());
                    }
                }
            }
            for (VillageLayout.Plot p : layout.plots()) {
                for (VillageLayout.Material m : p.materials()) {
                    out.add(m.itemId());
                }
            }
            List<Workshop> all = new ArrayList<>(Workshop.forLayout(v.layout()));
            all.addAll(Workshop.annexes(v.people()));
            for (Workshop w : all) {
                for (int l = 2; l <= Workshops.MAX_LEVEL; l++) {
                    Workshop.Upgrade up = w.upgrade(l);
                    if (up != null) {
                        for (VillageLayout.Material m : up.materials()) {
                            out.add(m.itemId());
                        }
                    }
                }
                if (w.isAnnex()) {
                    for (VillageLayout.Material m : w.annex().materials()) {
                        out.add(m.itemId());
                    }
                }
            }
            out.removeIf(item -> TradeGoods.isLuxury(item) || !TradeGoods.allowed(v.people(), item));
            return out;
        });
    }

    // ---- Conseil du matin (après les ateliers) ----

    /** Décisions du jour de chaque village : ateliers, terrains, avant-poste. Thread du monde, dépôts chargés. */
    static void council(World world, Store<EntityStore> store, long day, Random random) {
        if (!on(world)) {
            return;
        }
        for (Village v : new ArrayList<>(Villages.registry(world).all())) {
            if (!grows(v) || dev.nakasar.hytale.peuples.equilibre.Prosperity.paralysed(v, day)) {
                continue; // succession disputée : le conseil ne décide rien
            }
            try {
                workshops(world, store, v, day);
                plots(world, v, day);
                annexPlan(world, store, v, day);
            } catch (RuntimeException e) {
                PeuplesPlugin.get().getLogger().atWarning().withCause(e).log("Peuples (autonomie) : erreur du conseil de %s", v.id());
            }
        }
    }

    private static void workshops(World world, Store<EntityStore> store, Village v, long day) {
        for (Workshop w : Workshops.opened(v)) {
            if (w.isHamlet() || w.isMarket()) {
                continue;
            }
            WorkshopState ws = v.workshop(w.getId());
            String key = v.id() + "|" + w.getId();
            if (ws.level() >= Workshops.MAX_LEVEL || ws.upgrading()) {
                continue;
            }
            int max = Workshops.threshold(ws.level());
            if (ws.knowledge() < max && Inputs.running(v, w)) {
                ws.setKnowledge(Math.min(max, ws.knowledge()
                        + (int) Math.round(KNOWLEDGE_PER_DAY * dev.nakasar.hytale.peuples.equilibre.Prosperity.knowledgeFactor(v, day))));
                if (ws.knowledge() >= max) {
                    note(world, v, Message.translation(KEYS + "knowledge").param("building", Message.translation(w.nameKey())), null);
                }
            }
            Workshops.Next next = Workshops.next(v, ws);
            if (next == Workshops.Next.MASTER) {
                // Un joueur a pris la commande de maître : elle est à lui ({@value #MASTER_TAKEN_DAYS} jours).
                if (day - since(world, "M:" + key, day) >= MASTER_DAYS && elapsed(world, "MT:" + key, day) >= MASTER_TAKEN_DAYS) {
                    ws.setMasterDone(true);
                    put(world, "M:" + key, null);
                    note(world, v, Message.translation(KEYS + "master").param("building", Message.translation(w.nameKey())), null);
                    next = Workshops.Next.MATERIALS;
                }
            } else {
                put(world, "M:" + key, null);
            }
            if (next == Workshops.Next.MATERIALS) {
                upgrade(world, store, v, w, ws);
            }
            if (ws.level() >= Workshops.SPECIALTY_LEVEL && ws.specialty() == null && !ws.upgrading() && w.specialties().length > 0) {
                if (day - since(world, "S:" + key, day) >= PLAYER_DAYS) {
                    specialty(world, store, v, w, ws, day);
                }
            } else {
                put(world, "S:" + key, null);
            }
        }
    }

    /** Lance la montée de niveau si les matériaux sont au dépôt (comme un joueur, sans rang). */
    /** Un joueur prend la commande de maître de l'atelier (Workshops.takeMaster) : le conseil ne la validera pas à sa place. */
    public static void masterTaken(World world, Store<EntityStore> store, Village v, Workshop w) {
        put(world, "MT:" + v.id() + "|" + w.getId(), Long.toString(GameClock.day(store)));
    }

    private static void upgrade(World world, Store<EntityStore> store, Village v, Workshop w, WorkshopState ws) {
        Workshop.Upgrade up = w.upgrade(ws.level() + 1);
        if (up == null) {
            return;
        }
        Map<String, Integer> missing = Workshops.missing(world, v, up);
        if (missing == null || !missing.isEmpty()) {
            return;
        }
        ItemContainer chest = Villages.depositChest(world, v);
        for (VillageLayout.Material m : up.materials()) {
            Requests.take(chest, m.itemId(), m.quantity());
        }
        long now = GameClock.seconds(store);
        ws.startUpgrade(now, now + up.hours() * 3600L);
        note(world, v, Message.translation(KEYS + "upgrade").param("village", v.name()).param("building", Message.translation(w.nameKey()))
                .param("hours", up.hours()), null);
    }

    /**
     * Spécialité choisie par le conseil (Kevin : « selon les besoins et les relations commerciales ») : celle qui produit
     * un besoin du village ou une nouvelle qu'il a apprise, sinon un besoin d'un partenaire (routes ouvertes d'abord,
     * puis partenaires possibles, du meilleur ami au moins bon), sinon la première possible.
     */
    private static void specialty(World world, Store<EntityStore> store, Village v, Workshop w, WorkshopState ws, long day) {
        List<Workshop.Specialty> valid = new ArrayList<>();
        for (Workshop.Specialty s : w.specialties()) {
            // Spécialité rare (la troisième) : choix d'un joueur seulement, payé en Ambition (equilibre/Prosperity).
            if (s != null && Projects.specialtyMissing(world, v, s) == null && Workshops.twinWith(v, w, s.id()) == null
                    && !dev.nakasar.hytale.peuples.equilibre.Prosperity.rare(w, s.id())) {
                valid.add(s);
            }
        }
        if (valid.isEmpty()) {
            return;
        }
        Workshop.Specialty chosen = threatened(world, v, day) ? defensive(valid) : null;
        if (chosen != null) {
            ws.setSpecialty(chosen.id());
            Workshops.draw(store, v, w, ws, true);
            Livestock.changed(store, v, w);
            note(world, v, Message.translation(KEYS + "defense").param("village", v.name())
                    .param("building", Message.translation(chosen.nameKey())), null);
            return;
        }
        for (Set<String> wanted : wanted(world, v)) {
            for (Workshop.Specialty s : valid) {
                for (String item : wanted) {
                    if (TradeNeeds.shopMakes(s.shop(ws.level()), item)) {
                        chosen = s;
                        break;
                    }
                }
                if (chosen != null) {
                    break;
                }
            }
            if (chosen != null) {
                break;
            }
        }
        if (chosen == null) {
            chosen = valid.get(Math.floorMod((v.id() + w.getId()).hashCode(), valid.size()));
        }
        ws.setSpecialty(chosen.id());
        Workshops.draw(store, v, w, ws, true);
        Livestock.changed(store, v, w);
        note(world, v, Message.translation(KEYS + "specialty").param("village", v.name()).param("building", Message.translation(w.nameKey()))
                .param("specialty", Message.translation(chosen.nameKey())), null);
    }

    /**
     * Ce que le village cherche à produire, par ordre de priorité : ses besoins et ceux qu'il a appris, puis les besoins de
     * ses partenaires de route, puis ceux de ses partenaires possibles du plus ami au moins ami.
     */
    static List<Set<String>> wanted(World world, Village v) {
        List<Set<String>> out = new ArrayList<>();
        Set<String> own = new LinkedHashSet<>();
        for (TradeNeeds.Need n : TradeNeeds.needs(world, v)) {
            own.add(n.item());
        }
        for (TradeNeeds.News n : TradeNeeds.known(world, v)) {
            own.add(n.item());
        }
        out.add(own);
        Set<String> partners = new LinkedHashSet<>();
        for (TradeRoutes.Route r : TradeRoutes.of(world, v)) {
            Village o = Villages.registry(world).byId(r.other(v.id()));
            if (o != null) {
                for (TradeNeeds.Need n : TradeNeeds.needs(world, o)) {
                    partners.add(n.item());
                }
            }
        }
        out.add(partners);
        List<Village> others = new ArrayList<>(TradeRoutes.candidates(world, v));
        others.sort((a, b) -> Integer.compare(Relations.value(world, v, b), Relations.value(world, v, a)));
        Set<String> friends = new LinkedHashSet<>();
        for (Village o : others) {
            for (TradeNeeds.Need n : TradeNeeds.needs(world, o)) {
                friends.add(n.item());
            }
        }
        out.add(friends);
        return out;
    }

    /** Un terrain ouvert et libre depuis {@value #PLAYER_DAYS} jours reçoit un projet du conseil (un tous les {@value #PLOT_EVERY} jours). */
    private static void plots(World world, Village v, long day) {
        for (VillageLayout.Plot plot : Plots.plots(v)) {
            String key = v.id() + "|" + plot.id();
            PlotState s = v.plot(plot.id());
            String reserved = get(world, "P:" + key);
            if (reserved != null && (!reserved.equals(s.project()) || v.isBuilt(reserved))) {
                put(world, "P:" + key, null); // un joueur a choisi autre chose, ou c'est bâti
                unpayPlot(world, v, plot);
            }
            boolean free = Plots.isOpen(v, plot) && s.project() == null && !s.working();
            if (!free) {
                put(world, "O:" + key, null);
                continue;
            }
            long opened = since(world, "O:" + key, day);
            if (day - opened < PLAYER_DAYS || elapsed(world, "PL:" + v.id(), day) < PLOT_EVERY) {
                continue;
            }
            List<VillageLayout.Building> valid = new ArrayList<>();
            for (VillageLayout.Building b : Plots.catalog(v, plot.id())) {
                if (Plots.refusal(world, v, plot.id(), b) == null) {
                    valid.add(b);
                }
            }
            if (valid.isEmpty()) {
                continue;
            }
            // Équilibrage des peuples : un village souvent attaqué bâtit d'abord sa Caserne ; sinon un artisanat de luxe
            // dont il reçoit déjà les matières (il transforme un luxe importé en un autre, exportable).
            VillageLayout.Building chosen = null;
            boolean defense = false;
            if (threatened(world, v, day)) {
                for (VillageLayout.Building b : valid) {
                    if (Projects.DEFENSE.equals(Plots.category(v, b.id()))) {
                        chosen = b;
                        defense = true;
                        break;
                    }
                }
            }
            if (chosen == null) {
                for (VillageLayout.Building b : valid) {
                    Workshop w = Plots.workshop(v, b.id());
                    if (w != null && w.craft() != null && crafts(world, v, w.craft(), day)) {
                        chosen = b;
                        break;
                    }
                }
            }
            for (Set<String> wanted : chosen != null ? List.<Set<String>>of() : wanted(world, v)) {
                for (VillageLayout.Building b : valid) {
                    Workshop w = Plots.workshop(v, b.id());
                    for (String item : wanted) {
                        if (w != null && TradeNeeds.shopMakes(w.baseShop(), item)) {
                            chosen = b;
                            break;
                        }
                    }
                    if (chosen != null) {
                        break;
                    }
                }
                if (chosen != null) {
                    break;
                }
            }
            if (chosen == null) {
                chosen = valid.get(Math.floorMod((v.id() + plot.id()).hashCode(), valid.size()));
            }
            Plots.reserveByVillage(v, plot, chosen.id());
            put(world, "P:" + key, chosen.id());
            put(world, "PL:" + v.id(), Long.toString(day));
            put(world, "O:" + key, null);
            Message building = Message.translation(Chantiers.buildingKey(chosen.id()));
            note(world, v, defense ? Message.translation(KEYS + "defense").param("village", v.name()).param("building", building)
                    : Message.translation(KEYS + "plot").param("village", v.name()).param("plot", plot.id()).param("building", building), null);
            return; // un terrain par jour
        }
    }

    // ---- Défense (équilibrage des peuples) ----

    /** Raids retenus pour juger d'une menace : ceux des {@value #THREAT_DAYS} derniers jours. */
    public static final int THREAT_DAYS = 10;
    /** Raids récents qui suffisent à rendre le village menacé (une seule défaite suffit aussi). */
    public static final int THREAT_RAIDS = 2;
    private static final String RAIDS = "RH:";

    /** Note un raid résolu (joué ou non) : jour et issue, gardés {@value #THREAT_DAYS} jours. */
    public static void raidSeen(World world, Village v, long day, boolean won) {
        StringBuilder sb = new StringBuilder();
        for (long[] r : raids(world, v, day)) {
            sb.append(r[0]).append(r[1] == 1 ? 'w' : 'l').append(',');
        }
        sb.append(day).append(won ? 'w' : 'l');
        put(world, RAIDS + v.id(), sb.toString());
    }

    /** Raids récents du village : {jour, 1 gagné / 0 perdu}. */
    static List<long[]> raids(World world, Village v, long day) {
        List<long[]> out = new ArrayList<>();
        String s = get(world, RAIDS + v.id());
        if (s == null || s.isEmpty()) {
            return out;
        }
        for (String part : s.split(",")) {
            if (part.length() < 2) {
                continue;
            }
            try {
                long d = Long.parseLong(part.substring(0, part.length() - 1));
                if (day - d <= THREAT_DAYS) {
                    out.add(new long[] {d, part.endsWith("w") ? 1 : 0});
                }
            } catch (NumberFormatException ignored) {
                // entrée abîmée : oubliée
            }
        }
        return out;
    }

    /** Village menacé : une défaite ou {@value #THREAT_RAIDS} raids pendant les {@value #THREAT_DAYS} derniers jours. */
    public static boolean threatened(World world, Village v, long day) {
        List<long[]> recent = raids(world, v, day);
        if (recent.size() >= THREAT_RAIDS) {
            return true;
        }
        for (long[] r : recent) {
            if (r[1] == 0) {
                return true;
            }
        }
        return false;
    }

    /** La spécialité qui défend le mieux (gardes, gardes postés, santé des gardes), ou null si aucune ne défend. */
    static Workshop.Specialty defensive(List<Workshop.Specialty> valid) {
        Workshop.Specialty best = null;
        double score = 0;
        for (Workshop.Specialty s : valid) {
            Workshop.Raid raid = s.raid();
            if (raid == null) {
                continue;
            }
            double v = raid.guards() + raid.posted() + (raid.health() - 1) * 4;
            if (v > score) {
                score = v;
                best = s;
            }
        }
        return best;
    }

    /** Le village reçoit (ou produit) toutes les matières de cet artisanat. */
    static boolean crafts(World world, Village v, Workshop.Craft craft, long day) {
        for (VillageLayout.Material m : craft.inputs()) {
            if (!TradeAccess.has(world, v, m.itemId(), day)) {
                return false;
            }
        }
        return true;
    }

    /** Avant-postes fondés seuls par le conseil, ruines comprises (le plafond tient même s'ils sont détruits). */
    static int annexCount(Village v) {
        int n = 0;
        for (AnnexState a : v.annexes()) {
            if (OWNER.equals(a.owner())) {
                n++;
            }
        }
        for (AnnexState a : v.ruins()) {
            if (OWNER.equals(a.owner())) {
                n++;
            }
        }
        return n;
    }

    /**
     * Au bourg, le conseil prévoit un avant-poste de production (selon les besoins) ; quand ses matériaux sont au dépôt
     * (chargé ce matin), il les prend : la place peut alors se chercher sans que le dépôt soit chargé.
     */
    private static void annexPlan(World world, Store<EntityStore> store, Village v, long day) {
        AnnexPlan plan = AnnexPlan.of(get(world, "A:" + v.id()));
        if (plan != null) {
            Workshop w = Workshop.get(plan.workshop);
            if (!plan.paid && (w == null || !w.isAnnex() || v.annex(w.getId()) != null)) {
                put(world, "A:" + v.id(), null); // type disparu ou place déjà prise : plan oublié
                return;
            }
            if (!plan.paid) {
                Map<String, Integer> missing = Annexes.missing(world, v, w);
                ItemContainer chest = Villages.depositChest(world, v);
                if (missing != null && missing.isEmpty() && chest != null) {
                    for (VillageLayout.Material m : w.annex().materials()) {
                        Requests.take(chest, m.itemId(), m.quantity());
                    }
                    plan.paid = true;
                    put(world, "A:" + v.id(), plan.encode());
                    log("%s : matériaux de l'avant-poste %s mis de côté", v.id(), w.getId());
                }
            }
            return;
        }
        if (v.tier() < ANNEX_TIER || annexCount(v) >= ANNEX_MAX || elapsed(world, "AL:" + v.id(), day) < ANNEX_EVERY) {
            return;
        }
        List<Workshop> types = new ArrayList<>();
        for (Workshop type : Annexes.catalog(v)) {
            Workshop slot = Annexes.freeSlot(v, type);
            if (slot != null && v.tier() >= slot.annex().tier()) {
                types.add(slot);
            }
        }
        if (types.isEmpty()) {
            return;
        }
        Workshop chosen = null;
        for (Set<String> wanted : wanted(world, v)) {
            for (Workshop w : types) {
                if (makes(w, wanted)) {
                    chosen = w;
                    break;
                }
            }
            if (chosen != null) {
                break;
            }
        }
        if (chosen == null) {
            chosen = types.get(Math.floorMod(v.id().hashCode() + (int) day, types.size()));
        }
        put(world, "A:" + v.id(), new AnnexPlan(chosen.getId(), 0, false).encode());
        log("%s prévoit l'avant-poste %s", v.id(), chosen.getId());
    }

    private static boolean makes(Workshop w, Set<String> items) {
        Workshop.Annex a = w.annex();
        if (a.delivery() != null && items.contains(a.delivery().itemId())) {
            return true;
        }
        for (VillageLayout.Material m : a.lots()) {
            if (items.contains(m.itemId())) {
                return true;
            }
        }
        for (String item : items) {
            if (TradeNeeds.shopMakes(w.baseShop(), item)) {
                return true;
            }
        }
        return false;
    }

    // ---- Pas de la vie des villages (blocs) ----

    /**
     * Le village est sous les yeux d'un joueur ou tenu par la veille : le conseil lance le chantier du terrain qu'il a
     * réservé si les matériaux sont là. Thread du monde.
     */
    public static void step(World world, Store<EntityStore> store, Village v) {
        if (!on(world) || !grows(v)) {
            return;
        }
        long day = GameClock.day(store);
        repair(world, store, v);
        for (VillageLayout.Plot plot : Plots.plots(v)) {
            String reserved = get(world, "P:" + v.id() + "|" + plot.id());
            PlotState s = v.plot(plot.id());
            if (reserved == null || !reserved.equals(s.project()) || s.working() || v.isBuilt(reserved)) {
                continue;
            }
            String fail = "F:" + v.id() + "|" + plot.id();
            boolean paid = reserved.equals(get(world, PLOT_PAID + v.id() + "|" + plot.id()));
            if (paid) {
                // Matériaux mis de côté au conseil du matin : il ne reste que la pose (terrain chargé).
                if (!Plots.startByVillage(world, store, v, plot, true)) {
                    SHORT.put(v.id(), day);
                    giveBack(world, v, plot, fail, day);
                    continue;
                }
                put(world, PLOT_PAID + v.id() + "|" + plot.id(), null);
                put(world, fail, null);
                put(world, "P:" + v.id() + "|" + plot.id(), null);
                TradeLog.add(world, v, TradeLog.Kind.COUNCIL, null, Message.translation("nakasar_peuples.plot.startedByVillage")
                        .param("village", v.name()).param("building", Message.translation(Chantiers.buildingKey(reserved)))
                        .param("hours", plot.hours()));
                continue;
            }
            Map<String, Integer> missing = Plots.missing(world, v, plot);
            if (missing == null) {
                continue;
            }
            if (Projects.projectMissing(world, v, Plots.workshop(v, reserved)) != null) {
                // Les ressources du projet manquent (route perdue...) : le terrain est rendu au bout de quelques jours.
                SHORT.put(v.id(), day);
                giveBack(world, v, plot, fail, day);
                continue;
            }
            if (!missing.isEmpty()) {
                SHORT.put(v.id(), day); // la récolte met ses matériaux de côté
                continue;
            }
            if (!Plots.startByVillage(world, store, v, plot, false)) {
                // Emprise encombrée (bloc de joueur...) : plus de tenue pour ça aujourd'hui, terrain rendu s'il dure.
                SHORT.put(v.id(), day);
                giveBack(world, v, plot, fail, day);
                continue;
            }
            put(world, fail, null);
            put(world, "P:" + v.id() + "|" + plot.id(), null);
            TradeLog.add(world, v, TradeLog.Kind.COUNCIL, null, Message.translation("nakasar_peuples.plot.startedByVillage")
                    .param("village", v.name()).param("building", Message.translation(Chantiers.buildingKey(reserved)))
                    .param("hours", plot.hours()));
        }
    }

    /** Prochain bâtiment brûlé que le conseil fera réparer (aucune réparation en cours), ou null. */
    static VillageLayout.Building ruinToRepair(Village v) {
        if (v.repairs().length > 0) {
            return null;
        }
        ChantierState c = v.chantier();
        for (VillageLayout.Building b : Repairs.ruins(v)) {
            if (c == null || !List.of(c.buildings()).contains(b.id())) {
                return b;
            }
        }
        return null;
    }

    /**
     * Le conseil lance seul la réparation d'un bâtiment brûlé dès que le dépôt a ses matériaux (Kevin, 23 novembre
     * 2026 : « un village doit pouvoir lancer seul la réparation d'un bâtiment »). Thread du monde, village chargé.
     */
    private static void repair(World world, Store<EntityStore> store, Village v) {
        VillageLayout.Building ruin = ruinToRepair(v);
        if (ruin == null || Repairs.blocker(world, v, ruin.id()) != Repairs.Block.NONE) {
            return;
        }
        if (Repairs.start(world, store, v, ruin.id(), Repairs.VILLAGE) == Repairs.Block.NONE) {
            TradeLog.add(world, v, TradeLog.Kind.COUNCIL, null, Message.translation(Repairs.KEYS + "startedByVillage")
                    .param("village", v.name()).param("building", Message.translation(Chantiers.buildingKey(ruin.id())))
                    .param("hours", Repairs.HOURS));
            log("%s répare %s", v.id(), ruin.id());
        }
    }

    /** Le chantier du terrain du conseil échoue depuis {@value #PLOT_FAIL_DAYS} jours : le terrain est rendu. */
    private static void giveBack(World world, Village v, VillageLayout.Plot plot, String fail, long day) {
        if (day - since(world, fail, day) < PLOT_FAIL_DAYS) {
            return;
        }
        Plots.reserveByVillage(v, plot, null);
        unpayPlot(world, v, plot);
        put(world, "P:" + v.id() + "|" + plot.id(), null);
        put(world, fail, null);
        log("%s rend le terrain %s (chantier impossible depuis %d jours)", v.id(), plot.id(), PLOT_FAIL_DAYS);
    }

    /** Vrai si le village a un terrain du conseil à lancer (la veille le tient alors). */
    public static boolean workDue(World world, Store<EntityStore> store, Village v) {
        if (!on(world) || !grows(v)) {
            return false;
        }
        VillageLayout.Building ruin = ruinToRepair(v);
        if (ruin != null && Repairs.blocker(world, v, ruin.id()) == Repairs.Block.NONE) {
            return true;
        }
        Long short_ = SHORT.get(v.id());
        boolean shortToday = short_ != null && short_ == GameClock.day(store);
        for (VillageLayout.Plot plot : Plots.plots(v)) {
            String reserved = get(world, "P:" + v.id() + "|" + plot.id());
            PlotState s = v.plot(plot.id());
            if (!shortToday && reserved != null && reserved.equals(get(world, PLOT_PAID + v.id() + "|" + plot.id()))
                    && reserved.equals(s.project()) && !s.working() && !v.isBuilt(reserved)) {
                return true; // payé ce matin : la pose attend la tenue
            }
        }
        if (shortToday) {
            return false;
        }
        for (VillageLayout.Plot plot : Plots.plots(v)) {
            String reserved = get(world, "P:" + v.id() + "|" + plot.id());
            PlotState s = v.plot(plot.id());
            if (reserved != null && reserved.equals(s.project()) && !s.working() && !v.isBuilt(reserved)) {
                Map<String, Integer> missing = Plots.missing(world, v, plot);
                if (missing == null || missing.isEmpty()) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Avant-poste prévu : une direction autour du village à la fois, terrain chargé (joueur proche ou veille). La place
     * qui convient ({@link Annexes#check}) reçoit la fondation ; sinon la direction suivante, et après
     * {@value #ANNEX_TRIES} essais le conseil renonce pour {@value #ANNEX_EVERY} jours. Thread du monde.
     */
    public static void stepAnnex(World world, Store<EntityStore> store, Village v, List<Vector3d> players) {
        AnnexPlan plan = on(world) ? AnnexPlan.of(get(world, "A:" + v.id())) : null;
        if (plan == null || !plan.paid) {
            return; // matériaux pas encore pris au dépôt (conseil du matin)
        }
        Workshop w = Workshop.get(plan.workshop);
        long day = GameClock.day(store);
        if (w == null || !w.isAnnex() || v.annex(w.getId()) != null || plan.attempt >= ANNEX_TRIES) {
            // Aucune place ne convient : les matériaux reviennent au dépôt, nouvel essai dans quelques jours.
            if (w != null && w.isAnnex()) {
                List<ItemStack> back = new ArrayList<>();
                for (VillageLayout.Material m : w.annex().materials()) {
                    back.add(new ItemStack(m.itemId(), m.quantity()));
                }
                TradeRoutes.deliver(world, v, back);
            }
            put(world, "A:" + v.id(), null);
            put(world, "AL:" + v.id(), Long.toString(day));
            log("%s renonce à l'avant-poste %s", v.id(), plan.workshop);
            return;
        }
        Workshop.Annex spec = w.annex();
        int distance = Math.min(spec.maxDistance(), Annexes.minDistance(v, spec) + 10);
        double angle = 2 * Math.PI * plan.attempt / ANNEX_TRIES + Math.floorMod(v.id().hashCode(), 360) * Math.PI / 180;
        int x = v.x() + (int) Math.round(Math.cos(angle) * distance);
        int z = v.z() + (int) Math.round(Math.sin(angle) * distance);
        String key = "site:" + v.id() + ":" + plan.attempt;
        boolean seen = Veille.held(world, key);
        for (Vector3d pl : players) {
            double dx = pl.x() - x;
            double dz = pl.z() - z;
            if (dx * dx + dz * dz <= 64.0 * 64.0) {
                seen = true;
            }
        }
        if (!seen) {
            if (Veille.free(world, key)) {
                Veille.offer(world, key, x - 40, x + 40, z - 40, z + 40, () -> false);
            }
            return;
        }
        int rotation = Annexes.rotationFacing(v.x() - (x + 0.5), v.z() - (z + 0.5));
        int surface = new Terrain(world).surface(x, z);
        if (surface == Terrain.NONE) {
            return; // pas encore chargé
        }
        Message refusal = Annexes.check(world, store, null, v, w, x, surface + 1, z, rotation);
        if (refusal != null) {
            plan.attempt++;
            put(world, "A:" + v.id(), plan.encode());
            log("%s : place %d pour %s refusée en %d %d", v.id(), plan.attempt - 1, w.getId(), x, z);
            return;
        }
        Annexes.startByVillage(world, store, v, w, x, surface + 1, z, rotation, OWNER);
        put(world, "A:" + v.id(), null);
        put(world, "AL:" + v.id(), Long.toString(day));
        TradeLog.add(world, v, TradeLog.Kind.COUNCIL, null, Message.translation(KEYS + "annex").param("village", v.name())
                .param("building", Message.translation(w.nameKey())));
    }

    static int parse(String s) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return ANNEX_TRIES;
        }
    }

    // ---- Décisions du matin, sans joueur ni village chargé ----

    /** Chantier de palier décidé et payé par le conseil (clé + id du village → palier visé). */
    private static final String CHANTIER_PAID = "CP:";
    /** Projet de terrain payé par le conseil (clé + id du village|terrain → bâtiment). */
    private static final String PLOT_PAID = "PP:";

    /**
     * Conseil du matin, dépôts chargés (Kevin, 23 novembre 2026 : « même dans le mode veille, le village peut décider de
     * lancer des chantiers, des paliers, des bâtiments, des réparations, même si le chunk n'est pas chargé et que le
     * joueur n'est pas là »). Tout ce qui se décide sur les données se décide ici : le chantier du palier suivant et le
     * projet de terrain réservé prennent leurs matériaux au dépôt (mis de côté, notés dans le registre), la réparation
     * d'un bâtiment brûlé commence. Il ne reste aux pas suivants que la pose des blocs, quand le village est chargé (joueur
     * proche ou tenue de la veille, qui charge alors ses sections). Thread du monde.
     */
    static void decide(World world, Store<EntityStore> store, long day) {
        if (!Veille.on(world)) {
            return;
        }
        for (Village v : new ArrayList<>(Villages.registry(world).all())) {
            if (v.isHamlet() || Chantiers.layout(v) == null || Villages.depositChest(world, v) == null) {
                continue; // dépôt pas lu ce matin : la tenue du village décidera sur place
            }
            try {
                decideChantier(world, v);
                if (on(world)) {
                    repair(world, store, v);
                    payPlots(world, v);
                }
            } catch (RuntimeException e) {
                PeuplesPlugin.get().getLogger().atWarning().withCause(e).log("Peuples (autonomie) : décision du matin de %s", v.id());
            }
        }
    }

    /** Jauge pleine, luxes et matériaux là : le conseil décide le chantier du palier suivant et en paie les matériaux. */
    private static void decideChantier(World world, Village v) {
        if (v.chantier() != null || get(world, CHANTIER_PAID + v.id()) != null
                || Chantiers.blocker(world, v, false) != Chantiers.Block.NONE) {
            return;
        }
        int target = v.tier() + 1;
        VillageLayout.Chantier spec = Chantiers.layout(v).chantier(target);
        ItemContainer chest = Requests.depositContainer(world, v);
        if (spec == null || chest == null) {
            return;
        }
        for (VillageLayout.Material m : spec.materials()) {
            Requests.take(chest, m.itemId(), m.quantity());
        }
        put(world, CHANTIER_PAID + v.id(), Integer.toString(target));
        TradeLog.add(world, v, TradeLog.Kind.COUNCIL, null, Message.translation(KEYS + "chantier").param("village", v.name())
                .param("tier", Message.translation(Tiers.nameKey(target))));
        log("%s décide le chantier du palier %d (matériaux mis de côté)", v.id(), target);
    }

    /** Vrai si le conseil a décidé et payé le chantier du palier suivant, qui attend d'être posé. */
    public static boolean chantierPaid(World world, Village v) {
        return get(world, CHANTIER_PAID + v.id()) != null;
    }

    /**
     * Village chargé : ouvre le chantier décidé au matin (matériaux déjà pris). Si le chantier ne peut plus s'ouvrir
     * (palier changé, chantier ouvert entre-temps), les matériaux reviennent au dépôt. Thread du monde.
     */
    public static void openPaidChantier(World world, Village v, Runnable done) {
        int target = parse(get(world, CHANTIER_PAID + v.id()));
        Chantiers.Block b = Chantiers.blocker(world, v, true);
        if (b == Chantiers.Block.BUSY) {
            return;
        }
        if (b != Chantiers.Block.NONE || target != v.tier() + 1) {
            refundChantier(world, v, target);
            return;
        }
        // Équilibre : au-dessus du plafond, le choix ambitieux se paie maintenant (joueur toujours engagé, Ambition là).
        if (!dev.nakasar.hytale.peuples.equilibre.Prosperity.payOverCeiling(world, v, target,
                dev.nakasar.hytale.peuples.request.GameClock.day(world.getEntityStore().getStore()))) {
            refundChantier(world, v, target);
            return;
        }
        Chantiers.start(world, v, true, state -> {
            put(world, CHANTIER_PAID + v.id(), null);
            log("%s ouvre le chantier décidé du palier %d", v.id(), state.tier());
            if (done != null) {
                done.run();
            }
        });
    }

    private static void refundChantier(World world, Village v, int target) {
        put(world, CHANTIER_PAID + v.id(), null);
        VillageLayout layout = Chantiers.layout(v);
        VillageLayout.Chantier spec = layout == null ? null : layout.chantier(target);
        if (spec == null) {
            return;
        }
        List<ItemStack> back = new ArrayList<>();
        for (VillageLayout.Material m : spec.materials()) {
            back.add(new ItemStack(m.itemId(), m.quantity()));
        }
        TradeRoutes.deliver(world, v, back);
        log("%s : chantier décidé du palier %d abandonné, matériaux rendus", v.id(), target);
    }

    /** Projets de terrain réservés dont le dépôt a les matériaux : ils sont pris, la pose attend le terrain chargé. */
    private static void payPlots(World world, Village v) {
        ItemContainer chest = Requests.depositContainer(world, v);
        if (chest == null) {
            return;
        }
        for (VillageLayout.Plot plot : Plots.plots(v)) {
            String key = v.id() + "|" + plot.id();
            String reserved = get(world, "P:" + key);
            PlotState s = v.plot(plot.id());
            if (reserved == null || !reserved.equals(s.project()) || s.working() || v.isBuilt(reserved)
                    || reserved.equals(get(world, PLOT_PAID + key))
                    || Projects.projectMissing(world, v, Plots.workshop(v, reserved)) != null) {
                continue;
            }
            Map<String, Integer> missing = Plots.missing(world, v, plot);
            if (missing == null || !missing.isEmpty()) {
                continue;
            }
            for (VillageLayout.Material m : plot.materials()) {
                Requests.take(chest, m.itemId(), m.quantity());
            }
            put(world, PLOT_PAID + key, reserved);
            TradeLog.add(world, v, TradeLog.Kind.COUNCIL, null, Message.translation(KEYS + "plotPaid").param("village", v.name())
                    .param("building", Message.translation(Chantiers.buildingKey(reserved))));
            log("%s met de côté les matériaux de %s (terrain %s)", v.id(), reserved, plot.id());
        }
    }

    /** Le projet payé du terrain n'est plus le bon (rendu, autre choix) : ses matériaux reviennent au dépôt. */
    private static void unpayPlot(World world, Village v, VillageLayout.Plot plot) {
        String key = PLOT_PAID + v.id() + "|" + plot.id();
        if (get(world, key) == null) {
            return;
        }
        put(world, key, null);
        List<ItemStack> back = new ArrayList<>();
        for (VillageLayout.Material m : plot.materials()) {
            back.add(new ItemStack(m.itemId(), m.quantity()));
        }
        TradeRoutes.deliver(world, v, back);
        log("%s : matériaux du terrain %s rendus", v.id(), plot.id());
    }

    // ---- Journal ----

    /** Lignes du conseil pour l'onglet Monde : avant-poste et terrain prévus, rythme. */
    public static List<Message> describe(World world, Village v) {
        List<Message> out = new ArrayList<>();
        if (!on(world) || !grows(v)) {
            return out;
        }
        VillageLayout.Building ruin = ruinToRepair(v);
        if (ruin != null) {
            out.add(Message.translation(KEYS + "plan.repair").param("building", Message.translation(Chantiers.buildingKey(ruin.id()))));
        }
        AnnexPlan plan = AnnexPlan.of(get(world, "A:" + v.id()));
        Workshop annex = plan == null ? null : Workshop.get(plan.workshop);
        if (annex != null) {
            out.add(Message.translation(KEYS + "plan.annex").param("building", Message.translation(annex.nameKey())));
        }
        for (VillageLayout.Plot plot : Plots.plots(v)) {
            String reserved = get(world, "P:" + v.id() + "|" + plot.id());
            if (reserved != null) {
                out.add(Message.translation(KEYS + "plan.plot").param("plot", plot.id())
                        .param("building", Message.translation(Chantiers.buildingKey(reserved))));
            }
        }
        return out;
    }

    /** Annonce une décision du conseil (joueurs proches) et la note au registre du village. */
    static void note(World world, Village v, Message m, String item) {
        Chantiers.announce(world, v, m, null, NotificationStyle.Default);
        TradeLog.add(world, v, TradeLog.Kind.COUNCIL, item, m);
        log("décision du conseil de %s", v.id());
    }

    private static void log(String format, Object... args) {
        PeuplesPlugin.get().getLogger().atInfo().log("Peuples (autonomie) : " + format, args);
    }

    /** Remise à zéro (rechargement du plugin). */
    public static void clearAll() {
        HARVESTABLE.clear();
        SHORT.clear();
    }
}
