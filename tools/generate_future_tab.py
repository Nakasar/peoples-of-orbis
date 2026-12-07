#!/usr/bin/env python3
"""Onglet « Avenir » du panneau du village et textes de l'équilibre (GDD « Plafonds, concurrence et rôle du joueur »,
Kevin, 7 décembre 2026).

    python3 tools/generate_future_tab.py

Écrit :
  Common/UI/Custom/Pages/Nakasar/Peuples/FuturePage_<Peuple>.ui, FuturePage.ui   onglet Avenir (equilibre/FuturePage.java)
  Server/Languages/{fr-FR,en-US}/nakasar_peuples.lang                             bloc des textes de l'équilibre

Les règles (Potentiel, prospérité, crises, Ambition) sont dans src/main/java/.../equilibre/ ; leurs constantes sont
lues par tools/simulate_equilibre.py.
"""
from pathlib import Path

from generate_board_ui import COMMON, MEMORIES, OUT, PANEL_HEIGHT, PANEL_WIDTH, THEMES, label, tab_strip

TOOLS = Path(__file__).resolve().parent
ROOT = TOOLS.parent
RES = ROOT / "src/main/resources"

LANG_BEGIN = "# ---- Équilibre des villages (généré par tools/generate_future_tab.py, ne pas modifier à la main) ----"
LANG_END = "# ---- Fin de l'équilibre des villages ----"

CHOICES = 6       # equilibre/FuturePage.CHOICES
NEIGHBOURS = 3    # equilibre/FuturePage.NEIGHBOURS


def future_page(theme_id):
    """En haut, deux encarts : la prospérité (valeur, tendance, essor, plafond, crise et bouton d'aide) et le site (quatre
    parts du Potentiel, projets, part des ressources, usure des bois). Dessous, l'Ambition et ses choix (une ligne
    par choix : nom, ce qu'il coûte, bouton), puis les voisins qui puisent aux mêmes gisements."""
    t = THEMES[theme_id]
    acc, band, title = t["accent"], t["band"], t["title"]
    emblem = (f'Background: (TexturePath: "{MEMORIES}{t["emblem"]}.png", Color: {acc});' if t["emblem"]
              else "Visible: false;")
    L = []
    w = L.append
    w('$C = "../../../Common.ui";')
    w("")
    w(f"// Généré par tools/generate_future_tab.py (thème {theme_id or 'neutre'}) : ne pas modifier à la main.")
    w("")
    w(f"@Accent = {acc};")
    w(f"@Section = LabelStyle(FontSize: 15, RenderBold: true, RenderUppercase: true, TextColor: {title}, VerticalAlignment: Center);")
    w("@Body = LabelStyle(FontSize: 14, TextColor: #c9d1d9, Wrap: true);")
    w("@SmallWrap = LabelStyle(FontSize: 13, TextColor: #96a9be, Wrap: true);")
    w("")
    w("$C.@PageOverlay {")
    w("  LayoutMode: Middle;")
    w("")
    w("  $C.@DecoratedContainer {")
    w(f"    Anchor: (Width: {PANEL_WIDTH}, Height: {PANEL_HEIGHT});")
    w("")
    w("    #Title {")
    w("      Group {")
    w("        LayoutMode: Center;")
    w(f"        Group #TitleEmblem {{ Anchor: (Width: 26, Height: 26, Right: 8); {emblem} }}")
    w(f'        Label #PageTitle {{ Style: (...$C.@TitleStyle, FontSize: 16, TextColor: {title}); }}')
    w("      }")
    w("    }")
    w("")
    w("    #Content {")
    w("      LayoutMode: Top;")
    w("      Padding: (Full: 17, Top: 12);")
    tab_strip(w, acc, "Future")
    w("      Group {")
    w("        LayoutMode: Left;")
    w("        Anchor: (Height: 214, Top: 6);")
    # Prospérité
    w("        Group {")
    w("          LayoutMode: Top;")
    w("          FlexWeight: 1;")
    w("          Anchor: (Right: 14);")
    w("          Padding: (Horizontal: 16, Vertical: 10);")
    w(f"          Background: (Color: {band}(0.75));")
    w(f'          {label("ProsHeader", "@Section", anchor="Height: 22")}')
    w(f'          {label("ProsValue", "LabelStyle(FontSize: 22, RenderBold: true, TextColor: #e8c46a, VerticalAlignment: Center)", anchor="Height: 32, Top: 4")}')
    w(f'          {label("ProsLine", "@Body", anchor="Height: 22, Top: 2")}')
    w(f'          {label("CeilLine", "@Body", anchor="Height: 40, Top: 2")}')
    w(f'          {label("CrisisLine", "@SmallWrap", anchor="Top: 2", extra=" FlexWeight: 1;")}')
    w("          Group {")
    w("            LayoutMode: Left;")
    w("            Anchor: (Height: 30);")
    w("            Group { FlexWeight: 1; }")
    w('            $C.@SmallSecondaryTextButton #Relieve { @Text = ""; @Anchor = Anchor(Width: 260, Height: 30); }')
    w("          }")
    w("        }")
    # Site
    w("        Group {")
    w("          LayoutMode: Top;")
    w("          Anchor: (Width: 430);")
    w("          Padding: (Horizontal: 16, Vertical: 10);")
    w(f"          Background: (Color: {band}(0.75));")
    w(f'          {label("SiteHeader", "@Section", anchor="Height: 22")}')
    for i in range(4):
        w(f'          {label(f"Site{i}", "@Body", anchor="Height: 20, Top: 2")}')
    w(f'          {label("SiteNote", "@SmallWrap", anchor="Height: 34, Top: 2")}')
    w(f'          {label("ShareLine", "LabelStyle(FontSize: 14, RenderBold: true, TextColor: #c9d1d9, Wrap: true)", anchor="Height: 20, Top: 2")}')
    w(f'          {label("WearLine", "@SmallWrap", anchor="Top: 2", extra=" FlexWeight: 1;")}')
    w("        }")
    w("      }")
    # Ambition
    w(f'      {label("AmbHeader", "@Section", anchor="Height: 24, Top: 12")}')
    w(f'      {label("AmbLine", "@SmallWrap", anchor="Height: 36, Bottom: 4")}')
    w("      Group #Choices {")
    w("        LayoutMode: Top;")
    for i in range(CHOICES):
        w(f"        Group #Choice{i} {{")
        w("          LayoutMode: Left;")
        w(f"          Anchor: (Height: 48, Bottom: {4 if i < CHOICES - 1 else 0});")
        w("          Padding: (Horizontal: 12, Vertical: 4);")
        w(f"          Background: (Color: {band}(0.55));")
        w("          Group {")
        w("            LayoutMode: Top;")
        w("            FlexWeight: 1;")
        w(f'            {label(f"ChoiceName{i}", f"LabelStyle(FontSize: 15, RenderBold: true, TextColor: {acc}, VerticalAlignment: Center)", anchor="Height: 20")}')
        w(f'            {label(f"ChoiceState{i}", "@SmallWrap", anchor="Top: 1", extra=" FlexWeight: 1;")}')
        w("          }")
        w(f'          $C.@SmallSecondaryTextButton #ChoiceButton{i} {{ @Text = ""; @Anchor = Anchor(Width: 170, Height: 32, Left: 12); }}')
        w("        }")
    w("      }")
    # Voisins
    w(f'      {label("NeighHeader", "@Section", anchor="Height: 24, Top: 12, Bottom: 2")}')
    w(f'      {label("NoNeighbour", "@Body", anchor="Height: 22")}')
    for i in range(NEIGHBOURS):
        w(f'      {label(f"Neigh{i}", "@Body", anchor="Height: 22")}')
    w("      Group { FlexWeight: 1; }")
    w("      Group {")
    w("        LayoutMode: Left;")
    w("        Anchor: (Height: 36, Top: 6);")
    w(f'        {label("Rule", "@SmallWrap", extra=" FlexWeight: 1;")}')
    w("      }")
    w("    }")
    w("  }")
    w("}")
    w("")
    w("$C.@BackButton {}")
    return "\n".join(L).replace("Style: LabelStyle(", "Style: (") + "\n"


# ---- Textes ----

WONDERS_FR = {
    "Kweebec": "le Grand Arbre-Chant",
    "Trork": "le Totem des Mille Crocs",
    "Feran": "le Puits des Vents",
    "Renonce": "le Phare de Givre",
    "Slothian": "le Sanctuaire du Long Sommeil",
}
WONDERS_EN = {
    "Kweebec": "the Great Singing Tree",
    "Trork": "the Totem of a Thousand Fangs",
    "Feran": "the Well of Winds",
    "Renonce": "the Frost Lighthouse",
    "Slothian": "the Sanctuary of the Long Sleep",
}

FR = {
    # Annonces et registre
    "equilibre.crisis.famine": "Disette à {village} : les greniers sont vides, le village vit sur ses réserves.",
    "equilibre.crisis.epidemic": "Une fièvre court à {village} : les ateliers tournent au ralenti.",
    "equilibre.crisis.succession": "À {village}, la mort du chef ouvre une succession disputée : le conseil ne décide plus rien pour quelques jours.",
    "equilibre.crisis.schism": "Schisme à {village} : une lignée mécontente s'en va, et emmène avec elle un lieu-dit.",
    "equilibre.crisisTitle.famine": "Disette",
    "equilibre.crisisTitle.epidemic": "Épidémie",
    "equilibre.crisisTitle.succession": "Succession disputée",
    "equilibre.crisisTitle.schism": "Schisme",
    "equilibre.decline": "{village} n'arrive plus à tenir son rang et redevient {tier} : {count} bâtiments sont désertés (personne n'est mort, rien n'a brûlé).",
    "equilibre.declineTitle": "Le village décline",
    "equilibre.overCeiling": "Poussé par un voyageur ambitieux, {village} vise {tier} au-delà de ce que son site peut nourrir.",
    "equilibre.project.Canal": "Canal",
    "equilibre.project.Mine": "Mine profonde",
    "equilibre.project.Terrasses": "Terrasses",
    "equilibre.project.Route": "Route pavée",
    "equilibre.project.done": "{village} achève un projet d'exception : {project} (+{value} au Potentiel du site).",
    "equilibre.project.council": "Après des années d'efforts, le conseil de {village} achève seul un projet d'exception : {project} (+{value} au Potentiel).",
    "equilibre.material.stone": "pierres taillées (pavés ou briques)",
    "equilibre.material.trunk": "troncs",
    "equilibre.wonder.done": "{village} élève {wonder}, la merveille de son peuple !",
    "equilibre.alliance.done": "{a} et {b} scellent une alliance : leur amitié ne faiblira plus.",
    "equilibre.relief.done.famine": "Les vivres apportés à {village} mettent fin à la disette.",
    "equilibre.relief.done.epidemic": "Les remèdes apportés à {village} viennent à bout de la fièvre.",
    "equilibre.relief.done.succession": "Ton soutien tranche la succession de {village} : le conseil reprend ses décisions.",
    # Raisons d'un refus
    "equilibre.why.rank": "Il faut être au moins {rank} du village.",
    "equilibre.rank.Ami": "Ami",
    "equilibre.rank.Hote": "Hôte",
    "equilibre.why.built": "C'est déjà fait.",
    "equilibre.why.projects": "Un village ne mène pas plus de {max} projets d'exception.",
    "equilibre.why.ambition": "Le village n'a pas assez d'Ambition ({cost} demandés).",
    "equilibre.why.exceptional": "Il faut {count} objet(s) d'exception sur toi : trophée de boss ou de raid, Graine d'écho.",
    "equilibre.why.material": "Il faut {count} {material} sur toi.",
    "equilibre.why.tier": "La merveille demande un village au palier {tier}.",
    "equilibre.why.wonderTaken": "Le peuple a déjà sa merveille : à {village}.",
    "equilibre.why.luxury": "Il manque un présent d'un peuple ami : {item}.",
    "equilibre.why.allianceRank": "Il faut être au moins Ami de ce village et de {village}.",
    "equilibre.why.noCrisis": "Le village ne traverse aucune crise.",
    "equilibre.why.food": "Il faut {count} vivres sur toi.",
    "equilibre.why.cure": "Il faut {count} potions sur toi.",
    # Rumeurs
    "equilibre.rumour.famine": "On dit que la disette frappe {village}.",
    "equilibre.rumour.epidemic": "On dit qu'une fièvre court à {village}.",
    "equilibre.rumour.succession": "On dit que la succession du chef divise {village}.",
    "equilibre.rumour.schism": "On dit qu'une lignée a quitté {village} pour un lieu-dit.",
    "equilibre.rumour.decline": "On dit que {village} a perdu de sa superbe : des maisons y restent vides.",
    "equilibre.rumour.wonder": "On dit que {village} a élevé une merveille.",
    "equilibre.rumour.rising": "On dit que {village} prospère ces jours-ci.",
    "equilibre.rumour.falling": "On dit que {village} traverse des jours difficiles.",
    "equilibre.rumour.woods": "On dit que les bois reculent autour de {village}.",
    # Onglet Avenir
    "equilibre.page.tab": "Avenir",
    "equilibre.page.title": "{village} : avenir",
    "equilibre.page.prosperity": "Prospérité",
    "equilibre.page.value": "{value} / 100 {trend}",
    "equilibre.page.trend.up": "(en hausse)",
    "equilibre.page.trend.down": "(en baisse)",
    "equilibre.page.trend.flat": "(stable)",
    "equilibre.page.growth.full": "Essor seul : plein. Bilan du jour {balance}.",
    "equilibre.page.growth.half": "Essor seul : moitié. Bilan du jour {balance}.",
    "equilibre.page.growth.stopped": "Essor seul : arrêté. Bilan du jour {balance}.",
    "equilibre.page.ceiling": "Plafond naturel : {tier}. Plus haut, le site ne nourrit pas le village sans un choix ambitieux.",
    "equilibre.page.ceiling.max": "Plafond naturel : {tier}. Le site peut nourrir le plus haut palier.",
    "equilibre.page.ceiling.over": "Au-dessus de son plafond naturel ({tier}) : la prospérité baissera sans aide.",
    "equilibre.page.crisis.famine": "Disette en cours. {food} vivres la font cesser.",
    "equilibre.page.crisis.epidemic": "Épidémie en cours : savoir-faire des ateliers réduit de moitié. {cure} potions en viennent à bout.",
    "equilibre.page.crisis.succession": "Succession disputée : le conseil ne décide rien. Un Ami peut trancher.",
    "equilibre.page.low": "Prospérité trop basse : le village perdra un palier dans {days} jours s'il ne se reprend pas.",
    "equilibre.page.calm": "Aucune crise en cours.",
    "equilibre.page.button.relief.famine": "Donner {food} vivres",
    "equilibre.page.button.relief.epidemic": "Donner {cure} potions",
    "equilibre.page.button.relief.succession": "Soutenir l'héritier",
    "equilibre.page.site": "Site : {value} / {origin}",
    "equilibre.page.part.water": "Eau : {value} / {max}",
    "equilibre.page.part.relief": "Relief : {value} / {max}",
    "equilibre.page.part.resources": "Ressources : {value} / {max}",
    "equilibre.page.part.crossroads": "Carrefour : {value} / {max}",
    "equilibre.page.part.name.water": "eau",
    "equilibre.page.part.name.relief": "relief",
    "equilibre.page.part.name.resources": "ressources",
    "equilibre.page.part.name.crossroads": "carrefour",
    "equilibre.page.unmeasured": "Site pas encore arpenté : valeurs moyennes en attendant.",
    "equilibre.page.projects": "Projets d'exception : {list} (+{value}).",
    "equilibre.page.and": "{a}, {b}",
    "equilibre.page.share": "Part des ressources : {value} %",
    "equilibre.page.wear": "Les gisements s'usent : {felled} arbres abattus autour du village.",
    "equilibre.page.regrow": "Les gisements repoussent : {planted} pousses replantées.",
    "equilibre.page.intact": "Les gisements sont intacts.",
    "equilibre.page.ambition": "Ambition : {value}",
    "equilibre.page.ambition.hint": "Tes services l'emplissent. Elle paie aussi un palier au-dessus du plafond ({tier}, si tu as aidé le village ces dix jours), une conquête ({conquest}) et une spécialité rare ({rare}).",
    "equilibre.page.done": "Fait.",
    "equilibre.page.project.cost": "{cost} d'Ambition, 1 objet d'exception, {count} {material} : +{value} au site ({part}).",
    "equilibre.page.button.build": "Lancer",
    "equilibre.page.wonder.taken": "Déjà élevée par {village}.",
    "equilibre.page.wonder.cost": "Village au palier {tier}, {cost} d'Ambition, {count} objets d'exception. Une par peuple et par monde.",
    "equilibre.page.wonder.costLux": "Village au palier {tier}, {cost} d'Ambition, {count} objets d'exception et un présent de chaque peuple ami : {list}.",
    "equilibre.page.alliance": "Alliance avec {village}",
    "equilibre.page.alliance.cost": "{cost} d'Ambition, Ami des deux villages. Aujourd'hui : {relation}.",
    "equilibre.page.button.ally": "Sceller",
    "equilibre.page.neighbours": "Voisins (moins de {range} blocs)",
    "equilibre.page.neighbours.none": "Aucun village ne puise aux mêmes gisements.",
    "equilibre.page.neighbour": "{village} ({people}, {tier}) à {distance} blocs au {dir} {trend}",
    "equilibre.page.done.toast": "C'est fait.",
    "equilibre.page.rule": "Chaque site nourrit un palier : l'eau, le relief, les ressources et les routes le fixent, les voisins le partagent. Sans toi, le village s'y tient ; avec toi, il peut viser plus haut.",
    # Commande
    "equilibre.command.desc": "Prospérité, plafond et Ambition du village le plus proche",
    "equilibre.command.line": "{village} : prospérité {prosperity}, plafond {ceiling}, Potentiel {potential}, part {share} %, Ambition {ambition}, bilan {balance}.",
    "equilibre.command.measured": "Site remesuré : eau {water}, relief {relief}, ressources {resources}, carrefour {crossroads}.",
    "equilibre.command.unloaded": "Terrain pas assez chargé pour mesurer le site.",
    "equilibre.command.set": "Valeur changée.",
    "equilibre.command.action": "mesurer, prosperite, ambition, potentiel, abattre ou crise",
    "equilibre.command.value": "nombre, ou disette / epidemie / succession",
    # Ailleurs
    "chantier.blocker.CEILING": "Le site ne peut pas nourrir le palier suivant (plafond naturel) : il faudrait un choix ambitieux d'un joueur.",
    "chantier.blocker.PARALYSED": "Succession disputée : le conseil ne lance aucun chantier.",
    "board.chantier.deserted": "Déserté : {building} (rebâti au prochain chantier)",
    "conquest.owner.contest": "{hamlet} se tourne vers {village}, plus fort (avant : {from}).",
    "conquest.rumour.contest": "On dit que {hamlet} s'est tourné vers {village}, plus fort que son ancien maître.",
}
FR.update({f"equilibre.wonder.{p}": n[0].upper() + n[1:] for p, n in WONDERS_FR.items()})

EN = {
    "equilibre.crisis.famine": "Famine in {village}: the granaries are empty, the village lives on its stores.",
    "equilibre.crisis.epidemic": "A fever spreads in {village}: workshops slow down.",
    "equilibre.crisis.succession": "In {village}, the chief's death opens a disputed succession: the council decides nothing for a few days.",
    "equilibre.crisis.schism": "Schism in {village}: a discontented family leaves, taking a hamlet with it.",
    "equilibre.crisisTitle.famine": "Famine",
    "equilibre.crisisTitle.epidemic": "Epidemic",
    "equilibre.crisisTitle.succession": "Disputed succession",
    "equilibre.crisisTitle.schism": "Schism",
    "equilibre.decline": "{village} can no longer hold its rank and becomes {tier} again: {count} buildings are deserted (nobody died, nothing burnt).",
    "equilibre.declineTitle": "The village declines",
    "equilibre.overCeiling": "Pushed by an ambitious traveller, {village} aims for {tier}, beyond what its site can feed.",
    "equilibre.project.Canal": "Canal",
    "equilibre.project.Mine": "Deep mine",
    "equilibre.project.Terrasses": "Terraces",
    "equilibre.project.Route": "Paved road",
    "equilibre.project.done": "{village} completes an exceptional project: {project} (+{value} site Potential).",
    "equilibre.project.council": "After years of effort, the council of {village} completes an exceptional project on its own: {project} (+{value} Potential).",
    "equilibre.material.stone": "cut stones (cobbles or bricks)",
    "equilibre.material.trunk": "logs",
    "equilibre.wonder.done": "{village} raises {wonder}, the wonder of its people!",
    "equilibre.alliance.done": "{a} and {b} seal an alliance: their friendship will not weaken.",
    "equilibre.relief.done.famine": "The food brought to {village} ends the famine.",
    "equilibre.relief.done.epidemic": "The remedies brought to {village} break the fever.",
    "equilibre.relief.done.succession": "Your support settles the succession of {village}: the council decides again.",
    "equilibre.why.rank": "You must be at least {rank} of the village.",
    "equilibre.rank.Ami": "Friend",
    "equilibre.rank.Hote": "Host",
    "equilibre.why.built": "Already done.",
    "equilibre.why.projects": "A village leads no more than {max} exceptional projects.",
    "equilibre.why.ambition": "The village lacks Ambition ({cost} needed).",
    "equilibre.why.exceptional": "You need {count} exceptional item(s): a boss or raid trophy, an Echo Seed.",
    "equilibre.why.material": "You need {count} {material}.",
    "equilibre.why.tier": "The wonder needs a village at tier {tier}.",
    "equilibre.why.wonderTaken": "The people already has its wonder: in {village}.",
    "equilibre.why.luxury": "A gift from a friendly people is missing: {item}.",
    "equilibre.why.allianceRank": "You must be at least Friend of this village and of {village}.",
    "equilibre.why.noCrisis": "The village is going through no crisis.",
    "equilibre.why.food": "You need {count} food items.",
    "equilibre.why.cure": "You need {count} potions.",
    "equilibre.rumour.famine": "They say famine strikes {village}.",
    "equilibre.rumour.epidemic": "They say a fever spreads in {village}.",
    "equilibre.rumour.succession": "They say the chief's succession divides {village}.",
    "equilibre.rumour.schism": "They say a family left {village} for a hamlet.",
    "equilibre.rumour.decline": "They say {village} has lost its splendour: houses stand empty there.",
    "equilibre.rumour.wonder": "They say {village} raised a wonder.",
    "equilibre.rumour.rising": "They say {village} prospers these days.",
    "equilibre.rumour.falling": "They say {village} is going through hard times.",
    "equilibre.rumour.woods": "They say the woods recede around {village}.",
    "equilibre.page.tab": "Future",
    "equilibre.page.title": "{village}: future",
    "equilibre.page.prosperity": "Prosperity",
    "equilibre.page.value": "{value} / 100 {trend}",
    "equilibre.page.trend.up": "(rising)",
    "equilibre.page.trend.down": "(falling)",
    "equilibre.page.trend.flat": "(steady)",
    "equilibre.page.growth.full": "Growth on its own: full. Daily balance {balance}.",
    "equilibre.page.growth.half": "Growth on its own: half. Daily balance {balance}.",
    "equilibre.page.growth.stopped": "Growth on its own: stopped. Daily balance {balance}.",
    "equilibre.page.ceiling": "Natural ceiling: {tier}. Higher, the site cannot feed the village without an ambitious choice.",
    "equilibre.page.ceiling.max": "Natural ceiling: {tier}. The site can feed the highest tier.",
    "equilibre.page.ceiling.over": "Above its natural ceiling ({tier}): prosperity will fall without help.",
    "equilibre.page.crisis.famine": "Famine underway. {food} food items end it.",
    "equilibre.page.crisis.epidemic": "Epidemic underway: workshop know-how halved. {cure} potions cure it.",
    "equilibre.page.crisis.succession": "Disputed succession: the council decides nothing. A Friend can settle it.",
    "equilibre.page.low": "Prosperity too low: the village will lose a tier in {days} days unless it recovers.",
    "equilibre.page.calm": "No crisis underway.",
    "equilibre.page.button.relief.famine": "Give {food} food",
    "equilibre.page.button.relief.epidemic": "Give {cure} potions",
    "equilibre.page.button.relief.succession": "Back the heir",
    "equilibre.page.site": "Site: {value} / {origin}",
    "equilibre.page.part.water": "Water: {value} / {max}",
    "equilibre.page.part.relief": "Terrain: {value} / {max}",
    "equilibre.page.part.resources": "Resources: {value} / {max}",
    "equilibre.page.part.crossroads": "Crossroads: {value} / {max}",
    "equilibre.page.part.name.water": "water",
    "equilibre.page.part.name.relief": "terrain",
    "equilibre.page.part.name.resources": "resources",
    "equilibre.page.part.name.crossroads": "crossroads",
    "equilibre.page.unmeasured": "Site not surveyed yet: average values meanwhile.",
    "equilibre.page.projects": "Exceptional projects: {list} (+{value}).",
    "equilibre.page.and": "{a}, {b}",
    "equilibre.page.share": "Share of resources: {value} %",
    "equilibre.page.wear": "Resources wear out: {felled} trees felled around the village.",
    "equilibre.page.regrow": "Resources grow back: {planted} saplings planted.",
    "equilibre.page.intact": "Resources are intact.",
    "equilibre.page.ambition": "Ambition: {value}",
    "equilibre.page.ambition.hint": "Your help fills it. It also pays for a tier above the ceiling ({tier}, if you helped the village in the last ten days), a conquest ({conquest}) and a rare specialty ({rare}).",
    "equilibre.page.done": "Done.",
    "equilibre.page.project.cost": "{cost} Ambition, 1 exceptional item, {count} {material}: +{value} to the site ({part}).",
    "equilibre.page.button.build": "Start",
    "equilibre.page.wonder.taken": "Already raised by {village}.",
    "equilibre.page.wonder.cost": "Village at tier {tier}, {cost} Ambition, {count} exceptional items. One per people per world.",
    "equilibre.page.wonder.costLux": "Village at tier {tier}, {cost} Ambition, {count} exceptional items and a gift from each friendly people: {list}.",
    "equilibre.page.alliance": "Alliance with {village}",
    "equilibre.page.alliance.cost": "{cost} Ambition, Friend of both villages. Today: {relation}.",
    "equilibre.page.button.ally": "Seal",
    "equilibre.page.neighbours": "Neighbours (within {range} blocks)",
    "equilibre.page.neighbours.none": "No village draws on the same resources.",
    "equilibre.page.neighbour": "{village} ({people}, {tier}) {distance} blocks {dir} {trend}",
    "equilibre.page.done.toast": "Done.",
    "equilibre.page.rule": "Each site feeds a tier: water, terrain, resources and roads set it, neighbours share it. Without you, the village stays there; with you, it can aim higher.",
    "equilibre.command.desc": "Prosperity, ceiling and Ambition of the nearest village",
    "equilibre.command.line": "{village}: prosperity {prosperity}, ceiling {ceiling}, Potential {potential}, share {share} %, Ambition {ambition}, balance {balance}.",
    "equilibre.command.measured": "Site measured again: water {water}, terrain {relief}, resources {resources}, crossroads {crossroads}.",
    "equilibre.command.unloaded": "Terrain not loaded enough to measure the site.",
    "equilibre.command.set": "Value changed.",
    "equilibre.command.action": "mesurer, prosperite, ambition, potentiel, abattre or crise",
    "equilibre.command.value": "number, or disette / epidemie / succession",
    "chantier.blocker.CEILING": "The site cannot feed the next tier (natural ceiling): it would take an ambitious choice from a player.",
    "chantier.blocker.PARALYSED": "Disputed succession: the council starts no building work.",
    "board.chantier.deserted": "Deserted: {building} (rebuilt at the next building work)",
    "conquest.owner.contest": "{hamlet} turns to {village}, the stronger (before: {from}).",
    "conquest.rumour.contest": "They say {hamlet} turned to {village}, stronger than its former master.",
}
EN.update({f"equilibre.wonder.{p}": n[0].upper() + n[1:] for p, n in WONDERS_EN.items()})


def write_langs():
    assert FR.keys() == EN.keys(), sorted(set(FR) ^ set(EN))
    for locale, table in (("fr-FR", FR), ("en-US", EN)):
        path = RES / f"Server/Languages/{locale}/nakasar_peuples.lang"
        text = path.read_text(encoding="utf-8")
        block = "\n".join([LANG_BEGIN] + [f"{k} = {v}" for k, v in table.items()] + [LANG_END]) + "\n"
        if LANG_BEGIN in text:
            before, rest = text.split(LANG_BEGIN, 1)
            after = rest.split(LANG_END, 1)[1].lstrip("\n")
            outside = before + after
            text = before + block + after
        else:
            outside = text
            text = text.rstrip("\n") + "\n" + block
        existing = {line.split("=", 1)[0].strip() for line in outside.splitlines() if "=" in line and not line.startswith("#")}
        dup = sorted(k for k in table if k in existing)
        if dup:
            raise SystemExit(f"clés déjà présentes dans {locale} (hors bloc de l'équilibre) : {dup[:10]}")
        path.write_text(text, encoding="utf-8")
        print(f"{path.relative_to(ROOT)} : {len(table)} clés de l'équilibre")


def main():
    for theme_id in THEMES:
        name = f"FuturePage_{theme_id}.ui" if theme_id else "FuturePage.ui"
        (OUT / name).write_text(future_page(theme_id), encoding="utf-8")
        print("écrit", name)
    write_langs()


if __name__ == "__main__":
    main()
