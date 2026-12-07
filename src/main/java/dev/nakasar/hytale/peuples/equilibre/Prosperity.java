package dev.nakasar.hytale.peuples.equilibre;

import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.NotificationStyle;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import dev.nakasar.hytale.peuples.PeuplesPlugin;
import dev.nakasar.hytale.peuples.request.GameClock;
import dev.nakasar.hytale.peuples.village.Chantiers;
import dev.nakasar.hytale.peuples.village.People;
import dev.nakasar.hytale.peuples.village.Repairs;
import dev.nakasar.hytale.peuples.village.Tiers;
import dev.nakasar.hytale.peuples.village.Village;
import dev.nakasar.hytale.peuples.village.VillageLayout;
import dev.nakasar.hytale.peuples.village.Villages;
import dev.nakasar.hytale.peuples.world.Allegiance;
import dev.nakasar.hytale.peuples.world.Hamlets;
import dev.nakasar.hytale.peuples.world.Links;
import dev.nakasar.hytale.peuples.world.Relations;
import dev.nakasar.hytale.peuples.world.TradeLog;
import dev.nakasar.hytale.peuples.world.TradeRoutes;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Plafonds naturels, prospérité, crises, concurrence et Ambition (GDD « Plafonds, concurrence et rôle du joueur »,
 * Kevin, 7 décembre 2026 ; constantes calées par {@code tools/simulate_equilibre.py}).
 *
 * <ul>
 *   <li><b>Bilan du jour</b> : production = (0,8 + 1,2 × Potentiel/100) × part des ressources × (1 + 0,35 × palier),
 *   moins l'entretien du palier ({@link #UPKEEP}), plus le commerce (routes), les lieux-dits tenus, une merveille ;
 *   moins la friction d'un village rival proche.</li>
 *   <li><b>Plafond naturel</b> : le plus haut palier dont le bilan reste positif (le hameau est toujours permis). Le
 *   chantier d'un palier au-dessus attend ({@link Chantiers.Block#CEILING}) sauf choix ambitieux d'un joueur.</li>
 *   <li><b>Prospérité</b> P (0-100) : tend de 8 % par jour vers 50 + 40 × bilan. Essor seul plein à P ≥ 50, moitié de
 *   30 à 50, arrêté dessous. Dix jours sous 25 : le village perd un palier (jamais sous le hameau), ses bâtiments du
 *   palier perdu sont désertés (ni brûlés ni morts), P repart à 45.</li>
 *   <li><b>Crises</b> : disette, épidémie (1 chance sur 150 par jour, Kevin), succession disputée, schisme.</li>
 *   <li><b>Concurrence</b> : part des gisements avec les voisins à moins de 1200 blocs, usure visible des bois
 *   ({@link WornLands}), lieux-dits disputés, frictions entre voisins.</li>
 *   <li><b>Ambition</b> : jauge que le joueur emplit (et le temps, lentement) ; elle paie les choix risqués.</li>
 * </ul>
 * Thread du monde.
 */
public final class Prosperity {

    public static final String KEYS = "nakasar_peuples.equilibre.";

    // ---- Bilan ----
    public static final double START = 60;
    /** Potentiel pris tant que le site n'est pas mesuré. */
    public static final double UNMEASURED = 55;
    static final double[] UPKEEP = {0.6, 0.9, 2.1, 3.7};
    static final double TIER_YIELD = 0.35;
    static final double POT_BASE = 0.8, POT_SPAN = 1.2;
    public static final int SHARE_RANGE = 1200;
    static final double SHARE_WEIGHT = 0.25;
    static final double ROUTE_GAIN = 0.25, ROUTE_MAX = 0.75;
    static final double HAMLET_GAIN = 0.3;
    static final double WONDER_P = 0.6, WONDER_NEAR = 0.2;
    public static final int WONDER_RANGE = 2400;
    static final double FRICTION = 0.05;

    // ---- Prospérité, essor, déclin ----
    static final double RELAX = 0.08, SLOPE = 40;
    public static final int GROW_FULL = 50, GROW_HALF = 30;
    public static final int DECLINE_P = 25, DECLINE_DAYS = 10, DECLINE_RESET = 45;

    // ---- Crises ----
    public static final int FAMINE_P = 35;
    static final double FAMINE_CHANCE = 0.06;
    static final int FAMINE_HIT = 8, FAMINE_ESSOR = 20, FAMINE_DAYS = 5;
    /** Épidémie : 1 chance sur 150 par jour (Kevin, 7 décembre 2026), × 1,5 avec plus de deux routes. */
    static final double EPIDEMIC_CHANCE = 1.0 / 150;
    static final int EPIDEMIC_HIT = 10, EPIDEMIC_DAYS = 6;
    static final double SUCCESSION_FAIL = 0.35;
    static final int SUCCESSION_DAYS = 6, SUCCESSION_HIT = 5;
    static final int SCHISM_P = 30;
    static final double SCHISM_CHANCE = 0.02;
    static final int SCHISM_GAIN = 10, SCHISM_INFLUENCE = 30;
    public static final int RAID_WON = 2, RAID_LOST = 8, HAMLET_LOST = 4;
    /** Aide d'un joueur dans une crise : vivres ou remèdes portés au village. */
    public static final int RELIEF_FOOD = 10, RELIEF_CURE = 3, RELIEF_P = 6;

    // ---- Concurrence ----
    public static final int CONTEST_RANGE = 900;
    static final double CONTEST_CHANCE = 1.0 / 21;
    static final int CONTEST_GAIN = 20, CONTEST_LEAD = 20, CONTEST_LOSS = 10;
    static final int FRICTION_DAYS = 6;
    /** Potentiel gagné (repousse, jusqu'à l'origine) ou perdu (usure des gisements) par jour, par palier. */
    static final double[] DRIFT = {1.0 / 20, 1.0 / 20, -1.0 / 60, -1.0 / 12};
    /** Arbres abattus (ou replantés) par point de Potentiel perdu (ou regagné) : l'usure se voit (Kevin, Q8). */
    static final int TREES_PER_POINT = 2;
    static final int TREES_PENDING_MAX = 12;

    // ---- Ambition ----
    static final double AMBITION_ALONE = 1.0 / 8;
    public static final int COST_TIER = 60, COST_PROJECT = 80, COST_WONDER = 150, COST_ALLIANCE = 40, COST_CONQUEST = 40,
            COST_RARE = 30;
    public static final int GAIN_MASTER = 5, GAIN_RAID = 10, GAIN_RELIEF = 5;
    public static final int PROJECT_POT = 15, PROJECTS_MAX = 2;
    /** Un joueur est « engagé » auprès d'un village s'il l'a aidé dans les {@value} derniers jours. */
    public static final int ENGAGED_DAYS = 10;
    /** Le conseil seul ne lance une expédition de conquête qu'au-dessus de cette prospérité. */
    public static final int SIEGE_P = 60;
    public static final int WONDER_ITEMS = 3;

    private Prosperity() {
    }

    // ---- Lecture ----

    /** Villages concernés : ceux qui ont un plan (pas les lieux-dits ni les villages fondés à la main). */
    public static boolean applies(Village v) {
        return v != null && !v.isHamlet() && Chantiers.layout(v) != null;
    }

    public static EquilibreState state(Village v) {
        return v.equilibre();
    }

    public static double prosperity(Village v) {
        return v.equilibre().prosperity;
    }

    public static double potential(Village v) {
        return v.equilibre().potential();
    }

    /** Part des gisements que le village garde (1 : seul ; moins quand des voisins proches puisent aux mêmes). */
    public static double share(World world, Village v) {
        return share(world, v, v.tier());
    }

    public static double share(World world, Village v, int tier) {
        double w = 0;
        for (Village o : Villages.registry(world).all()) {
            if (o.isHamlet() || o.id().equals(v.id())) {
                continue;
            }
            double d = Math.sqrt(v.horizontalDistanceSquared(o.x(), o.z()));
            if (d < SHARE_RANGE) {
                w += SHARE_WEIGHT * (1 - d / SHARE_RANGE) * (1 + o.tier()) / (1.0 + tier);
            }
        }
        return 1 / (1 + w);
    }

    /** Production du jour au palier `tier`. */
    public static double production(World world, Village v, int tier) {
        double pot = Math.min(100, potential(v));
        return (POT_BASE + POT_SPAN * pot / 100) * share(world, v, tier) * (1 + TIER_YIELD * tier);
    }

    public static double upkeep(int tier) {
        return UPKEEP[Tiers.clamp(tier)];
    }

    /** Routes ouvertes (pas suspendues) du village. */
    static int routes(World world, Village v) {
        int n = 0;
        for (TradeRoutes.Route r : TradeRoutes.of(world, v)) {
            if (!r.suspended()) {
                n++;
            }
        }
        return n;
    }

    /** Bilan du jour au palier `tier` (positif : le village s'enrichit). */
    public static double balance(World world, Village v, int tier) {
        double b = production(world, v, tier) - upkeep(tier) + trade(world, v) + HAMLET_GAIN * Allegiance.holdings(world, v).size()
                + wonderBonus(world, v);
        for (Village o : Villages.registry(world).all()) {
            if (!o.isHamlet() && rivals(v.people(), o.people())
                    && v.horizontalDistanceSquared(o.x(), o.z()) < (double) SHARE_RANGE * SHARE_RANGE) {
                b -= FRICTION;
            }
        }
        return b;
    }

    public static double balance(World world, Village v) {
        return balance(world, v, v.tier());
    }

    static double trade(World world, Village v) {
        return Math.min(ROUTE_MAX, ROUTE_GAIN * routes(world, v));
    }

    /** Merveille du village (+0,6) et merveilles des villages du même peuple à portée (+0,2 chacune). */
    static double wonderBonus(World world, Village v) {
        double b = v.equilibre().wonder != null ? WONDER_P : 0;
        for (Village o : Villages.registry(world).all()) {
            if (o.isHamlet() || o.id().equals(v.id()) || o.people() != v.people() || o.equilibre().wonder == null) {
                continue;
            }
            if (v.horizontalDistanceSquared(o.x(), o.z()) < (double) WONDER_RANGE * WONDER_RANGE) {
                b += WONDER_NEAR;
            }
        }
        return b;
    }

    static boolean rivals(People a, People b) {
        return a != b && (a.rival() == b || b.rival() == a);
    }

    /** Plafond naturel : le plus haut palier dont le bilan prévu reste positif ; le hameau est toujours permis. */
    public static int ceiling(World world, Village v) {
        int c = 1;
        for (int t = 2; t <= Tiers.MAX; t++) {
            if (balance(world, v, t) >= 0) {
                c = t;
            } else {
                break;
            }
        }
        return c;
    }

    /**
     * Plafond du matin (calculé par {@link #morning}, sinon maintenant) : lu par {@code Chantiers.blocker}, appelé à
     * chaque passage de la vie du village, sans refaire le bilan des routes et des lieux-dits.
     */
    public static int cachedCeiling(World world, Village v) {
        EquilibreState s = v.equilibre();
        if (s.ceiling < 0) {
            s.ceiling = ceiling(world, v);
        }
        return s.ceiling;
    }

    /** Facteur de l'essor que le village gagne seul : 1 au-dessus de 50 de P, 0,5 de 30 à 50, 0 dessous ou conseil paralysé. */
    public static double essorFactor(Village v, long day) {
        EquilibreState s = v.equilibre();
        if (s.paralysedUntil >= day) {
            return 0;
        }
        return s.prosperity >= GROW_FULL ? 1 : s.prosperity >= GROW_HALF ? 0.5 : 0;
    }

    /** Essor entier du jour (le reste fractionnaire est gardé : la « moitié » vaut bien la moitié en moyenne). */
    public static int essorToday(Village v, int perDay, long day) {
        EquilibreState s = v.equilibre();
        double due = perDay * essorFactor(v, day) + s.essorRest;
        int whole = (int) Math.floor(due);
        s.essorRest = due - whole;
        return whole;
    }

    /** Savoir-faire gagné seul par les ateliers : moitié pendant une épidémie. */
    public static double knowledgeFactor(Village v, long day) {
        return v.equilibre().epidemicUntil >= day ? 0.5 : 1;
    }

    public static boolean paralysed(Village v, long day) {
        return v.equilibre().paralysedUntil >= day;
    }

    public static boolean famine(Village v, long day) {
        return v.equilibre().famineUntil >= day;
    }

    public static boolean epidemic(Village v, long day) {
        return v.equilibre().epidemicUntil >= day;
    }

    /** Un joueur a aidé le village ces derniers jours. */
    public static boolean engaged(Village v, long day) {
        long p = v.equilibre().playerDay;
        return p != Long.MIN_VALUE && day - p <= ENGAGED_DAYS;
    }

    /** Le chantier du palier `target` peut passer le plafond : un joueur engagé et assez d'Ambition. */
    public static boolean mayExceed(Village v, long day) {
        return engaged(v, day) && v.equilibre().ambition >= COST_TIER;
    }

    /** Le conseil seul ose une expédition de conquête : prospérité au-dessus de {@value #SIEGE_P}. */
    public static boolean bold(Village v) {
        return !applies(v) || v.equilibre().prosperity > SIEGE_P;
    }

    /** Places de route en plus : une merveille en ouvre une. */
    public static int extraRouteSlots(Village v) {
        return v.isHamlet() || v.equilibre().wonder == null ? 0 : 1;
    }

    /** Les deux villages ont scellé une alliance (relation jamais sous Allié). */
    public static boolean allied(Village a, Village b) {
        return a != null && b != null && EquilibreState.has(a.equilibre().allies, b.id());
    }

    /** Tendance de P sur sept jours (positive : le village prospère). */
    public static double trend(Village v) {
        EquilibreState s = v.equilibre();
        return s.week.length == 0 ? 0 : s.prosperity - s.week[0];
    }

    // ---- Matin ----

    /** Le matin de chaque village : Potentiel, prospérité, crises, déclin, ambition ; puis lieux-dits et frictions. */
    public static void morning(World world, Store<EntityStore> store, long day, Random random) {
        for (Village v : new ArrayList<>(Villages.registry(world).all())) {
            if (!applies(v)) {
                continue;
            }
            try {
                village(world, store, v, day, random);
            } catch (RuntimeException e) {
                PeuplesPlugin.get().getLogger().atWarning().withCause(e).log("Peuples (équilibre) : matin de %s", v.id());
            }
        }
        try {
            contests(world, store, day, random);
            frictions(world, day);
        } catch (RuntimeException e) {
            PeuplesPlugin.get().getLogger().atWarning().withCause(e).log("Peuples (équilibre) : lieux-dits disputés");
        }
    }

    private static void village(World world, Store<EntityStore> store, Village v, long day, Random random) {
        EquilibreState s = v.equilibre();
        if (s.day == day) {
            return;
        }
        s.day = day;
        if (s.potential < 0) {
            setParts(s, SitePotential.fallback(world, v), false);
        }
        // Gisements : usure aux paliers 2 et 3, repousse aux paliers 0 et 1 (jusqu'à l'origine). Ça se voit (WornLands).
        double drift = DRIFT[Tiers.clamp(v.tier())];
        if (drift > 0) {
            double before = s.potential;
            s.potential = Math.min(s.origin, s.potential + drift);
            s.wear -= s.potential - before;
        } else {
            double before = s.potential;
            s.potential = Math.max(0, s.potential + drift);
            s.wear += before - s.potential; // un site épuisé (0) ne perd plus d'arbres
        }
        while (s.wear >= 1.0 / TREES_PER_POINT) {
            s.wear -= 1.0 / TREES_PER_POINT;
            s.fells = Math.min(TREES_PENDING_MAX, s.fells + 1);
        }
        while (s.wear <= -1.0 / TREES_PER_POINT) {
            s.wear += 1.0 / TREES_PER_POINT;
            if (s.stumps.length > s.plants) {
                s.plants++;
            }
        }
        // Prospérité : vers 50 + 40 × bilan.
        s.yesterday = s.prosperity;
        double target = clamp(50 + SLOPE * balance(world, v), 0, 100);
        s.prosperity += RELAX * (target - s.prosperity);
        crises(world, store, v, s, day, random);
        s.prosperity = clamp(s.prosperity, 0, 100);
        decline(world, store, v, s, day);
        s.ceiling = ceiling(world, v);
        // Ambition : le temps l'emplit lentement quand aucun joueur n'aide le village.
        if (!engaged(v, day)) {
            s.ambition += AMBITION_ALONE;
            councilProject(world, v, s, day);
        }
        Double[] week = s.week.length >= 7 ? java.util.Arrays.copyOfRange(s.week, 1, 7) : s.week;
        Double[] grown = java.util.Arrays.copyOf(week, week.length + 1);
        grown[week.length] = s.prosperity;
        s.week = grown;
    }

    // ---- Potentiel ----

    /** Pose les quatre parts du site ; garde l'usure déjà subie et les projets d'exception. */
    static void setParts(EquilibreState s, SitePotential.Parts p, boolean measured) {
        double worn = s.origin >= 0 && s.potential >= 0 ? s.origin - s.potential : 0;
        s.water = p.water();
        s.relief = p.relief();
        s.resources = p.resources();
        s.crossroads = p.crossroads();
        s.origin = p.total() + PROJECT_POT * s.projects.length;
        s.potential = Math.max(0, s.origin - worn);
        s.measured = measured;
        s.ceiling = -1;
    }

    /** Mesure le site quand le village est chargé (VillageLifeSystem), une fois. */
    public static void step(World world, Store<EntityStore> store, Village v) {
        if (!applies(v)) {
            return;
        }
        EquilibreState s = v.equilibre();
        if (!s.measured) {
            SitePotential.Parts p = SitePotential.measure(world, v);
            if (p != null) {
                setParts(s, p, true);
                log("site de %s mesuré : eau %d, relief %d, ressources %d, carrefour %d → %d", v.id(), p.water(), p.relief(),
                        p.resources(), p.crossroads(), p.total());
            }
        }
        WornLands.step(world, v);
    }

    /** Remesure (commande d'essai). */
    public static SitePotential.Parts remeasure(World world, Village v) {
        SitePotential.Parts p = SitePotential.measure(world, v);
        if (p != null) {
            setParts(v.equilibre(), p, true);
        }
        return p;
    }

    // ---- Crises ----

    private static void crises(World world, Store<EntityStore> store, Village v, EquilibreState s, long day, Random random) {
        if (s.prosperity < FAMINE_P && s.famineUntil < day && random.nextDouble() < FAMINE_CHANCE) {
            s.prosperity -= FAMINE_HIT;
            Villages.setEssor(v, v.essor() - FAMINE_ESSOR);
            s.famineUntil = day + FAMINE_DAYS - 1;
            crisis(world, v, s, "famine", day, NotificationStyle.Warning);
        }
        if (v.tier() >= 2 && s.epidemicUntil < day
                && random.nextDouble() < EPIDEMIC_CHANCE * (routes(world, v) > 2 ? 1.5 : 1)) {
            s.prosperity -= EPIDEMIC_HIT;
            s.epidemicUntil = day + EPIDEMIC_DAYS - 1;
            crisis(world, v, s, "epidemic", day, NotificationStyle.Warning);
        }
        if (v.tier() >= 2 && s.prosperity < SCHISM_P && random.nextDouble() < SCHISM_CHANCE) {
            s.prosperity += SCHISM_GAIN; // moins de bouches à nourrir
            Villages.setEssor(v, 0);
            Hamlets.Place lost = null;
            for (Hamlets.Place h : Allegiance.holdings(world, v)) {
                lost = h;
            }
            if (lost != null) {
                // La lignée qui part s'installe au lieu-dit, qui redevient libre (le village y garde de l'influence).
                Allegiance.setOwner(world, store, lost, null, "secession");
                Allegiance.set(world, lost, v, SCHISM_INFLUENCE);
            }
            crisis(world, v, s, "schism", day, NotificationStyle.Danger);
        }
    }

    /** Le chef du village est mort (population/Population) : une succession disputée paralyse parfois le conseil. */
    public static void chiefDied(World world, Village v, long day, Random random) {
        if (!applies(v)) {
            return;
        }
        EquilibreState s = v.equilibre();
        double odds = SUCCESSION_FAIL * (s.prosperity < 50 ? 1.5 : 0.7);
        if (random.nextDouble() >= odds) {
            return;
        }
        s.paralysedUntil = day + SUCCESSION_DAYS - 1;
        s.prosperity = clamp(s.prosperity - SUCCESSION_HIT, 0, 100);
        if (world != null) {
            crisis(world, v, s, "succession", day, NotificationStyle.Warning);
        } else {
            s.crisis = "succession|" + day;
        }
    }

    private static void crisis(World world, Village v, EquilibreState s, String type, long day, NotificationStyle style) {
        s.crisis = type + "|" + day;
        Message m = Message.translation(KEYS + "crisis." + type).param("village", v.name());
        Chantiers.announce(world, v, m, Message.translation(KEYS + "crisisTitle." + type), style);
        TradeLog.add(world, v, TradeLog.Kind.COUNCIL, null, m);
        log("%s : crise %s (P %.0f)", v.id(), type, s.prosperity);
    }

    /** Dernière crise ou dernier événement de moins de `days` jours : son type, sinon null. */
    public static String recent(Village v, long day, int days) {
        String c = v.equilibre().crisis;
        if (c == null) {
            return null;
        }
        String[] p = c.split("\\|");
        try {
            return p.length == 2 && day - Long.parseLong(p[1]) <= days ? p[0] : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    // ---- Déclin ----

    private static void decline(World world, Store<EntityStore> store, Village v, EquilibreState s, long day) {
        if (v.tier() < 2) {
            s.low = 0; // le hameau est toujours permis : on ne descend jamais sous lui, et le compte repart à zéro
            return;
        }
        s.low = s.prosperity < DECLINE_P ? s.low + 1 : 0;
        if (s.low < DECLINE_DAYS || Chantiers.busy(v)) {
            return; // chantier en train de s'ouvrir : le déclin attend demain
        }
        int lost = v.tier();
        if (v.chantier() != null) {
            refund(world, v, v.chantier().tier());
            Chantiers.cancel(world, v);
        }
        Villages.setTier(v, lost - 1);
        Villages.setEssor(v, 0);
        VillageLayout layout = Chantiers.layout(v);
        int deserted = 0;
        if (layout != null) {
            for (VillageLayout.Building b : layout.buildings()) {
                if (b.tier() >= lost && b.plot() == null && v.isStanding(b.id())) {
                    Repairs.unhangBoards(world, v, b.id());
                    Villages.desert(v, b.id());
                    deserted++;
                }
            }
        }
        dev.nakasar.hytale.peuples.workshop.Workshops.refresh(world, store, v);
        s.low = 0;
        s.prosperity = DECLINE_RESET;
        s.declines++;
        s.crisis = "decline|" + day;
        Message m = Message.translation(KEYS + "decline").param("village", v.name())
                .param("tier", Message.translation(Tiers.nameKey(lost - 1))).param("count", deserted);
        Chantiers.announce(world, v, m, Message.translation(KEYS + "declineTitle"), NotificationStyle.Danger);
        TradeLog.add(world, v, TradeLog.Kind.COUNCIL, null, m);
        log("%s décline au palier %d (%d bâtiments désertés)", v.id(), lost - 1, deserted);
    }

    /** Rend au dépôt (boîte du village) les matériaux d'un chantier annulé par le déclin. */
    private static void refund(World world, Village v, int tier) {
        VillageLayout layout = Chantiers.layout(v);
        VillageLayout.Chantier spec = layout == null ? null : layout.chantier(tier);
        if (spec == null) {
            return;
        }
        List<com.hypixel.hytale.server.core.inventory.ItemStack> stacks = new ArrayList<>();
        for (VillageLayout.Material m : spec.materials()) {
            stacks.add(new com.hypixel.hytale.server.core.inventory.ItemStack(m.itemId(), m.quantity()));
        }
        TradeRoutes.deliver(world, v, stacks);
    }

    // ---- Événements du jeu ----

    /** Un raid s'achève : gagné +2, perdu −8 ; gagné avec un joueur, +10 d'Ambition. */
    public static void raid(Village v, boolean won, boolean withPlayer, long day) {
        if (!applies(v)) {
            return;
        }
        EquilibreState s = v.equilibre();
        s.prosperity = clamp(s.prosperity + (won ? RAID_WON : -RAID_LOST), 0, 100);
        if (won && withPlayer) {
            helped(v, GAIN_RAID, 0, day);
        }
    }

    /** Un joueur a aidé le village (demande remplie, commande de maître, raid, crise) : Ambition, prospérité. */
    public static void helped(Village v, double ambition, double prosperity, long day) {
        if (!applies(v)) {
            return;
        }
        EquilibreState s = v.equilibre();
        s.ambition += Math.max(0, ambition);
        s.prosperity = clamp(s.prosperity + prosperity, 0, 100);
        s.playerDay = Math.max(s.playerDay, day);
    }

    /** Demande remplie par un joueur : Ambition = essor gagné / 4, +1 de prospérité. */
    public static void requestDone(Village v, int essor, long day) {
        helped(v, Math.max(1, essor) / 4.0, 1, day);
    }

    /**
     * Le chantier du palier `target` va s'ouvrir (pas en commande d'essai) : au-dessus du plafond, il coûte l'Ambition
     * du choix, vérifiée à cet instant (joueur engagé, assez d'Ambition). Faux : il ne peut pas s'ouvrir.
     */
    public static boolean payOverCeiling(World world, Village v, int target, long day) {
        if (!applies(v) || target <= cachedCeiling(world, v)) {
            return true;
        }
        if (!mayExceed(v, day) || !spend(v, COST_TIER)) {
            return false;
        }
        EquilibreState s = v.equilibre();
        s.over++;
        TradeLog.add(world, v, TradeLog.Kind.COUNCIL, null, Message.translation(KEYS + "overCeiling").param("village", v.name())
                .param("tier", Message.translation(Tiers.nameKey(target))));
        return true;
    }

    /** Spécialité rare (troisième d'un bâtiment) : le conseil seul ne la prend pas, un joueur la paie en Ambition. */
    public static boolean rare(dev.nakasar.hytale.peuples.workshop.Workshop w, String specialtyId) {
        dev.nakasar.hytale.peuples.workshop.Workshop.Specialty[] all = w.specialties();
        for (int i = 0; i < all.length; i++) {
            if (all[i] != null && all[i].id().equals(specialtyId)) {
                return i >= 2;
            }
        }
        return false;
    }

    /** Dépense d'Ambition (choix d'un joueur) ; faux s'il n'y en a pas assez. */
    public static boolean spend(Village v, int cost) {
        EquilibreState s = v.equilibre();
        if (s.ambition < cost) {
            return false;
        }
        s.ambition -= cost;
        return true;
    }

    // ---- Projet d'exception du conseil seul ----

    /** Vers le jour 640, l'Ambition lente d'un village seul arrive à 80 : il ose un projet d'exception, s'il est à son plafond. */
    private static void councilProject(World world, Village v, EquilibreState s, long day) {
        if (s.ambition < COST_PROJECT || s.projects.length >= PROJECTS_MAX || ceiling(world, v) > v.tier()) {
            return;
        }
        Ambition.Project p = Ambition.weakest(v);
        if (p == null) {
            return;
        }
        s.ambition -= COST_PROJECT;
        Ambition.build(world, v, p, false);
    }

    // ---- Concurrence : lieux-dits disputés, frictions ----

    private static void contests(World world, Store<EntityStore> store, long day, Random random) {
        for (Hamlets.Place h : Hamlets.all(world)) {
            if (h.stage() != Hamlets.BUILT || random.nextDouble() >= CONTEST_CHANCE) {
                continue;
            }
            Village best = null;
            double score = -1;
            for (Village v : Villages.registry(world).all()) {
                if (!applies(v) || v.tier() < 2 || v.horizontalDistanceSquared(h.x(), h.z()) >= (double) CONTEST_RANGE * CONTEST_RANGE) {
                    continue;
                }
                double sc = (v.tier() + v.equilibre().prosperity / 50) * (0.7 + 0.6 * random.nextDouble());
                if (sc > score) {
                    score = sc;
                    best = v;
                }
            }
            if (best == null) {
                continue;
            }
            Village owner = Allegiance.owner(world, h);
            if (owner != null && owner.id().equals(best.id())) {
                Allegiance.change(world, h, best, CONTEST_GAIN / 2);
                continue;
            }
            int mine = Allegiance.change(world, h, best, CONTEST_GAIN);
            if (owner == null) {
                continue; // un lieu-dit libre se donne par ambassade ou de lui-même (Allegiance)
            }
            int theirs = Allegiance.change(world, h, owner, -CONTEST_LOSS);
            if (mine >= theirs + CONTEST_LEAD && Allegiance.canHold(world, best)) {
                Allegiance.setOwner(world, store, h, best, "contest");
                if (applies(owner)) {
                    owner.equilibre().prosperity = clamp(owner.equilibre().prosperity - HAMLET_LOST, 0, 100);
                }
            }
        }
    }

    /** Voisins à l'étroit : tous les six jours, la relation de deux villages liés à moins de 1200 blocs perd 1. */
    private static void frictions(World world, long day) {
        if (Math.floorMod(day, (long) FRICTION_DAYS) != 0) {
            return;
        }
        for (Links.Link l : Links.all(world)) {
            if (l.a().isHamlet() || l.b().isHamlet() || allied(l.a(), l.b()) || l.length() >= SHARE_RANGE) {
                continue;
            }
            Relations.change(world, l.a(), l.b(), -1);
        }
    }

    /** Valeur plancher d'une relation (alliance scellée : Allié), sinon la valeur. */
    public static int pactFloor(Village a, Village b, int value) {
        return allied(a, b) ? Math.max(value, Relations.ALLY) : value;
    }

    // ---- Rumeurs ----

    /** Ce qui se dit des villages : déclins, crises, merveilles de la semaine, villages qui prospèrent ou s'étiolent. */
    public static List<Message> rumours(World world, long day) {
        List<Message> out = new ArrayList<>();
        for (Village v : Villages.registry(world).all()) {
            if (!applies(v)) {
                continue;
            }
            String recent = recent(v, day, 7);
            if (recent != null) {
                out.add(Message.translation(KEYS + "rumour." + recent).param("village", v.name()));
            }
            double t = trend(v);
            if (t >= 8) {
                out.add(Message.translation(KEYS + "rumour.rising").param("village", v.name()));
            } else if (t <= -8) {
                out.add(Message.translation(KEYS + "rumour.falling").param("village", v.name()));
            }
            EquilibreState s = v.equilibre();
            if (s.felled >= 6 && s.fells > 0) {
                out.add(Message.translation(KEYS + "rumour.woods").param("village", v.name()));
            }
        }
        return out;
    }

    // ---- Outils ----

    static double clamp(double v, double min, double max) {
        return Math.max(min, Math.min(max, v));
    }

    /** Jour du jeu (commande, page). */
    public static long day(Store<EntityStore> store) {
        return GameClock.day(store);
    }

    static void log(String format, Object... args) {
        PeuplesPlugin.get().getLogger().atInfo().log("Peuples (équilibre) : " + format, args);
    }
}
