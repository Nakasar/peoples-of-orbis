package dev.nakasar.hytale.peuples.world;

import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.system.tick.TickingSystem;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import dev.nakasar.hytale.peuples.PeuplesPlugin;
import dev.nakasar.hytale.peuples.request.GameClock;
import dev.nakasar.hytale.peuples.village.Villages;
import org.joml.Vector3d;

import java.util.List;
import java.util.Random;

/**
 * Le pas du monde vivant, dans le monde par défaut, joueurs connectés ou, sans joueur, quand la veille est active
 * ({@link Veille}) : chaque seconde les jeux et les charges (à
 * l'heure près des annonces rouges), toutes les {@value #INTERVAL} s le reste ; au changement de jour de jeu (le
 * matin, {@value GameClock#MORNING} h), les départs et tirages du jour.
 */
public final class WorldLifeSystem extends TickingSystem<EntityStore> {

    private static final float FAST = 1f;
    private static final float INTERVAL = 2f;

    private float fast;
    private float slow;
    /** Une résolution de charge attend déjà son tour sur le fil du monde. */
    private final java.util.concurrent.atomic.AtomicBoolean charge = new java.util.concurrent.atomic.AtomicBoolean();

    @Override
    public void tick(float dt, int systemIndex, Store<EntityStore> store) {
        World world = store.getExternalData().getWorld();
        if (world != Universe.get().getDefaultWorld()) {
            return;
        }
        if (Calendar.charging() && charge.compareAndSet(false, true)) {
            // La ruée se résout à l'image près : les dégâts tombent à la fin exacte de la zone rouge.
            world.execute(() -> {
                charge.set(false);
                try {
                    Calendar.stepCharge(world, world.getEntityStore().getStore());
                } catch (RuntimeException e) {
                    PeuplesPlugin.get().getLogger().atWarning().withCause(e).log("Peuples (monde vivant) : erreur de la ruée");
                }
            });
        }
        fast += dt;
        slow += dt;
        if (fast < FAST) {
            return;
        }
        float fastDt = fast;
        fast = 0f;
        boolean full = slow >= INTERVAL;
        float slowDt = slow;
        if (full) {
            slow = 0f;
        }
        world.execute(() -> {
            Store<EntityStore> s = world.getEntityStore().getStore();
            // Sans joueur, la veille fait tourner le monde comme si tous les joueurs étaient loin (Veille).
            if (Villages.registry(world).all().isEmpty() || !Veille.runs(world)) {
                return;
            }
            try {
                Hunts.step(world, s);
                List<Vector3d> players = WorldLife.players(world, s);
                Calendar.step(world, s, players, fastDt);
                if (full) {
                    if (Veille.on(world) && newDay(world, s)) {
                        // Matin : les dépôts sont chargés le temps des prélèvements du jour (ateliers, besoins).
                        Veille.withDeposits(world, () -> {
                            try {
                                daily(world, world.getEntityStore().getStore());
                                TradeRoutes.flushInboxes(world);
                            } catch (RuntimeException e) {
                                PeuplesPlugin.get().getLogger().atWarning().withCause(e).log("Peuples (monde vivant) : erreur du matin");
                            }
                        });
                    } else {
                        daily(world, s);
                    }
                    if (Veille.morningPending(world)) {
                        return; // le reste du pas attend le matin (départs et routes du jour d'abord)
                    }
                    Travellers.step(world, s, players, slowDt);
                    Travellers.letters(world, s);
                    Surroundings.step(world, s, players);
                    Traces.step(world, s, players);
                    Inns.step(world, s, players);
                    Hamlets.step(world, s, players);
                    HamletTrips.step(world, s, players, slowDt);
                    TradeCaravans.step(world, s, players, slowDt);
                    TradeRoutes.flushInboxes(world);
                    Garrisons.step(world, s, players);
                    Markets.step(world, s, players);
                    dev.nakasar.hytale.peuples.annex.Ouvrages.step(world, s, players);
                    Banners.step(world, s, players);
                    Camps.step(world, s, players);
                    Relations.step(world, s, players);
                    Sites.retry(world);
                }
            } catch (RuntimeException e) {
                PeuplesPlugin.get().getLogger().atWarning().withCause(e).log("Peuples (monde vivant) : erreur du pas");
            }
        });
    }

    private static boolean newDay(World world, Store<EntityStore> store) {
        return WorldLife.registry(world).getLong(WorldLifeRegistry.Part.CALENDAR, "day", Long.MIN_VALUE) != GameClock.day(store);
    }

    /** Une fois par jour de jeu : départs, campements, relations, auberges, vestiges. */
    private static void daily(World world, Store<EntityStore> store) {
        WorldLifeRegistry r = WorldLife.registry(world);
        long day = GameClock.day(store);
        if (r.getLong(WorldLifeRegistry.Part.CALENDAR, "day", Long.MIN_VALUE) == day) {
            return;
        }
        r.put(WorldLifeRegistry.Part.CALENDAR, "day", Long.toString(day));
        Random random = new Random();
        Traces.seed(world);
        Relations.morning(world, store, day, random);
        Travellers.morning(world, store, random);
        Camps.morning(world, store, day, random);
        Inns.morning(world, store, day);
        Hamlets.seed(world);
        HamletTrips.morning(world, store, random);
        Allegiance.morning(world, store, day, random);
        TradeAccess.morning(world, day);
        // Équilibre (GDD « Plafonds ») : Potentiel, prospérité, crises, déclin, lieux-dits disputés, avant l'essor du jour.
        dev.nakasar.hytale.peuples.equilibre.Prosperity.morning(world, store, day, random);
        // Villages qui grandissent seuls : récolte au dépôt et essor du jour, avant les besoins (Autonomy).
        Autonomy.harvest(world, store, day);
        // Besoins, nouvelles du Klops et engagements avant les routes : les cases des commandes sont posées avant les départs.
        TradeNeeds.morning(world, store, day, random);
        TradeRoutes.morning(world, store, day, random);
        Markets.morning(world, store, day, random);
        // Ateliers : ressources du jour prises au dépôt, sinon à l'arrêt (workshop/Inputs).
        dev.nakasar.hytale.peuples.workshop.Inputs.morning(world, store);
        // Conseil du matin des villages autonomes : ateliers, terrains, avant-postes (Autonomy).
        Autonomy.council(world, store, day, random);
        // Décisions sur les données, dépôts chargés : chantier du palier, projets de terrain, réparations (Autonomy) ;
        // la pose des blocs attend que le village soit chargé.
        Autonomy.decide(world, store, day);
    }
}
