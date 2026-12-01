package dev.nakasar.hytale.peuples.workshop;

import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.NotificationStyle;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import dev.nakasar.hytale.peuples.request.GameClock;
import dev.nakasar.hytale.peuples.request.Requests;
import dev.nakasar.hytale.peuples.village.Chantiers;
import dev.nakasar.hytale.peuples.village.Village;
import dev.nakasar.hytale.peuples.village.VillageBoard;
import dev.nakasar.hytale.peuples.village.VillageLayout;
import dev.nakasar.hytale.peuples.village.Villages;
import dev.nakasar.hytale.peuples.village.WorkshopState;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Les ateliers sont des raffineries (Kevin, 2026-11-16, doc « Structurer les types de bâtiments ») : chaque matin, un
 * atelier d'artisanat prend au dépôt du village ses ressources du jour ({@code Inputs} de l'asset Workshop, quantité par
 * niveau). Sans elles il est « à l'arrêt » ce jour-là : boutique fermée et pas de Part de l'Hôte. Ses commandes et sa
 * montée de niveau restent ouvertes : les joueurs peuvent le faire grandir en le nourrissant eux-mêmes. Les ressources
 * arrivent par le convoi d'un avant-poste, une route commerciale ou les joueurs.
 */
public final class Inputs {

    private Inputs() {
    }

    /** Ressources du jour de l'atelier à son niveau actuel (objet → quantité). Vide : rien à consommer. */
    public static Map<String, Integer> needs(Village village, Workshop w) {
        Map<String, Integer> out = new LinkedHashMap<>();
        if (w.inputs().length == 0) {
            return out;
        }
        WorkshopState ws = village.workshopIfPresent(w.getId());
        int level = ws == null ? 1 : Math.max(1, ws.level());
        for (VillageLayout.Material m : w.inputs()) {
            out.merge(m.itemId(), m.quantity() * level, Integer::sum);
        }
        return out;
    }

    /** Vrai si l'atelier tourne ce jour (pas de ressources à consommer, ou elles ont été prises ce matin). */
    public static boolean running(Village village, Workshop w) {
        WorkshopState ws = village.workshopIfPresent(w.getId());
        return w.inputs().length == 0 || ws == null || !ws.stopped();
    }

    /** Matins de terroir gardés au dépôt au plus (au-delà, le bâtiment du terroir ne verse plus rien). */
    public static final int TERROIR_STOCK = 4;
    /** Matins de production d'artisanat de luxe gardés au dépôt au plus (au-delà, l'atelier garde le luxe importé). */
    public static final int CRAFT_STOCK = 4;

    /** Dernier matin traité par village|atelier pour le terroir et l'artisanat de luxe (une fois par jour de jeu). */
    private static final Map<String, Long> LUXURY_DAY = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Prélèvement du matin pour tous les ateliers ouverts des villages (thread du monde, une fois par jour de jeu), puis
     * production des luxes : terroir et artisanat de luxe (Kevin, 1er décembre 2026).
     */
    public static void morning(World world, Store<EntityStore> store) {
        long day = GameClock.day(store);
        for (Village village : Villages.registry(world).all()) {
            for (Workshop w : Workshops.opened(village)) {
                if (w.inputs().length > 0) {
                    consume(world, village, w, day);
                }
                if (village.isHamlet()) {
                    continue;
                }
                if (w.terroir() != null) {
                    terroir(world, village, w, day);
                }
                if (w.craft() != null) {
                    craft(world, village, w, day);
                }
            }
        }
    }

    /**
     * Bâtiment du terroir debout (Kevin, 1er décembre 2026 : « dès leur premier palier atteignable sans luxe, un bâtiment
     * de production qui leur permet de récupérer une ressource de luxe à exporter ») : il verse le luxe du peuple au
     * dépôt chaque matin dès le palier {@link dev.nakasar.hytale.peuples.world.TradeAccess#TERROIR_EXPORT}, jusqu'à
     * {@value #TERROIR_STOCK} matins d'avance.
     */
    static void terroir(World world, Village village, Workshop w, long day) {
        if (village.tier() < dev.nakasar.hytale.peuples.world.TradeAccess.TERROIR_EXPORT || !once(village, w, day)) {
            return;
        }
        Map<String, Integer> deposit = Villages.depositContents(world, village);
        if (deposit == null) {
            return; // dépôt pas chargé : la caravane part quand même pleine (source TERROIR), rien ne se perd
        }
        VillageLayout.Material m = w.terroir();
        if (deposit.getOrDefault(m.itemId(), 0) >= m.quantity() * TERROIR_STOCK) {
            return;
        }
        dev.nakasar.hytale.peuples.world.TradeRoutes.deliver(world, village,
                java.util.List.of(new com.hypixel.hytale.server.core.inventory.ItemStack(m.itemId(), m.quantity())));
    }

    /**
     * Artisanat de luxe (Kevin, 1er décembre 2026 : « ces bâtiments d'artisanat vont consommer des ressources de luxe
     * importées pour produire à leur tour des ressources exportables ») : l'atelier qui tourne prend au dépôt son luxe
     * importé et y verse sa production (× niveau), tant qu'il en reste moins de {@value #CRAFT_STOCK} matins.
     */
    static void craft(World world, Village village, Workshop w, long day) {
        if (!running(village, w) || !once(village, w, day)) {
            return;
        }
        Workshop.Craft c = w.craft();
        Map<String, Integer> deposit = Villages.depositContents(world, village);
        ItemContainer chest = Villages.depositChest(world, village);
        if (deposit == null || chest == null) {
            return;
        }
        WorkshopState ws = village.workshopIfPresent(w.getId());
        int level = ws == null ? 1 : Math.max(1, ws.level());
        int made = c.output().quantity() * level;
        if (deposit.getOrDefault(c.output().itemId(), 0) >= made * CRAFT_STOCK) {
            return;
        }
        for (VillageLayout.Material m : c.inputs()) {
            if (deposit.getOrDefault(m.itemId(), 0) < m.quantity()) {
                return; // luxe importé pas (encore) au dépôt : pas de production ce matin
            }
        }
        for (VillageLayout.Material m : c.inputs()) {
            Requests.take(chest, m.itemId(), m.quantity());
        }
        dev.nakasar.hytale.peuples.world.TradeRoutes.deliver(world, village,
                java.util.List.of(new com.hypixel.hytale.server.core.inventory.ItemStack(c.output().itemId(), made)));
    }

    /** Vrai la première fois ce jour pour ce village et cet atelier. */
    private static boolean once(Village village, Workshop w, long day) {
        Long was = LUXURY_DAY.put(village.id() + "|" + w.getId(), day);
        return was == null || was != day;
    }

    /** Admin : oublie les matins traités (rechargement). */
    public static void clearAll() {
        LUXURY_DAY.clear();
    }

    /** Prend les ressources du jour au dépôt, ou met l'atelier à l'arrêt (annonce au changement d'état). */
    static void consume(World world, Village village, Workshop w, long day) {
        WorkshopState ws = village.workshop(w.getId());
        if (ws.inputDay() == day) {
            return;
        }
        boolean wasStopped = ws.stopped() && ws.inputDay() != Long.MIN_VALUE;
        Map<String, Integer> needs = needs(village, w);
        Map<String, Integer> deposit = Villages.depositContents(world, village);
        ItemContainer chest = Villages.depositChest(world, village);
        if (deposit == null || chest == null) {
            // Dépôt pas chargé : on ne juge pas l'atelier, il garde l'état de la veille et réessaie au prochain matin.
            return;
        }
        Map<String, Integer> missing = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> e : needs.entrySet()) {
            int have = deposit.getOrDefault(e.getKey(), 0);
            if (have < e.getValue()) {
                missing.put(e.getKey(), e.getValue() - have);
            }
        }
        if (missing.isEmpty()) {
            for (Map.Entry<String, Integer> e : needs.entrySet()) {
                Requests.take(chest, e.getKey(), e.getValue());
            }
            ws.setInputs(day, false);
            if (wasStopped) {
                Chantiers.announce(world, village, Message.translation(Workshops.KEYS + "inputsBack")
                        .param("building", Message.translation(w.nameKey())), null, NotificationStyle.Success);
            }
            return;
        }
        ws.setInputs(day, true);
        if (!wasStopped) {
            Chantiers.announce(world, village, Message.translation(Workshops.KEYS + "inputsStopped")
                    .param("building", Message.translation(w.nameKey())).param("list", list(missing)), null, NotificationStyle.Warning);
        }
    }

    /** « 4 Peau légère, 2 Sel » pour les messages. */
    public static Message list(Map<String, Integer> items) {
        Message out = Message.empty();
        boolean first = true;
        for (Map.Entry<String, Integer> e : items.entrySet()) {
            if (!first) {
                out.insert(Message.raw(", "));
            }
            first = false;
            out.insert(Message.translation(Workshops.KEYS + "materialLine").param("count", e.getValue())
                    .param("item", VillageBoard.itemName(e.getKey())));
        }
        return out;
    }
}
