package dev.nakasar.hytale.peuples.equilibre;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.OptionalArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import dev.nakasar.hytale.peuples.village.Tiers;
import dev.nakasar.hytale.peuples.village.Village;
import dev.nakasar.hytale.peuples.village.Villages;
import org.joml.Vector3d;

import java.util.Locale;

/**
 * {@code /village avenir [action] [valeur]} (essai, admin) : prospérité, plafond, Potentiel, part, Ambition et bilan du
 * village le plus proche. Actions : {@code mesurer} (remesure le site), {@code prosperite N}, {@code ambition N},
 * {@code potentiel N}, {@code abattre N} (arbres à abattre par l'usure), {@code crise disette|epidemie|succession}.
 */
public final class FutureCommand extends AbstractPlayerCommand {

    private final OptionalArg<String> action = withOptionalArg("action", Prosperity.KEYS + "command.action", ArgTypes.STRING);
    private final OptionalArg<String> value = withOptionalArg("valeur", Prosperity.KEYS + "command.value", ArgTypes.STRING);

    public FutureCommand(String permission) {
        super("avenir", Prosperity.KEYS + "command.desc");
        requirePermission(permission);
    }

    @Override
    protected void execute(CommandContext context, Store<EntityStore> store, Ref<EntityStore> ref, PlayerRef player, World world) {
        Vector3d at = player.getTransform().getPosition();
        Village v = Villages.registry(world).nearest(at.x(), at.y(), at.z(), Villages.RADIUS);
        if (v == null || !Prosperity.applies(v)) {
            player.sendMessage(Message.translation(Villages.MESSAGES + "none").param("radius", Villages.RADIUS));
            return;
        }
        EquilibreState s = v.equilibre();
        String a = action.get(context);
        String raw = value.get(context);
        long day = Prosperity.day(store);
        if (a != null) {
            double n = 0;
            try {
                n = raw == null ? 0 : Double.parseDouble(raw);
            } catch (NumberFormatException ignored) {
                // valeur non numérique : crise
            }
            switch (a) {
                case "mesurer" -> {
                    SitePotential.Parts p = Prosperity.remeasure(world, v);
                    player.sendMessage(p == null ? Message.translation(Prosperity.KEYS + "command.unloaded")
                            : Message.translation(Prosperity.KEYS + "command.measured").param("water", p.water()).param("relief", p.relief())
                            .param("resources", p.resources()).param("crossroads", p.crossroads()));
                }
                case "prosperite" -> s.prosperity = Prosperity.clamp(n, 0, 100);
                case "ambition" -> s.ambition = Math.max(0, n);
                case "potentiel" -> s.potential = Math.max(0, n);
                case "abattre" -> s.fells = (int) Math.max(0, n);
                case "crise" -> {
                    switch (raw == null ? "" : raw) {
                        case "disette" -> s.famineUntil = day + Prosperity.FAMINE_DAYS - 1;
                        case "epidemie" -> s.epidemicUntil = day + Prosperity.EPIDEMIC_DAYS - 1;
                        case "succession" -> s.paralysedUntil = day + Prosperity.SUCCESSION_DAYS - 1;
                        default -> { }
                    }
                }
                default -> { }
            }
            if (!"mesurer".equals(a)) {
                player.sendMessage(Message.translation(Prosperity.KEYS + "command.set"));
            }
        }
        player.sendMessage(Message.translation(Prosperity.KEYS + "command.line").param("village", v.name())
                .param("prosperity", (int) Math.round(s.prosperity))
                .param("ceiling", Message.translation(Tiers.nameKey(Prosperity.ceiling(world, v))))
                .param("potential", (int) Math.round(s.potential()))
                .param("share", (int) Math.round(100 * Prosperity.share(world, v)))
                .param("ambition", (int) Math.floor(s.ambition))
                .param("balance", String.format(Locale.ROOT, "%+.2f", Prosperity.balance(world, v))));
    }
}
