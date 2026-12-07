package dev.nakasar.hytale.peuples.equilibre;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.protocol.packets.interface_.NotificationStyle;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.NotificationUtil;
import dev.nakasar.hytale.peuples.request.BoardTabs;
import dev.nakasar.hytale.peuples.request.GameClock;
import dev.nakasar.hytale.peuples.request.Requests;
import dev.nakasar.hytale.peuples.ui.ButtonText;
import dev.nakasar.hytale.peuples.village.People;
import dev.nakasar.hytale.peuples.village.Tiers;
import dev.nakasar.hytale.peuples.village.Village;
import dev.nakasar.hytale.peuples.village.VillageBoard;
import dev.nakasar.hytale.peuples.village.Villages;
import dev.nakasar.hytale.peuples.world.Relations;
import dev.nakasar.hytale.peuples.world.WorldPage;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * L'onglet « Avenir » du panneau du village (GDD « Plafonds, concurrence et rôle du joueur », Kevin, 7 décembre 2026) :
 * la prospérité et sa tendance, le plafond naturel, la crise en cours (et ce qu'un joueur peut apporter), les quatre
 * parts du Potentiel du site, la part des ressources et l'usure des bois ; puis l'Ambition et les choix qu'elle paie
 * (projets d'exception, merveille, alliances) ; enfin les voisins qui puisent aux mêmes gisements. Mise en page par
 * peuple ({@code FuturePage_<Peuple>.ui}, {@code tools/generate_future_tab.py}).
 */
public final class FuturePage extends InteractiveCustomUIPage<FuturePage.Event> {

    public static final String KEYS = Prosperity.KEYS + "page.";
    private static final String LAYOUT = "Pages/Nakasar/Peuples/FuturePage.ui";
    private static final List<String> THEMED = List.of("Kweebec", "Trork", "Feran", "Renonce", "Slothian");
    /** Lignes de choix (tools/generate_future_tab.py CHOICES). */
    static final int CHOICES = 6;
    /** Voisins listés (tools/generate_future_tab.py NEIGHBOURS). */
    static final int NEIGHBOURS = 3;
    private static final String GOOD = "#7ed957", MID = "#e8c46a", BAD = "#e07468", MUTED = "#96a9be";

    public static final class Event {
        public static final BuilderCodec<Event> CODEC = BuilderCodec.builder(Event.class, Event::new)
                .append(new KeyedCodec<>("Action", Codec.STRING), (e, v) -> e.action = v, e -> e.action)
                .add()
                .build();

        String action;
    }

    private final String villageId;
    /** Action de chaque ligne de choix : {@code Project:<id>}, {@code Wonder}, {@code Alliance:<village>}. */
    private final List<String> choices = new ArrayList<>();

    public FuturePage(PlayerRef playerRef, Village village) {
        super(playerRef, CustomPageLifetime.CanDismiss, Event.CODEC);
        this.villageId = village.id();
    }

    public static void open(Store<EntityStore> store, Ref<EntityStore> ref, PlayerRef playerRef, Village village) {
        Player player = ref.isValid() ? store.getComponent(ref, Player.getComponentType()) : null;
        if (player != null) {
            player.getPageManager().openCustomPage(ref, store, new FuturePage(playerRef, village));
        }
    }

    /** L'onglet ne vaut que pour les villages à plan (pas un lieu-dit). */
    public static boolean applies(Village v) {
        return Prosperity.applies(v);
    }

    static String layout(People people) {
        return people != null && THEMED.contains(people.id()) ? "Pages/Nakasar/Peuples/FuturePage_" + people.id() + ".ui" : LAYOUT;
    }

    @Override
    public void build(Ref<EntityStore> ref, UICommandBuilder cmd, UIEventBuilder events, Store<EntityStore> store) {
        World world = store.getExternalData().getWorld();
        Village village = Villages.registry(world).byId(villageId);
        cmd.append(layout(village == null ? null : village.people()));
        if (village == null) {
            cmd.set("#PageTitle.TextSpans", Message.translation(WorldPage.KEYS + "orphan"));
            return;
        }
        cmd.set("#PageTitle.TextSpans", Message.translation(KEYS + "title").param("village", village.name()));
        BoardTabs.fill(cmd, events, store, village);
        long day = GameClock.day(store);
        prosperity(cmd, events, world, village, day);
        site(cmd, world, village);
        ambition(cmd, events, world, village);
        neighbours(cmd, world, village);
        cmd.set("#Rule.TextSpans", Message.translation(KEYS + "rule"));
    }

    // ---- Prospérité ----

    private void prosperity(UICommandBuilder cmd, UIEventBuilder events, World world, Village v, long day) {
        EquilibreState s = v.equilibre();
        cmd.set("#ProsHeader.TextSpans", Message.translation(KEYS + "prosperity"));
        int p = (int) Math.round(s.prosperity);
        String colour = p >= Prosperity.GROW_FULL ? GOOD : p >= Prosperity.GROW_HALF ? MID : BAD;
        cmd.set("#ProsValue.TextSpans", Message.translation(KEYS + "value").param("value", p).param("trend", trendMessage(v)));
        cmd.set("#ProsValue.Style.TextColor", colour);
        String growth = p >= Prosperity.GROW_FULL ? "full" : p >= Prosperity.GROW_HALF ? "half" : "stopped";
        double balance = Prosperity.balance(world, v);
        cmd.set("#ProsLine.TextSpans", Message.translation(KEYS + "growth." + growth)
                .param("balance", String.format(java.util.Locale.ROOT, "%+.2f", balance)));
        int ceiling = Prosperity.ceiling(world, v);
        Message ceil = Message.translation(KEYS + (ceiling >= Tiers.MAX ? "ceiling.max" : "ceiling"))
                .param("tier", Message.translation(Tiers.nameKey(ceiling)));
        if (v.tier() > ceiling) {
            ceil = Message.translation(KEYS + "ceiling.over").param("tier", Message.translation(Tiers.nameKey(ceiling)));
        }
        cmd.set("#CeilLine.TextSpans", ceil);
        cmd.set("#CeilLine.Style.TextColor", v.tier() > ceiling ? MID : "#c9d1d9");
        Message crisis;
        String relief = Ambition.relief(v, day);
        if (relief != null) {
            crisis = Message.translation(KEYS + "crisis." + relief).param("food", Prosperity.RELIEF_FOOD).param("cure", Prosperity.RELIEF_CURE);
        } else if (s.low > 0) {
            crisis = Message.translation(KEYS + "low").param("days", Prosperity.DECLINE_DAYS - s.low);
        } else {
            crisis = Message.translation(KEYS + "calm");
        }
        cmd.set("#CrisisLine.TextSpans", crisis);
        cmd.set("#CrisisLine.Style.TextColor", relief != null || s.low > 0 ? MID : MUTED);
        cmd.set("#Relieve.Visible", relief != null);
        if (relief != null) {
            cmd.set("#Relieve.Text", ButtonText.of(playerRef, Message.translation(KEYS + "button.relief." + relief)
                    .param("food", Prosperity.RELIEF_FOOD).param("cure", Prosperity.RELIEF_CURE)));
            events.addEventBinding(CustomUIEventBindingType.Activating, "#Relieve", EventData.of("Action", "Relieve"));
        }
    }

    private static Message trendMessage(Village v) {
        double t = Prosperity.trend(v);
        return Message.translation(KEYS + "trend." + (t >= 3 ? "up" : t <= -3 ? "down" : "flat"));
    }

    // ---- Site ----

    private void site(UICommandBuilder cmd, World world, Village v) {
        EquilibreState s = v.equilibre();
        cmd.set("#SiteHeader.TextSpans", Message.translation(KEYS + "site").param("value", (int) Math.round(s.potential()))
                .param("origin", (int) Math.round(Math.max(s.origin, s.potential()))));
        cmd.set("#Site0.TextSpans", part("water", s.water, SitePotential.WATER_MAX));
        cmd.set("#Site1.TextSpans", part("relief", s.relief, SitePotential.RELIEF_MAX));
        cmd.set("#Site2.TextSpans", part("resources", s.resources, SitePotential.RESOURCES_MAX));
        cmd.set("#Site3.TextSpans", part("crossroads", s.crossroads, SitePotential.CROSSROADS_MAX));
        Message extra = s.measured ? null : Message.translation(KEYS + "unmeasured");
        if (s.projects.length > 0) {
            List<Message> names = new ArrayList<>();
            for (String id : s.projects) {
                Ambition.Project p = Ambition.Project.byId(id);
                if (p != null) {
                    names.add(Message.translation(p.nameKey()));
                }
            }
            extra = Message.translation(KEYS + "projects").param("list", join(names)).param("value", Prosperity.PROJECT_POT * names.size());
        }
        cmd.set("#SiteNote.TextSpans", extra == null ? Message.raw("") : extra);
        int share = (int) Math.round(100 * Prosperity.share(world, v));
        cmd.set("#ShareLine.TextSpans", Message.translation(KEYS + "share").param("value", share));
        cmd.set("#ShareLine.Style.TextColor", share >= 85 ? GOOD : share >= 65 ? MID : BAD);
        Message wear = v.tier() >= 2 ? Message.translation(KEYS + "wear").param("felled", s.felled)
                : s.potential() < s.origin ? Message.translation(KEYS + "regrow").param("planted", s.planted)
                : Message.translation(KEYS + "intact");
        cmd.set("#WearLine.TextSpans", wear);
    }

    private static Message part(String key, int value, int max) {
        return Message.translation(KEYS + "part." + key).param("value", value).param("max", max);
    }

    private static Message join(List<Message> parts) {
        Message out = Message.raw("");
        for (int i = 0; i < parts.size(); i++) {
            out = i == 0 ? parts.get(0) : Message.translation(KEYS + "and").param("a", out).param("b", parts.get(i));
        }
        return out;
    }

    // ---- Ambition ----

    private void ambition(UICommandBuilder cmd, UIEventBuilder events, World world, Village v) {
        EquilibreState s = v.equilibre();
        int a = (int) Math.floor(s.ambition);
        cmd.set("#AmbHeader.TextSpans", Message.translation(KEYS + "ambition").param("value", a));
        cmd.set("#AmbLine.TextSpans", Message.translation(KEYS + "ambition.hint").param("tier", Prosperity.COST_TIER)
                .param("conquest", Prosperity.COST_CONQUEST).param("rare", Prosperity.COST_RARE));
        choices.clear();
        List<Message[]> rows = new ArrayList<>();   // nom, état, bouton (null : pas de bouton)
        for (Ambition.Project p : Ambition.Project.values()) {
            boolean built = Ambition.built(v, p);
            if (!built && s.projects.length >= Prosperity.PROJECTS_MAX) {
                continue;
            }
            choices.add("Project:" + p.id());
            rows.add(new Message[] {
                    Message.translation(p.nameKey()),
                    built ? Message.translation(KEYS + "done")
                            : Message.translation(KEYS + "project.cost").param("cost", Prosperity.COST_PROJECT)
                            .param("count", p.quantity()).param("material", Message.translation(p.materialKey()))
                            .param("part", Message.translation(KEYS + "part.name." + p.part())).param("value", Prosperity.PROJECT_POT),
                    built ? null : Message.translation(KEYS + "button.build")});
        }
        Village wonder = Ambition.wonderOf(world, v.people());
        choices.add("Wonder");
        Message wonderState;
        if (wonder != null) {
            wonderState = wonder.id().equals(v.id()) ? Message.translation(KEYS + "done")
                    : Message.translation(KEYS + "wonder.taken").param("village", wonder.name());
        } else {
            List<Message> lux = new ArrayList<>();
            for (String item : Ambition.wonderLuxuries(world, v)) {
                lux.add(VillageBoard.itemName(item));
            }
            wonderState = Message.translation(KEYS + (lux.isEmpty() ? "wonder.cost" : "wonder.costLux")).param("cost", Prosperity.COST_WONDER)
                    .param("count", Prosperity.WONDER_ITEMS).param("list", join(lux))
                    .param("tier", Message.translation(Tiers.nameKey(Tiers.MAX)));
        }
        rows.add(new Message[] {Message.translation(Ambition.wonderKey(v.people())), wonderState,
                wonder == null ? Message.translation(KEYS + "button.build") : null});
        for (Village o : Ambition.allianceCandidates(world, v)) {
            if (rows.size() >= CHOICES) {
                break;
            }
            choices.add("Alliance:" + o.id());
            rows.add(new Message[] {Message.translation(KEYS + "alliance").param("village", o.name()),
                    Message.translation(KEYS + "alliance.cost").param("cost", Prosperity.COST_ALLIANCE)
                            .param("relation", Message.translation(Relations.KEYS + "state." + Relations.state(Relations.value(world, v, o)))),
                    Message.translation(KEYS + "button.ally")});
        }
        for (int i = 0; i < CHOICES; i++) {
            String n = Integer.toString(i);
            boolean shown = i < rows.size();
            cmd.set("#Choice" + n + ".Visible", shown);
            if (!shown) {
                continue;
            }
            Message[] r = rows.get(i);
            cmd.set("#ChoiceName" + n + ".TextSpans", r[0]);
            cmd.set("#ChoiceState" + n + ".TextSpans", r[1]);
            cmd.set("#ChoiceButton" + n + ".Visible", r[2] != null);
            if (r[2] != null) {
                cmd.set("#ChoiceButton" + n + ".Text", ButtonText.of(playerRef, r[2]));
                events.addEventBinding(CustomUIEventBindingType.Activating, "#ChoiceButton" + n, EventData.of("Action", "Choice" + n));
            }
        }
    }

    // ---- Voisins ----

    private static void neighbours(UICommandBuilder cmd, World world, Village v) {
        cmd.set("#NeighHeader.TextSpans", Message.translation(KEYS + "neighbours").param("range", Prosperity.SHARE_RANGE));
        List<Village> near = new ArrayList<>();
        for (Village o : Villages.registry(world).all()) {
            if (Prosperity.applies(o) && !o.id().equals(v.id())
                    && v.horizontalDistanceSquared(o.x(), o.z()) < (double) Prosperity.SHARE_RANGE * Prosperity.SHARE_RANGE) {
                near.add(o);
            }
        }
        near.sort(Comparator.comparingDouble(o -> v.horizontalDistanceSquared(o.x(), o.z())));
        cmd.set("#NoNeighbour.Visible", near.isEmpty());
        if (near.isEmpty()) {
            cmd.set("#NoNeighbour.TextSpans", Message.translation(KEYS + "neighbours.none"));
        }
        for (int i = 0; i < NEIGHBOURS; i++) {
            String n = Integer.toString(i);
            boolean shown = i < near.size();
            cmd.set("#Neigh" + n + ".Visible", shown);
            if (!shown) {
                continue;
            }
            Village o = near.get(i);
            int d = (int) Math.round(Math.sqrt(v.horizontalDistanceSquared(o.x(), o.z())));
            cmd.set("#Neigh" + n + ".TextSpans", Message.translation(KEYS + "neighbour").param("village", o.name())
                    .param("people", Message.translation(o.people().nameKey()))
                    .param("tier", Message.translation(Tiers.nameKey(o.tier()))).param("distance", d)
                    .param("dir", Message.translation(Villages.MESSAGES + "dir." + Requests.direction(o.x() - v.x(), o.z() - v.z())))
                    .param("trend", trendMessage(o)));
        }
    }

    // ---- Clics ----

    private void tell(Message m, boolean ok) {
        playerRef.sendMessage(m);
        NotificationUtil.sendNotification(playerRef.getPacketHandler(), m, ok ? NotificationStyle.Success : NotificationStyle.Warning);
    }

    @Override
    public void handleDataEvent(Ref<EntityStore> ref, Store<EntityStore> store, Event data) {
        if (data == null || data.action == null) {
            return;
        }
        World world = store.getExternalData().getWorld();
        Village village = Villages.registry(world).byId(villageId);
        if (village == null) {
            close();
            return;
        }
        String action = data.action;
        if (BoardTabs.handle(action, world, store, ref, playerRef, village)) {
            return;
        }
        Message why = null;
        boolean acted = false;
        if ("Relieve".equals(action)) {
            why = Ambition.relieve(world, store, ref, village);
            acted = true;
        } else if (action.startsWith("Choice")) {
            int i;
            try {
                i = Integer.parseInt(action.substring("Choice".length()));
            } catch (NumberFormatException e) {
                i = -1;
            }
            String choice = i >= 0 && i < choices.size() ? choices.get(i) : null;
            if (choice != null) {
                acted = true;
                if (choice.startsWith("Project:")) {
                    Ambition.Project p = Ambition.Project.byId(choice.substring("Project:".length()));
                    why = p == null ? null : Ambition.project(world, store, ref, village, p);
                } else if (choice.equals("Wonder")) {
                    why = Ambition.wonder(world, store, ref, village);
                } else if (choice.startsWith("Alliance:")) {
                    why = Ambition.alliance(world, store, ref, village, Villages.registry(world).byId(choice.substring("Alliance:".length())));
                }
            }
        }
        if (why != null) {
            tell(why, false);
        } else if (acted) {
            tell(Message.translation(KEYS + "done.toast"), true);
        }
        rebuild();
    }
}
