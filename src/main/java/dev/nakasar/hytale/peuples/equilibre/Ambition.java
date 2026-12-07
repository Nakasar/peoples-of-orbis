package dev.nakasar.hytale.peuples.equilibre;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.NotificationStyle;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import dev.nakasar.hytale.peuples.reputation.Rank;
import dev.nakasar.hytale.peuples.reputation.Reputations;
import dev.nakasar.hytale.peuples.village.Chantiers;
import dev.nakasar.hytale.peuples.village.People;
import dev.nakasar.hytale.peuples.village.Tiers;
import dev.nakasar.hytale.peuples.village.Village;
import dev.nakasar.hytale.peuples.village.Villages;
import dev.nakasar.hytale.peuples.world.Links;
import dev.nakasar.hytale.peuples.world.Relations;
import dev.nakasar.hytale.peuples.world.TradeGoods;
import dev.nakasar.hytale.peuples.world.TradeLog;
import dev.nakasar.hytale.peuples.world.WorldLife;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Ce que seul un joueur débloque (GDD « Plafonds », idée 4) : les choix ambitieux payés en Ambition depuis l'onglet
 * « Avenir » du panneau — projet d'exception (+15 Potentiel), merveille (une par peuple et par monde), alliance entre
 * deux villages, aide pendant une crise. Le palier au-dessus du plafond, la conquête et la spécialité rare se paient
 * là où ils se décident ({@link Prosperity#chantierOpened}, {@code world/Sieges}, {@code workshop/Workshops}).
 */
public final class Ambition {

    /** Objets d'exception : trophées de boss et de raids, Graine d'écho (lointaine). */
    public static final Predicate<String> EXCEPTIONAL = id -> id != null
            && (id.startsWith("Nakasar_Peuples_Trophy_") || id.equals("Nakasar_Peuples_Echo_Seed"));
    static final Predicate<String> STONE = id -> id != null && id.startsWith("Rock_") && (id.contains("_Cobble") || id.contains("_Brick"));
    static final Predicate<String> TRUNK = id -> id != null && id.startsWith("Wood_") && id.endsWith("_Trunk");

    /** Les quatre projets d'exception : la part du site qu'ils relèvent, et ce qu'ils demandent en plus d'un objet d'exception. */
    public enum Project {
        CANAL("Canal", "water", STONE, 30),
        MINE("Mine", "resources", TRUNK, 16),
        TERRASSES("Terrasses", "relief", STONE, 30),
        ROUTE("Route", "crossroads", STONE, 40);

        private final String id;
        private final String part;
        private final Predicate<String> material;
        private final int quantity;

        Project(String id, String part, Predicate<String> material, int quantity) {
            this.id = id;
            this.part = part;
            this.material = material;
            this.quantity = quantity;
        }

        public String id() {
            return id;
        }

        public String part() {
            return part;
        }

        public int quantity() {
            return quantity;
        }

        public String nameKey() {
            return Prosperity.KEYS + "project." + id;
        }

        public String materialKey() {
            return Prosperity.KEYS + "material." + (material == TRUNK ? "trunk" : "stone");
        }

        public static Project byId(String id) {
            for (Project p : values()) {
                if (p.id.equals(id)) {
                    return p;
                }
            }
            return null;
        }
    }

    private Ambition() {
    }

    public static boolean built(Village v, Project p) {
        return EquilibreState.has(v.equilibre().projects, p.id);
    }

    /** Projet qui relève la part la plus faible du site (choix du conseil seul), ou null. */
    static Project weakest(Village v) {
        EquilibreState s = v.equilibre();
        Project best = null;
        double worst = Double.MAX_VALUE;
        for (Project p : Project.values()) {
            if (built(v, p)) {
                continue;
            }
            double r = switch (p) {
                case CANAL -> s.water / (double) SitePotential.WATER_MAX;
                case MINE -> s.resources / (double) SitePotential.RESOURCES_MAX;
                case TERRASSES -> s.relief / (double) SitePotential.RELIEF_MAX;
                case ROUTE -> s.crossroads / (double) SitePotential.CROSSROADS_MAX;
            };
            if (r < worst) {
                worst = r;
                best = p;
            }
        }
        return best;
    }

    /** Le projet est fait : +15 au Potentiel (et à son origine). */
    static void build(World world, Village v, Project p, boolean byPlayer) {
        EquilibreState s = v.equilibre();
        s.projects = EquilibreState.with(s.projects, p.id);
        s.origin += Prosperity.PROJECT_POT;
        s.potential += Prosperity.PROJECT_POT;
        s.ceiling = -1; // le plafond est recalculé avec le nouveau Potentiel
        Message m = Message.translation(Prosperity.KEYS + (byPlayer ? "project.done" : "project.council")).param("village", v.name())
                .param("project", Message.translation(p.nameKey())).param("value", Prosperity.PROJECT_POT);
        Chantiers.announce(world, v, m, Message.translation(p.nameKey()), NotificationStyle.Success);
        TradeLog.add(world, v, TradeLog.Kind.COUNCIL, null, m);
        Prosperity.log("%s : projet d'exception %s (%s)", v.id(), p.id, byPlayer ? "joueur" : "conseil");
    }

    // ---- Choix d'un joueur (onglet Avenir) : null si fait, sinon la raison ----

    public static Message project(World world, Store<EntityStore> store, Ref<EntityStore> ref, Village v, Project p) {
        EquilibreState s = v.equilibre();
        if (!Reputations.rank(store, ref, v).atLeast(Rank.AMI)) {
            return Message.translation(Prosperity.KEYS + "why.rank").param("rank", Message.translation(Prosperity.KEYS + "rank.Ami"));
        }
        if (built(v, p)) {
            return Message.translation(Prosperity.KEYS + "why.built");
        }
        if (s.projects.length >= Prosperity.PROJECTS_MAX) {
            return Message.translation(Prosperity.KEYS + "why.projects").param("max", Prosperity.PROJECTS_MAX);
        }
        if (s.ambition < Prosperity.COST_PROJECT) {
            return ambitionMissing(Prosperity.COST_PROJECT);
        }
        if (WorldLife.count(store, ref, EXCEPTIONAL) < 1) {
            return Message.translation(Prosperity.KEYS + "why.exceptional").param("count", 1);
        }
        if (WorldLife.count(store, ref, p.material) < p.quantity) {
            return Message.translation(Prosperity.KEYS + "why.material").param("count", p.quantity)
                    .param("material", Message.translation(p.materialKey()));
        }
        WorldLife.take(store, ref, EXCEPTIONAL, 1);
        WorldLife.take(store, ref, p.material, p.quantity);
        s.ambition -= Prosperity.COST_PROJECT;
        Prosperity.helped(v, 0, 0, Prosperity.day(store));
        build(world, v, p, true);
        return null;
    }

    /** Le peuple a déjà sa merveille dans ce monde : le village qui la porte, sinon null. */
    public static Village wonderOf(World world, People people) {
        for (Village o : Villages.registry(world).all()) {
            if (!o.isHamlet() && o.people() == people && o.equilibre().wonder != null) {
                return o;
            }
        }
        return null;
    }

    /** Peuples amis du village (une liaison au moins à l'état ami ou allié) : chacun doit envoyer son luxe pour la merveille. */
    public static Set<People> friends(World world, Village v) {
        Set<People> out = new LinkedHashSet<>();
        for (Links.Link l : Links.all(world)) {
            if (!l.a().id().equals(v.id()) && !l.b().id().equals(v.id())) {
                continue;
            }
            Village o = l.other(v.id());
            if (o.isHamlet() || o.people() == v.people()) {
                continue;
            }
            if (Relations.value(world, l.a(), l.b()) >= Relations.ALLIED) {
                out.add(o.people());
            }
        }
        return out;
    }

    /** Luxes du terroir des peuples amis (un de chacun). */
    public static List<String> wonderLuxuries(World world, Village v) {
        List<String> out = new ArrayList<>();
        for (People p : friends(world, v)) {
            TradeGoods.Luxury l = TradeGoods.terroir(p);
            if (l != null) {
                out.add(l.item());
            }
        }
        return out;
    }

    public static Message wonder(World world, Store<EntityStore> store, Ref<EntityStore> ref, Village v) {
        EquilibreState s = v.equilibre();
        if (!Reputations.rank(store, ref, v).atLeast(Rank.HOTE)) {
            return Message.translation(Prosperity.KEYS + "why.rank").param("rank", Message.translation(Prosperity.KEYS + "rank.Hote"));
        }
        if (v.tier() < Tiers.MAX) {
            return Message.translation(Prosperity.KEYS + "why.tier").param("tier", Message.translation(Tiers.nameKey(Tiers.MAX)));
        }
        Village other = wonderOf(world, v.people());
        if (other != null) {
            return Message.translation(Prosperity.KEYS + "why.wonderTaken").param("village", other.name());
        }
        if (s.ambition < Prosperity.COST_WONDER) {
            return ambitionMissing(Prosperity.COST_WONDER);
        }
        if (WorldLife.count(store, ref, EXCEPTIONAL) < Prosperity.WONDER_ITEMS) {
            return Message.translation(Prosperity.KEYS + "why.exceptional").param("count", Prosperity.WONDER_ITEMS);
        }
        List<String> luxuries = wonderLuxuries(world, v);
        for (String item : luxuries) {
            if (WorldLife.count(store, ref, item::equals) < 1) {
                return Message.translation(Prosperity.KEYS + "why.luxury").param("item",
                        dev.nakasar.hytale.peuples.village.VillageBoard.itemName(item));
            }
        }
        WorldLife.take(store, ref, EXCEPTIONAL, Prosperity.WONDER_ITEMS);
        for (String item : luxuries) {
            WorldLife.take(store, ref, item::equals, 1);
        }
        s.ambition -= Prosperity.COST_WONDER;
        s.wonder = v.people().id();
        long day = Prosperity.day(store);
        s.crisis = "wonder|" + day;
        Prosperity.helped(v, 0, 0, day);
        Message m = Message.translation(Prosperity.KEYS + "wonder.done").param("village", v.name())
                .param("wonder", Message.translation(wonderKey(v.people())));
        Chantiers.announce(world, v, m, Message.translation(wonderKey(v.people())), NotificationStyle.Success);
        TradeLog.add(world, v, TradeLog.Kind.COUNCIL, null, m);
        Prosperity.log("%s bâtit la merveille de son peuple", v.id());
        return null;
    }

    public static String wonderKey(People p) {
        return Prosperity.KEYS + "wonder." + p.id();
    }

    /** Villages liés au village, qu'une alliance pourrait unir (pas déjà alliés), du meilleur ami au moins bon. */
    public static List<Village> allianceCandidates(World world, Village v) {
        List<Village> out = new ArrayList<>();
        for (Links.Link l : Links.all(world)) {
            if (!l.a().id().equals(v.id()) && !l.b().id().equals(v.id())) {
                continue;
            }
            Village o = l.other(v.id());
            if (!o.isHamlet() && !Prosperity.allied(v, o) && Relations.value(world, v, o) > Relations.RIVAL) {
                out.add(o);
            }
        }
        out.sort((x, y) -> Integer.compare(Relations.value(world, v, y), Relations.value(world, v, x)));
        return out;
    }

    public static Message alliance(World world, Store<EntityStore> store, Ref<EntityStore> ref, Village v, Village o) {
        if (o == null || Prosperity.allied(v, o)) {
            return Message.translation(Prosperity.KEYS + "why.built");
        }
        if (!Reputations.rank(store, ref, v).atLeast(Rank.AMI) || !Reputations.rank(store, ref, o).atLeast(Rank.AMI)) {
            return Message.translation(Prosperity.KEYS + "why.allianceRank").param("village", o.name());
        }
        if (v.equilibre().ambition < Prosperity.COST_ALLIANCE) {
            return ambitionMissing(Prosperity.COST_ALLIANCE);
        }
        v.equilibre().ambition -= Prosperity.COST_ALLIANCE;
        v.equilibre().allies = EquilibreState.with(v.equilibre().allies, o.id());
        o.equilibre().allies = EquilibreState.with(o.equilibre().allies, v.id());
        Relations.set(world, v, o, Math.max(Relations.ALLY, Relations.value(world, v, o)));
        long day = Prosperity.day(store);
        Prosperity.helped(v, 0, 0, day);
        Message m = Message.translation(Prosperity.KEYS + "alliance.done").param("a", v.name()).param("b", o.name());
        Chantiers.announce(world, v, m, null, NotificationStyle.Success);
        TradeLog.add(world, v, TradeLog.Kind.COUNCIL, null, m);
        TradeLog.add(world, o, TradeLog.Kind.COUNCIL, null, m);
        return null;
    }

    /** Ce qu'un joueur peut apporter pendant la crise en cours (clé du bouton), ou null. */
    public static String relief(Village v, long day) {
        if (Prosperity.famine(v, day)) {
            return "famine";
        }
        if (Prosperity.epidemic(v, day)) {
            return "epidemic";
        }
        if (Prosperity.paralysed(v, day)) {
            return "succession";
        }
        return null;
    }

    public static Message relieve(World world, Store<EntityStore> store, Ref<EntityStore> ref, Village v) {
        long day = Prosperity.day(store);
        String kind = relief(v, day);
        EquilibreState s = v.equilibre();
        if (kind == null) {
            return Message.translation(Prosperity.KEYS + "why.noCrisis");
        }
        switch (kind) {
            case "famine" -> {
                if (WorldLife.count(store, ref, WorldLife::isFood) < Prosperity.RELIEF_FOOD) {
                    return Message.translation(Prosperity.KEYS + "why.food").param("count", Prosperity.RELIEF_FOOD);
                }
                WorldLife.take(store, ref, WorldLife::isFood, Prosperity.RELIEF_FOOD);
                s.famineUntil = day - 1;
            }
            case "epidemic" -> {
                Predicate<String> cure = id -> id != null && id.startsWith("Potion_");
                if (WorldLife.count(store, ref, cure) < Prosperity.RELIEF_CURE) {
                    return Message.translation(Prosperity.KEYS + "why.cure").param("count", Prosperity.RELIEF_CURE);
                }
                WorldLife.take(store, ref, cure, Prosperity.RELIEF_CURE);
                s.epidemicUntil = day - 1;
            }
            default -> {
                if (!Reputations.rank(store, ref, v).atLeast(Rank.AMI)) {
                    return Message.translation(Prosperity.KEYS + "why.rank").param("rank", Message.translation(Prosperity.KEYS + "rank.Ami"));
                }
                s.paralysedUntil = day - 1;
            }
        }
        Prosperity.helped(v, Prosperity.GAIN_RELIEF, Prosperity.RELIEF_P, day);
        Message m = Message.translation(Prosperity.KEYS + "relief.done." + kind).param("village", v.name());
        Chantiers.announce(world, v, m, null, NotificationStyle.Success);
        TradeLog.add(world, v, TradeLog.Kind.COUNCIL, null, m);
        return null;
    }

    static Message ambitionMissing(int cost) {
        return Message.translation(Prosperity.KEYS + "why.ambition").param("cost", cost);
    }
}
