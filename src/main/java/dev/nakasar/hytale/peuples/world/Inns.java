package dev.nakasar.hytale.peuples.world;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.NotificationStyle;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import dev.nakasar.hytale.peuples.PeuplesPlugin;
import dev.nakasar.hytale.peuples.annex.Routes;
import dev.nakasar.hytale.peuples.dialogue.Dialogue;
import dev.nakasar.hytale.peuples.dialogue.Dialogues;
import dev.nakasar.hytale.peuples.request.GameClock;
import dev.nakasar.hytale.peuples.village.Blocks;
import dev.nakasar.hytale.peuples.village.Chantiers;
import dev.nakasar.hytale.peuples.village.People;
import dev.nakasar.hytale.peuples.village.Village;
import dev.nakasar.hytale.peuples.village.Villages;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Étape 3 : les auberges de relais. Une liaison de plus de {@value #MIN_LENGTH} blocs (le relais est à plus de
 * {@value #MIN_LENGTH_HALF} blocs de chaque village) qui voit {@value #TRAFFIC_1} passages (marcheurs arrivés : une
 * caravane en compte trois ; au plus un départ par liaison et par jour) en
 * {@value Links#WINDOW_DAYS} jours lance le chantier d'une auberge à mi-chemin, un peu à l'écart de la route : une
 * journée de travaux ({@value #WORK_HOURS} h de jeu), puis la copie du prefab vanilla de la zone et un aubergiste du peuple du
 * premier village. Niveaux : relais (repas), auberge à {@value #TRAFFIC_2} passages (troc des voyageurs), grand relais à
 * {@value #TRAFFIC_3} (rumeurs et lettres). Les voyageurs y passent la nuit. Sans passage pendant
 * {@value #CLOSE_DAYS} jours, l'aubergiste s'en va : l'auberge reste debout, vide (une trace de plus).
 *
 * <p>Carrefours (Kevin, 29 novembre 2026) : une liaison dont la route passe à moins de {@value #CROSS_RANGE} blocs
 * d'une auberge déjà posée (ou dont l'auberge se poserait à moins de {@value #CROSS_RANGE} blocs d'elle), loin des
 * villages (au moins {@value #CROSS_MARGIN} blocs de route de chaque bout), n'en construit pas une deuxième : elle
 * rejoint l'auberge existante dès son premier passage, qui devient un carrefour. Le niveau, la fermeture et la
 * réouverture se jugent sur la somme des passages de toutes ses routes ; le troc des voyageurs change de peuple chaque
 * jour parmi les villages du carrefour et les lettres partent vers n'importe lequel d'entre eux. Une auberge pas encore
 * posée qui double un carrefour voisin s'y fond (mondes déjà sauvés).
 *
 * <p>État sauvé ({@link WorldLifeRegistry.Part#INNS}) : {@code a|b = étape|x|y|z|niveau|fin des travaux|sens|posée|rx|rz}
 * pour la liaison qui a bâti l'auberge, {@code c|d = @a|b} pour une liaison qui passe par elle.
 */
public final class Inns {

    public static final int MIN_LENGTH = 400;
    public static final int MIN_LENGTH_HALF = MIN_LENGTH / 2;
    public static final int TRAFFIC_1 = 6;
    public static final int TRAFFIC_2 = 12;
    public static final int TRAFFIC_3 = 18;
    public static final int WORK_HOURS = 12;
    public static final int CLOSE_DAYS = 14;
    /** Écart entre la route et l'auberge. */
    private static final int ASIDE = 12;
    /** Distance d'une route (ou du site prévu) à une auberge existante pour en faire un carrefour. */
    public static final int CROSS_RANGE = 96;
    /** Longueur de route minimale entre l'auberge et chaque village pour qu'une liaison la rejoigne. */
    public static final int CROSS_MARGIN = 150;
    /** Valeur d'une liaison qui passe par l'auberge d'une autre. */
    private static final String ALIAS = "@";
    public static final String KEYS = WorldLife.KEYS + "inn.";
    public static final String DIALOGUE = "Monde_Aubergiste";
    public static final String SHOP = "Nakasar_Peuples_Inn";

    public static final int WORKS = 0;
    public static final int OPEN = 1;
    public static final int CLOSED = 2;

    /** Une auberge (état sauvé). */
    public static final class Inn {
        final String link;
        int stage;
        int x;
        int y;
        int z;
        int level;
        long end;
        int rotation;
        boolean built;
        /** Point de la route en face de l'auberge. */
        int rx;
        int rz;
        /** Liaisons servies : celle qui l'a bâtie d'abord, puis celles qui passent par elle. */
        final List<String> links = new ArrayList<>();

        Inn(String link) {
            this.link = link;
            links.add(link);
        }

        static Inn parse(String link, String v) {
            String[] p = v.split("\\|");
            if (p.length < 10) {
                return null;
            }
            try {
                Inn i = new Inn(link);
                i.stage = Integer.parseInt(p[0]);
                i.x = Integer.parseInt(p[1]);
                i.y = Integer.parseInt(p[2]);
                i.z = Integer.parseInt(p[3]);
                i.level = Integer.parseInt(p[4]);
                i.end = Long.parseLong(p[5]);
                i.rotation = Integer.parseInt(p[6]);
                i.built = "1".equals(p[7]);
                i.rx = Integer.parseInt(p[8]);
                i.rz = Integer.parseInt(p[9]);
                return i;
            } catch (NumberFormatException e) {
                return null;
            }
        }

        String format() {
            return stage + "|" + x + "|" + y + "|" + z + "|" + level + "|" + end + "|" + rotation + "|" + (built ? 1 : 0) + "|" + rx + "|" + rz;
        }

        public int level() {
            return level;
        }

        public boolean open() {
            return stage == OPEN;
        }

        /** Chantier en cours (pas encore ouverte). */
        public boolean building() {
            return stage == WORKS;
        }

        public int x() {
            return x;
        }

        public int z() {
            return z;
        }

        /** Liaison qui a bâti l'auberge (clé de son état sauvé). */
        public String link() {
            return link;
        }

        /** Toutes les liaisons qui passent par l'auberge. */
        public List<String> links() {
            return Collections.unmodifiableList(links);
        }

        /** Plusieurs routes s'y croisent. */
        public boolean crossroads() {
            return links.size() > 1;
        }
    }

    private static final Map<String, Ref<EntityStore>> KEEPERS = new java.util.concurrent.ConcurrentHashMap<>();
    private static final Map<Ref<EntityStore>, String> KEEPER_OF = Collections.synchronizedMap(new IdentityHashMap<>());

    private Inns() {
    }

    /** Les auberges (une par site, avec toutes les liaisons qui y passent). */
    public static List<Inn> all(World world) {
        Map<String, String> part = WorldLife.registry(world).part(WorldLifeRegistry.Part.INNS);
        Map<String, Inn> hosts = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : part.entrySet()) {
            if (!e.getValue().startsWith(ALIAS)) {
                Inn i = Inn.parse(e.getKey(), e.getValue());
                if (i != null) {
                    hosts.put(e.getKey(), i);
                }
            }
        }
        for (Map.Entry<String, String> e : part.entrySet()) {
            if (e.getValue().startsWith(ALIAS)) {
                Inn host = hosts.get(e.getValue().substring(ALIAS.length()));
                if (host != null) {
                    host.links.add(e.getKey());
                }
            }
        }
        return new ArrayList<>(hosts.values());
    }

    /** L'auberge par laquelle passe la liaison (la sienne ou celle du carrefour qu'elle a rejoint), ou null. */
    public static Inn get(World world, String link) {
        Map<String, String> part = WorldLife.registry(world).part(WorldLifeRegistry.Part.INNS);
        String v = part.get(link);
        if (v == null) {
            return null;
        }
        String host = link;
        if (v.startsWith(ALIAS)) {
            host = v.substring(ALIAS.length());
            v = part.get(host);
            if (v == null || v.startsWith(ALIAS)) {
                return null;
            }
        }
        Inn inn = Inn.parse(host, v);
        if (inn == null) {
            return null;
        }
        for (Map.Entry<String, String> e : part.entrySet()) {
            if (e.getValue().equals(ALIAS + host)) {
                inn.links.add(e.getKey());
            }
        }
        return inn;
    }

    private static boolean hosted(World world, String link) {
        String v = WorldLife.registry(world).get(WorldLifeRegistry.Part.INNS, link);
        return v != null && !v.startsWith(ALIAS);
    }

    private static void save(World world, Inn inn) {
        WorldLife.registry(world).put(WorldLifeRegistry.Part.INNS, inn.link, inn.format());
    }

    /** Les travaux finissent tout de suite (/monde) : l'auberge se pose à l'approche d'un joueur. */
    public static void finishWorks(World world, Store<EntityStore> store, Inn inn) {
        inn.end = GameClock.seconds(store);
        save(world, inn);
    }

    /** Liaisons encore valides qui passent par l'auberge (celle qui l'a bâtie d'abord). */
    static List<Links.Link> served(World world, Inn inn) {
        List<Links.Link> out = new ArrayList<>();
        for (String key : inn.links) {
            String[] ids = key.split("\\|");
            Links.Link l = ids.length == 2 ? Links.of(world, ids[0], ids[1]) : null;
            if (l != null) {
                out.add(l);
            }
        }
        return out;
    }

    /** Villages reliés par l'auberge, sans doublon, dans l'ordre de ses liaisons. */
    public static List<Village> villages(World world, Inn inn) {
        Map<String, Village> out = new LinkedHashMap<>();
        for (String key : inn.links) {
            for (String id : key.split("\\|")) {
                Village v = Villages.registry(world).byId(id);
                if (v != null) {
                    out.putIfAbsent(id, v);
                }
            }
        }
        return new ArrayList<>(out.values());
    }

    /** Passages des {@value Links#WINDOW_DAYS} derniers jours sur toutes les routes de l'auberge. */
    public static int traffic(World world, Inn inn, long day) {
        int sum = 0;
        for (String key : inn.links) {
            sum += Links.traffic(world, key, day);
        }
        return sum;
    }

    private static long lastPass(World world, Inn inn) {
        long last = Long.MIN_VALUE;
        for (String key : inn.links) {
            last = Math.max(last, Links.lastPass(world, key));
        }
        return last;
    }

    /** Annonce à chaque village de l'auberge, une seule fois, avec les noms de sa propre liaison. */
    private static void announce(World world, Inn inn, List<Links.Link> served, String key, NotificationStyle style) {
        java.util.Set<String> told = new java.util.HashSet<>();
        for (Links.Link l : served) {
            Message m = Message.translation(KEYS + key).param("a", l.a().name()).param("b", l.b().name());
            for (Village v : List.of(l.a(), l.b())) {
                if (told.add(v.id())) {
                    Chantiers.announce(world, v, m, null, style);
                }
            }
        }
    }

    /** L'auberge tenue par ce PNJ. */
    public static Inn of(World world, Ref<EntityStore> npc) {
        String link = npc == null ? null : KEEPER_OF.get(npc);
        return link == null ? null : get(world, link);
    }

    /** Prefab vanilla de l'auberge selon la zone du peuple. */
    public static String prefab(People people) {
        return switch (people.zone()) {
            case 2 -> "Nakasar/Peuples/Monuments/Incidental/Sandstone/Normal/Incidental_Sandstone_003";
            case 3 -> "Nakasar/Peuples/Monuments/Incidental/Softwood/Misc/Incidental_Softwood_001";
            case 4 -> "Nakasar/Peuples/Monuments/Incidental/Slothian/Land/Merchant/Incidental_Slothian_Merchant_Slothian_Merchant_001";
            default -> "Nakasar/Peuples/Monuments/Incidental/Grasslands/Hunting/Cabins/Incidental_Grasslands_Cabins_Incidentals_Grasslands_Hunting_Cabins_002";
        };
    }

    public static String keeperRole(People people) {
        return "Nakasar_Peuples_" + people.id() + "_Innkeeper";
    }

    // ---- Chaque matin ----

    static void morning(World world, Store<EntityStore> store, long day) {
        mergeDuplicates(world);
        for (Inn inn : all(world)) {
            List<Links.Link> served = served(world, inn);
            if (served.isEmpty()) {
                continue;
            }
            int traffic = traffic(world, inn, day);
            if (inn.stage == OPEN) {
                int level = traffic >= TRAFFIC_3 ? 3 : traffic >= TRAFFIC_2 ? 2 : 1;
                if (level > inn.level) {
                    inn.level = level;
                    announce(world, inn, served, "level." + level, NotificationStyle.Success);
                }
                long last = lastPass(world, inn);
                if (last != Long.MIN_VALUE && day - last >= CLOSE_DAYS) {
                    inn.stage = CLOSED;
                    removeKeeper(store, inn.link);
                    Links.Link first = served.get(0);
                    Chantiers.announce(world, first.a(), Message.translation(KEYS + "closed").param("a", first.a().name())
                            .param("b", first.b().name()), null, NotificationStyle.Warning);
                }
                save(world, inn);
            } else if (inn.stage == CLOSED && traffic >= TRAFFIC_1) {
                inn.stage = OPEN;
                inn.level = 1;
                save(world, inn);
            }
        }
        for (Links.Link link : Links.all(world)) {
            if (get(world, link.key()) != null) {
                continue;
            }
            int traffic = Links.traffic(world, link.key(), day);
            if (traffic <= 0) {
                continue;
            }
            Inn cross = crossroads(world, link, other -> true);
            if (cross != null) {
                join(world, cross, link);
            } else if (link.length() >= MIN_LENGTH && traffic >= TRAFFIC_1) {
                begin(world, store, link);
            }
        }
    }

    /**
     * L'auberge existante que la route de la liaison croise (route à moins de {@value #CROSS_RANGE} blocs, loin des
     * deux villages) ou près de laquelle la sienne se poserait, la plus proche ; null s'il n'y en a pas.
     */
    static Inn crossroads(World world, Links.Link link, java.util.function.Predicate<Inn> accept) {
        Routes.Path path = Links.path(world, link.a(), link.b());
        double length = path.length();
        double[] site = site(path);
        Inn best = null;
        double bestD = CROSS_RANGE;
        for (Inn inn : all(world)) {
            if (inn.links.contains(link.key()) || !accept.test(inn)) {
                continue;
            }
            double at = path.closest(inn.x, inn.z, 0, length);
            double[] p = path.point(at);
            double onRoad = Math.hypot(inn.x - p[0], inn.z - p[1]);
            boolean far = at >= CROSS_MARGIN && length - at >= CROSS_MARGIN
                    && Math.hypot(link.a().x() - inn.x, link.a().z() - inn.z) >= CROSS_MARGIN
                    && Math.hypot(link.b().x() - inn.x, link.b().z() - inn.z) >= CROSS_MARGIN;
            double d = Math.min(far ? onRoad : Double.MAX_VALUE,
                    length >= MIN_LENGTH ? Math.hypot(inn.x - site[0], inn.z - site[1]) : Double.MAX_VALUE);
            if (d <= bestD) {
                best = inn;
                bestD = d;
            }
        }
        return best;
    }

    /** La liaison passe désormais par l'auberge `inn` : un carrefour. */
    static void join(World world, Inn inn, Links.Link link) {
        WorldLife.registry(world).put(WorldLifeRegistry.Part.INNS, link.key(), ALIAS + inn.link);
        String[] ids = inn.link.split("\\|");
        Village c = Villages.registry(world).byId(ids[0]);
        Village d = ids.length > 1 ? Villages.registry(world).byId(ids[1]) : null;
        Message m = Message.translation(KEYS + "joined").param("a", link.a().name()).param("b", link.b().name())
                .param("c", c == null ? "?" : c.name()).param("d", d == null ? "?" : d.name());
        Chantiers.announce(world, link.a(), m, null, NotificationStyle.Success);
        Chantiers.announce(world, link.b(), m, null, NotificationStyle.Success);
        PeuplesPlugin.get().getLogger().atInfo().log("Peuples (monde vivant) : la liaison %s passe par l'auberge %s (carrefour)",
                link.key(), inn.link);
    }

    /**
     * Une auberge pas encore posée, seule sur sa liaison, qui double une auberge voisine (posée, ou plus ancienne par
     * sa clé) s'y fond : sa liaison passe par la voisine.
     */
    private static void mergeDuplicates(World world) {
        for (Inn inn : all(world)) {
            if (inn.built || inn.crossroads() || !hosted(world, inn.link)) {
                continue;
            }
            String[] ids = inn.link.split("\\|");
            Links.Link link = ids.length == 2 ? Links.of(world, ids[0], ids[1]) : null;
            if (link == null) {
                continue;
            }
            Inn target = crossroads(world, link, o -> !o.link.equals(inn.link) && hosted(world, o.link)
                    && (o.built || o.link.compareTo(inn.link) < 0));
            if (target != null) {
                join(world, target, link);
            }
        }
    }

    /** Site prévu de l'auberge d'une route : à mi-chemin, à {@value #ASIDE} blocs sur le côté. */
    private static double[] site(Routes.Path path) {
        double at = path.length() / 2;
        double[] p = path.point(at);
        double[] d = path.dir(at);
        return new double[] {p[0] - d[1] * ASIDE, p[1] + d[0] * ASIDE};
    }

    /** Lance le chantier de l'auberge de la liaison (aussi /monde). */
    public static Inn begin(World world, Store<EntityStore> store, Links.Link link) {
        Routes.Path path = Links.path(world, link.a(), link.b());
        double at = path.length() / 2;
        double[] p = path.point(at);
        double[] d = path.dir(at);
        Inn inn = new Inn(link.key());
        inn.x = (int) Math.floor(p[0] - d[1] * ASIDE);
        inn.z = (int) Math.floor(p[1] + d[0] * ASIDE);
        inn.y = Integer.MIN_VALUE;
        inn.rx = (int) Math.floor(p[0]);
        inn.rz = (int) Math.floor(p[1]);
        // Porte vers la route : le prefab est tourné d'un quart de tour par quadrant de la route.
        inn.rotation = Math.floorMod((int) Math.round(Math.atan2(d[1], d[0]) / (Math.PI / 2)), 4);
        inn.stage = WORKS;
        inn.level = 1;
        inn.end = GameClock.seconds(store) + WORK_HOURS * 3600L;
        save(world, inn);
        Message m = Message.translation(KEYS + "works").param("a", link.a().name()).param("b", link.b().name());
        Chantiers.announce(world, link.a(), m, null, NotificationStyle.Default);
        Chantiers.announce(world, link.b(), m, null, NotificationStyle.Default);
        PeuplesPlugin.get().getLogger().atInfo().log("Peuples (monde vivant) : chantier d'auberge %s en %d %d", link.key(), inn.x, inn.z);
        return inn;
    }

    // ---- Pas ----

    static void step(World world, Store<EntityStore> store, List<Vector3d> players) {
        long now = GameClock.seconds(store);
        for (Inn inn : all(world)) {
            List<Links.Link> served = served(world, inn);
            if (served.isEmpty()) {
                removeKeeper(store, inn.link);
                continue;
            }
            People people = firstVillage(world, inn).people();
            if (inn.stage == WORKS && now >= inn.end) {
                inn.stage = OPEN;
                save(world, inn);
                announce(world, inn, served, "opened", NotificationStyle.Success);
            }
            boolean near = WorldLife.near(players, inn.x, inn.z, WorldLife.REAL_RANGE);
            if (!inn.built && inn.stage != WORKS && near && Sites.loaded(world, inn.x, inn.z)) {
                build(world, store, inn, people);
            }
            Ref<EntityStore> keeper = KEEPERS.get(inn.link);
            boolean wanted = inn.stage == OPEN && inn.built && near;
            if (!wanted && keeper != null) {
                removeKeeper(store, inn.link);
            } else if (wanted && (keeper == null || !keeper.isValid()) && WorldLife.budget(world, 1)) {
                spawnKeeper(world, store, inn, people);
            }
        }
    }

    private static void build(World world, Store<EntityStore> store, Inn inn, People people) {
        String prefab = prefab(people);
        int ground = Sites.ground(world, prefab, inn.x, inn.z, inn.rotation);
        if (ground == dev.nakasar.hytale.peuples.village.Terrain.NONE) {
            return;
        }
        int[] b = dev.nakasar.hytale.peuples.village.VillageBuilder.bounds(prefab, inn.x, ground, inn.z, inn.rotation);
        if (b != null) {
            new dev.nakasar.hytale.peuples.village.Terrain(world).flatten(b[0] + 1, b[1] - 1, b[4] + 1, b[5] - 1, ground, 1, 3,
                    people.ground(), (px, pz) -> false);
        }
        if (!Sites.pastePermanent(world, store, prefab, inn.x, ground, inn.z, inn.rotation)) {
            return;
        }
        inn.y = ground;
        inn.built = true;
        // L'enseigne de la taverne (vanilla), au bord de la route, sur un sol sûr.
        int[] sign = front(inn, 3);
        Vector3d at = WorldLife.ground(world, sign[0], sign[1], 3);
        if (at != null) {
            Blocks.set(world.getChunkStore(), (int) Math.floor(at.x()), (int) Math.floor(at.y()), (int) Math.floor(at.z()),
                    "Furniture_Tavern_Sign", inn.rotation);
        }
        save(world, inn);
    }

    private static void spawnKeeper(World world, Store<EntityStore> store, Inn inn, People people) {
        Ref<EntityStore> old = KEEPERS.remove(inn.link);
        if (old != null) {
            WorldLife.remove(store, old); // l'ancien aubergiste (souvent déjà déchargé) est oublié
        }
        int[] spot = front(inn, 5);
        Vector3d at = WorldLife.ground(world, spot[0], spot[1], 6);
        if (at == null) {
            return;
        }
        Ref<EntityStore> ref = WorldLife.spawn(store, keeperRole(people), at, 0f);
        if (ref == null) {
            return;
        }
        WorldLife.talker(ref, Inns::talk);
        KEEPERS.put(inn.link, ref);
        KEEPER_OF.put(ref, inn.link);
    }

    private static void removeKeeper(Store<EntityStore> store, String link) {
        Ref<EntityStore> ref = KEEPERS.remove(link);
        if (ref != null) {
            KEEPER_OF.remove(ref);
            WorldLife.remove(store, ref);
        }
    }

    static void talk(World world, Store<EntityStore> store, Ref<EntityStore> player, PlayerRef playerRef, Ref<EntityStore> npc) {
        Dialogue dialogue = Dialogue.get(DIALOGUE);
        if (dialogue != null) {
            Dialogues.openPage(world, store, player, playerRef, dialogue, npc);
        }
    }

    /**
     * Vrai si le voyageur doit encore marcher de nuit jusqu'à l'auberge ouverte de sa liaison (elle est devant lui) ;
     * faux : il s'arrête là où il est.
     */
    static boolean nightStopAhead(World world, Travellers.Traveller t, Routes.Path path) {
        Inn inn = get(world, Links.key(t.from(), t.to()));
        if (inn == null || inn.stage != OPEN) {
            return false;
        }
        double innAt = path.closest(inn.x, inn.z, 0, path.length());
        double[] p = path.point(innAt);
        if (Math.hypot(inn.x - p[0], inn.z - p[1]) > CROSS_RANGE + ASIDE) {
            return false; // carrefour rejoint par le site : la route du voyageur passe trop loin
        }
        return t.at < innAt - 3;
    }

    /** Point entre l'auberge et la route, à `fromRoad` blocs de la route. */
    private static int[] front(Inn inn, int fromRoad) {
        double dx = inn.x - inn.rx;
        double dz = inn.z - inn.rz;
        double len = Math.max(1, Math.hypot(dx, dz));
        return new int[] {(int) Math.floor(inn.rx + dx / len * fromRoad), (int) Math.floor(inn.rz + dz / len * fromRoad)};
    }

    /** L'auberge ouverte la plus proche du point (x, z) à moins de `range`, ou null. */
    public static Inn nearest(World world, double x, double z, double range) {
        Inn best = null;
        double bestD = range * range;
        for (Inn inn : all(world)) {
            double d = (inn.x - x) * (inn.x - x) + (inn.z - z) * (inn.z - z);
            if (inn.stage == OPEN && d <= bestD) {
                best = inn;
                bestD = d;
            }
        }
        return best;
    }

    /** Village du premier peuple de l'auberge (son aubergiste, son prefab, ses repas). */
    static Village firstVillage(World world, Inn inn) {
        Village v = Villages.registry(world).byId(inn.link.split("\\|")[0]);
        if (v == null) {
            List<Village> all = villages(world, inn);
            v = all.isEmpty() ? null : all.get(0);
        }
        return v;
    }

    /** Village dont le troc des voyageurs est servi aujourd'hui : il change chaque jour parmi ceux du carrefour. */
    static Village tradersVillage(World world, Inn inn, long day) {
        List<Village> all = villages(world, inn);
        if (all.size() <= 1) {
            return firstVillage(world, inn);
        }
        return all.get((int) Math.floorMod(day, (long) all.size()));
    }

    /** Le PNJ n'est plus (retiré ou mort). */
    static void forget(Ref<EntityStore> ref) {
        KEEPER_OF.remove(ref);
    }

    public static void clearAll() {
        KEEPERS.clear();
        KEEPER_OF.clear();
    }
}
