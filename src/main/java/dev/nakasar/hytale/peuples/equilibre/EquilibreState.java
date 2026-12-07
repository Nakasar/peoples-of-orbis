package dev.nakasar.hytale.peuples.equilibre;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;

/**
 * L'équilibre d'un village (GDD « Plafonds, concurrence et rôle du joueur », Kevin, 7 décembre 2026), sauvé avec le
 * village : Potentiel du site et ses quatre parts, projets d'exception, Prospérité, déclin, crises en cours, Ambition,
 * merveille, alliances, et les arbres abattus par l'usure des gisements ({@link WornLands}). Modifié sur le thread du
 * monde par {@link Prosperity}.
 */
public final class EquilibreState {

    public static final BuilderCodec<EquilibreState> CODEC = BuilderCodec.builder(EquilibreState.class, EquilibreState::new)
            .append(new KeyedCodec<>("Measured", Codec.BOOLEAN), (s, v) -> s.measured = v != null && v, s -> s.measured)
            .documentation("Vrai quand le site a été mesuré sur le terrain (SitePotential).")
            .add()
            .append(new KeyedCodec<>("Water", Codec.INTEGER), (s, v) -> s.water = v == null ? 0 : v, s -> s.water).add()
            .append(new KeyedCodec<>("Relief", Codec.INTEGER), (s, v) -> s.relief = v == null ? 0 : v, s -> s.relief).add()
            .append(new KeyedCodec<>("Resources", Codec.INTEGER), (s, v) -> s.resources = v == null ? 0 : v, s -> s.resources).add()
            .append(new KeyedCodec<>("Crossroads", Codec.INTEGER), (s, v) -> s.crossroads = v == null ? 0 : v, s -> s.crossroads).add()
            .append(new KeyedCodec<>("Origin", Codec.DOUBLE), (s, v) -> s.origin = v == null ? -1 : v, s -> s.origin)
            .documentation("Potentiel d'origine (mesure + projets d'exception) : la repousse n'y remonte pas au-delà.")
            .add()
            .append(new KeyedCodec<>("Potential", Codec.DOUBLE), (s, v) -> s.potential = v == null ? -1 : v, s -> s.potential)
            .documentation("Potentiel du moment (usé par les paliers 2 et 3, repousse aux paliers 0 et 1).")
            .add()
            .append(new KeyedCodec<>("Projects", new ArrayCodec<>(Codec.STRING, String[]::new)),
                    (s, v) -> s.projects = v == null ? new String[0] : v, s -> s.projects)
            .documentation("Projets d'exception bâtis (Canal, Mine, Terrasses, Route), deux au plus.")
            .add()
            .append(new KeyedCodec<>("Prosperity", Codec.DOUBLE), (s, v) -> s.prosperity = v == null ? Prosperity.START : v, s -> s.prosperity).add()
            .append(new KeyedCodec<>("Yesterday", Codec.DOUBLE), (s, v) -> s.yesterday = v == null ? Prosperity.START : v, s -> s.yesterday).add()
            .append(new KeyedCodec<>("Week", new ArrayCodec<>(Codec.DOUBLE, Double[]::new)),
                    (s, v) -> s.week = v == null ? new Double[0] : v, s -> s.week)
            .documentation("Prospérité des sept derniers matins (tendance affichée aux voisins).")
            .add()
            .append(new KeyedCodec<>("Low", Codec.INTEGER), (s, v) -> s.low = v == null ? 0 : v, s -> s.low)
            .documentation("Jours de suite sous le seuil du déclin.")
            .add()
            .append(new KeyedCodec<>("Day", Codec.LONG), (s, v) -> s.day = v == null ? Long.MIN_VALUE : v, s -> s.day).add()
            .append(new KeyedCodec<>("Wear", Codec.DOUBLE), (s, v) -> s.wear = v == null ? 0 : v, s -> s.wear)
            .documentation("Potentiel perdu (positif) ou regagné (négatif) depuis le dernier arbre abattu ou replanté.")
            .add()
            .append(new KeyedCodec<>("Fells", Codec.INTEGER), (s, v) -> s.fells = v == null ? 0 : v, s -> s.fells)
            .documentation("Arbres à abattre autour du village (usure visible, WornLands).")
            .add()
            .append(new KeyedCodec<>("Plants", Codec.INTEGER), (s, v) -> s.plants = v == null ? 0 : v, s -> s.plants)
            .documentation("Pousses à replanter sur les souches (repousse visible, WornLands).")
            .add()
            .append(new KeyedCodec<>("Stumps", new ArrayCodec<>(Codec.STRING, String[]::new)),
                    (s, v) -> s.stumps = v == null ? new String[0] : v, s -> s.stumps)
            .documentation("Souches laissées par l'usure : « x,y,z,essence ».")
            .add()
            .append(new KeyedCodec<>("Felled", Codec.INTEGER), (s, v) -> s.felled = v == null ? 0 : v, s -> s.felled).add()
            .append(new KeyedCodec<>("Planted", Codec.INTEGER), (s, v) -> s.planted = v == null ? 0 : v, s -> s.planted).add()
            .append(new KeyedCodec<>("Paralysed", Codec.LONG), (s, v) -> s.paralysedUntil = v == null ? Long.MIN_VALUE : v, s -> s.paralysedUntil)
            .documentation("Dernier jour où le conseil est paralysé par une succession disputée.")
            .add()
            .append(new KeyedCodec<>("Famine", Codec.LONG), (s, v) -> s.famineUntil = v == null ? Long.MIN_VALUE : v, s -> s.famineUntil).add()
            .append(new KeyedCodec<>("Epidemic", Codec.LONG), (s, v) -> s.epidemicUntil = v == null ? Long.MIN_VALUE : v, s -> s.epidemicUntil).add()
            .append(new KeyedCodec<>("Crisis", Codec.STRING), (s, v) -> s.crisis = v, s -> s.crisis)
            .documentation("Dernière crise ou dernier événement : « type|jour ».")
            .add()
            .append(new KeyedCodec<>("Ambition", Codec.DOUBLE), (s, v) -> s.ambition = v == null ? 0 : v, s -> s.ambition).add()
            .append(new KeyedCodec<>("PlayerDay", Codec.LONG), (s, v) -> s.playerDay = v == null ? Long.MIN_VALUE : v, s -> s.playerDay)
            .documentation("Dernier jour où un joueur a aidé le village (demande, commande, raid).")
            .add()
            .append(new KeyedCodec<>("Over", Codec.INTEGER), (s, v) -> s.over = v == null ? 0 : v, s -> s.over)
            .documentation("Paliers pris au-dessus du plafond naturel (choix ambitieux).")
            .add()
            .append(new KeyedCodec<>("Wonder", Codec.STRING), (s, v) -> s.wonder = v, s -> s.wonder)
            .documentation("Merveille bâtie (une par peuple et par monde), ou absent.")
            .add()
            .append(new KeyedCodec<>("Allies", new ArrayCodec<>(Codec.STRING, String[]::new)),
                    (s, v) -> s.allies = v == null ? new String[0] : v, s -> s.allies)
            .documentation("Villages liés par une alliance scellée par un joueur : leur relation ne descend plus sous Allié.")
            .add()
            .append(new KeyedCodec<>("Declines", Codec.INTEGER), (s, v) -> s.declines = v == null ? 0 : v, s -> s.declines).add()
            .append(new KeyedCodec<>("EssorRest", Codec.DOUBLE), (s, v) -> s.essorRest = v == null ? 0 : v, s -> s.essorRest)
            .documentation("Reste fractionnaire de l'essor seul (moitié d'essor entre 30 et 50 de prospérité).")
            .add()
            .build();

    boolean measured;
    int water;
    int relief;
    int resources;
    int crossroads;
    double origin = -1;
    double potential = -1;
    String[] projects = new String[0];
    double prosperity = Prosperity.START;
    double yesterday = Prosperity.START;
    Double[] week = new Double[0];
    int low;
    long day = Long.MIN_VALUE;
    double wear;
    int fells;
    int plants;
    String[] stumps = new String[0];
    int felled;
    int planted;
    long paralysedUntil = Long.MIN_VALUE;
    long famineUntil = Long.MIN_VALUE;
    long epidemicUntil = Long.MIN_VALUE;
    String crisis;
    double ambition;
    long playerDay = Long.MIN_VALUE;
    int over;
    String wonder;
    String[] allies = new String[0];
    int declines;
    double essorRest;
    /** Plafond naturel calculé au matin (pas sauvé), -1 : à calculer. */
    int ceiling = -1;

    public EquilibreState() {
    }

    public EquilibreState copy() {
        EquilibreState c = new EquilibreState();
        c.measured = measured;
        c.water = water;
        c.relief = relief;
        c.resources = resources;
        c.crossroads = crossroads;
        c.origin = origin;
        c.potential = potential;
        c.projects = projects.clone();
        c.prosperity = prosperity;
        c.yesterday = yesterday;
        c.week = week.clone();
        c.low = low;
        c.day = day;
        c.wear = wear;
        c.fells = fells;
        c.plants = plants;
        c.stumps = stumps.clone();
        c.felled = felled;
        c.planted = planted;
        c.paralysedUntil = paralysedUntil;
        c.famineUntil = famineUntil;
        c.epidemicUntil = epidemicUntil;
        c.crisis = crisis;
        c.ambition = ambition;
        c.playerDay = playerDay;
        c.over = over;
        c.wonder = wonder;
        c.allies = allies.clone();
        c.declines = declines;
        c.essorRest = essorRest;
        c.ceiling = ceiling;
        return c;
    }

    public double prosperity() {
        return prosperity;
    }

    public double potential() {
        return potential < 0 ? Prosperity.UNMEASURED : potential;
    }

    public double ambition() {
        return ambition;
    }

    public String wonder() {
        return wonder;
    }

    public String[] projects() {
        return projects.clone();
    }

    static String[] with(String[] values, String value) {
        for (String v : values) {
            if (v.equals(value)) {
                return values;
            }
        }
        String[] grown = java.util.Arrays.copyOf(values, values.length + 1);
        grown[values.length] = value;
        return grown;
    }

    static boolean has(String[] values, String value) {
        for (String v : values) {
            if (v.equals(value)) {
                return true;
            }
        }
        return false;
    }
}
