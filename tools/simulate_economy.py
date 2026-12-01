#!/usr/bin/env python3
"""Simulation hors ligne de l'économie des villages sans joueur (Kevin, 1er décembre 2026).

Question : chaque peuple atteint-il seul le palier 3 (bourg), sans joueur, avec les luxes qu'il produit et ceux qu'il
importe ? Les raids l'en empêchent-ils ?

Le script lit les vraies données du mod (plans de villages, bâtiments de métier, boutiques, constantes Java) et joue
des mondes au hasard, jour de jeu après jour de jeu, avec les règles du conseil autonome (world/Autonomy), des routes
commerciales (world/TradeRoutes, TradeCaravans, TradeAccess, TradeCatalogue) et des raids sans témoin (raid/Raids).
Les règles sont simplifiées là où le détail ne change pas la question (matériaux de construction : la récolte remplit le
chantier dans le temps visé par palier, comme le règle Autonomy ; les embuscades et la boîte du village sont ignorées).

    python3 tools/simulate_economy.py                 # règles actuelles et proposées, deux géographies, 40 mondes
    python3 tools/simulate_economy.py --mondes 100 --jours 150 --regles actuelles --geo isolee --detail

Géographies :
  * proche   : les zones des peuples se touchent ; chaque village a des voisins d'autres peuples à moins de 2400 blocs ;
  * isolee   : chaque peuple vit dans sa zone, à 3000-9000 blocs des autres (cas probable : continents, îles
               volcaniques) ; seuls ses villages et ses lieux-dits sont à portée de caravane.
"""
from __future__ import annotations

import argparse
import glob
import json
import math
import os
import random
import re
import statistics
import sys
from dataclasses import dataclass, field

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, "src", "main", "resources", "Server")
JAVA = os.path.join(ROOT, "src", "main", "java", "dev", "nakasar", "hytale", "peuples")

PEOPLES = ["Kweebec", "Trork", "Feran", "Renonce", "Slothian"]
VILLAGES = {"Kweebec": 3, "Feran": 3, "Trork": 2, "Renonce": 2, "Slothian": 2}   # People.naturalVillages
RIVALS = {("Kweebec", "Trork"), ("Trork", "Kweebec")}                           # People.rival, relation -60
TERROIR = {"Kweebec": "Plant_Fruit_Azure", "Trork": "Ingredient_Leather_Heavy", "Feran": "Ingredient_Spices",
           "Renonce": "Food_Cheese", "Slothian": "Ingredient_Crystal_Purple"}
LUXURIES = list(TERROIR.values()) + ["Ingredient_Bar_Gold", "Ingredient_Bolt_Silk", "Food_Fish_Raw_Rare", "Food_Pie_Apple"]
SHORT = {"Plant_Fruit_Azure": "azur", "Ingredient_Leather_Heavy": "cuir", "Ingredient_Spices": "épices",
         "Food_Cheese": "fromage", "Ingredient_Crystal_Purple": "cristaux", "Ingredient_Bar_Gold": "or",
         "Ingredient_Bolt_Silk": "soie", "Food_Fish_Raw_Rare": "poisson", "Food_Pie_Apple": "pâtisseries"}
LINK = 2400            # Links.MAX_LENGTH
FAR_PARTNERS = 12      # world/TradeRoutes.FAR_PARTNERS : partenaires au long cours examinés
WALK_PER_DAY = 3000    # Walk.SPEED 3 blocs/s, marche de jour seulement (halte de nuit)


# ---------------------------------------------------------------------------------------------------------------- Java

def java_const(path, name, default=None):
    """Valeur d'une constante Java (entier, flottant ou tableau) lue dans la source, pour rester à jour."""
    src = open(os.path.join(JAVA, path), encoding="utf-8").read()
    m = re.search(r"\b%s\s*=\s*(\{[^}]*\}|[-\d.]+)" % re.escape(name), src)
    if not m:
        if default is None:
            raise SystemExit(f"constante {name} introuvable dans {path}")
        return default
    v = m.group(1)
    if v.startswith("{"):
        return [float(x) if "." in x else int(x) for x in re.findall(r"-?[\d.]+", v)]
    return float(v) if "." in v else int(v)


C = dict(
    thresholds=java_const("village/Tiers.java", "THRESHOLDS"),
    days=java_const("world/Autonomy.java", "DAYS"),
    knowledge=java_const("world/Autonomy.java", "KNOWLEDGE_PER_DAY"),
    master=java_const("world/Autonomy.java", "MASTER_DAYS"),
    player_days=java_const("world/Autonomy.java", "PLAYER_DAYS"),
    plot_every=java_const("world/Autonomy.java", "PLOT_EVERY"),
    annex_max=java_const("world/Autonomy.java", "ANNEX_MAX"),
    annex_tier=java_const("world/Autonomy.java", "ANNEX_TIER"),
    routes_per_village=java_const("world/Autonomy.java", "ROUTES_PER_VILLAGE"),
    tier2=java_const("world/TradeAccess.java", "TIER2"),
    tier3=java_const("world/TradeAccess.java", "TIER3"),
    delivery=java_const("world/TradeAccess.java", "DELIVERY_DAYS"),
    terroir_export=java_const("world/TradeAccess.java", "TERROIR_EXPORT"),
    chance=java_const("raid/Raids.java", "CHANCE"),
    min_gap=java_const("raid/Raids.java", "MIN_GAP"),
    by_gap=java_const("raid/Raids.java", "ALONE_BY_GAP"),
    per_guard=java_const("raid/Raids.java", "ALONE_PER_GUARD"),
    per_health=java_const("raid/Raids.java", "ALONE_PER_HEALTH"),
    defenders=java_const("raid/Raids.java", "DEFENDERS"),
    essor_win=java_const("raid/Raids.java", "ESSOR_WIN"),
)


# ------------------------------------------------------------------------------------------------------------- Données

def load(path):
    with open(path, encoding="utf-8") as f:
        return json.load(f)


WORKSHOPS = {os.path.basename(p)[:-5]: load(p) for p in glob.glob(os.path.join(RES, "Nakasar", "Workshops", "*.json"))}
LAYOUTS = {os.path.basename(p)[:-5]: load(p) for p in glob.glob(os.path.join(RES, "Nakasar", "VillageLayouts", "*.json"))}
SHOPS = {os.path.basename(p)[:-5]: load(p) for p in glob.glob(os.path.join(RES, "BarterShops", "**", "*.json"), recursive=True)}


def shop_outputs(shop_id):
    out = []

    def walk(x):
        if isinstance(x, dict):
            o = x.get("Output")
            if isinstance(o, dict) and o.get("ItemId"):
                out.append(o["ItemId"])
            for v in x.values():
                walk(v)
        elif isinstance(x, list):
            for v in x:
                walk(v)

    walk(SHOPS.get(shop_id or "", {}))
    return out


@dataclass
class Spec:
    id: str
    luxuries: dict            # niveau (2, 3) -> luxes vendus
    goods: dict               # niveau -> tout ce que vend la boutique
    guards: int = 0
    health: float = 1.0
    requires: list = field(default_factory=list)


@dataclass
class Building:
    """Bâtiment de métier : du plan (palier), projet de terrain, ou avant-poste."""
    id: str
    kind: str                 # layout, plot, annex
    tier: int
    category: str
    specs: list
    requires: list
    requires_lux: int
    requires_routes: int
    inputs: list
    craft: dict | None
    terroir: dict | None
    family: str = ""


def spec_of(s):
    lux, goods = {}, {}
    for i, sid in enumerate(s.get("Shops", [])):
        o = shop_outputs(sid)
        goods[i + 2] = set(o)
        lux[i + 2] = {x for x in o if x in LUXURIES}
    r = s.get("Raid") or {}
    return Spec(s["Id"], lux, goods, int(r.get("Guards", 0)) + int(r.get("Posted", 0)), float(r.get("Health", 1.0)),
                list(s.get("Requires", [])))


def building_of(wid, w, kind, tier):
    return Building(wid, kind, tier, w.get("Category", ""), [spec_of(s) for s in w.get("Specialties", [])],
                    list(w.get("Requires", [])), int(w.get("RequiresLuxuries", 0)), int(w.get("RequiresRoutes", 0)),
                    [m["ItemId"] for m in w.get("Inputs", [])], w.get("Craft"), w.get("Terroir"),
                    (w.get("Annex") or {}).get("Family", ""))


def people_data(people):
    layout = next(d for d in LAYOUTS.values() if d["People"] == people)
    layout_b, plots_b, annex_b = [], {}, []
    for b in layout["Buildings"]:
        wid = f"{people}_{b['Id']}"
        w = WORKSHOPS.get(wid)
        if not w:
            continue
        if b["Id"].startswith("E1_"):
            pid = b["Id"][3:]
            plots_b[pid] = building_of(pid, w, "plot", 2)
        elif re.match(r"E\d_", b["Id"]):
            continue
        else:
            layout_b.append(building_of(b["Id"], w, "layout", b["Tier"]))
    for wid, w in WORKSHOPS.items():
        if wid.startswith(people + "_AP_") and "Annex" in w and not re.search(r"_\d+$", wid):
            annex_b.append(building_of(wid[len(people) + 4:], w, "annex", int(w["Annex"].get("Tier", 2))))
    plots = sorted((p["Id"], p["Tier"]) for p in layout["Plots"])
    comptoir = WORKSHOPS.get(f"{people}_LD_Comptoir")
    hamlet_lux = {x for x in shop_outputs(comptoir.get("Shop")) if x in LUXURIES} if comptoir else set()
    return dict(layout=layout_b, plots=plots_b, plot_tiers=plots, annexes=annex_b, hamlet_lux=hamlet_lux)


DATA = {p: people_data(p) for p in PEOPLES}


# ------------------------------------------------------------------------------------------------------------- Règles

@dataclass
class Rules:
    name: str
    terroir_building: bool = False   # le luxe du terroir sort d'un bâtiment debout (proposition 1)
    far_routes: bool = False         # routes au long cours vers un autre peuple hors de portée (proposition 2)
    crafts: bool = False             # ateliers qui transforment un luxe importé (proposition 4)
    artisan_requires: bool = True    # exigences métal/cuir des ateliers (PR #1)
    defense: bool = False            # le conseil bâtit la défense quand le village est souvent attaqué (proposition 3)
    keep_knowledge: bool = False     # un raid perdu fait perdre un niveau sans vider le savoir-faire (proposition 3)
    chance: list | None = None       # chance de raid par palier (None : celle du code)
    min_gap: int | None = None       # nuits au moins entre deux raids (None : celle du code)


# Règles d'avant l'équilibrage (décembre 2026) : le code porte désormais les valeurs proposées.
CURRENT = Rules("actuelles", chance=[0.10, 0.20, 0.30, 0.40], min_gap=2)
PROPOSED = Rules("proposées", terroir_building=True, far_routes=True, crafts=True, artisan_requires=False,
                 defense=True, keep_knowledge=True)


# ------------------------------------------------------------------------------------------------------------- Monde

@dataclass
class WS:
    b: Building
    level: int = 1
    knowledge: int = 0
    master_wait: int = -1
    spec: Spec | None = None
    built_day: int = 0


@dataclass(eq=False)
class Village:
    id: str
    people: str
    x: float
    z: float
    hamlet: bool = False
    tier: int = 0
    essor: int = 0
    tier_day: dict = field(default_factory=lambda: {0: 0})
    mat_ready: int = 0
    chantier_end: int = -1
    workshops: dict = field(default_factory=dict)
    plot_opened: dict = field(default_factory=dict)
    last_plot: int = -99
    annexes: list = field(default_factory=list)
    burnt: dict = field(default_factory=dict)        # bâtiment -> jour de réparation
    access: dict = field(default_factory=dict)       # luxe -> dernier jour
    raid_night: int = -1
    raid_last: int = -99
    raids: list = field(default_factory=list)        # (jour, gagné)
    lux_blocked: int = 0
    levels_lost: int = 0
    burns: int = 0
    hamlet_lux: set = field(default_factory=set)


@dataclass(eq=False)
class Route:
    a: Village
    b: Village
    far: bool
    days: int
    next: int
    cases_a: list = field(default_factory=list)
    cases_b: list = field(default_factory=list)
    imports: dict = field(default_factory=dict)      # village id -> luxes reçus par cette route


def dist(a, b):
    return math.hypot(a.x - b.x, a.z - b.z)


def make_world(geo, rnd):
    villages = []
    if geo == "proche":
        centres = {p: (math.cos(i * 2 * math.pi / 5) * 900, math.sin(i * 2 * math.pi / 5) * 900) for i, p in enumerate(PEOPLES)}
        centres["Trork"] = (centres["Kweebec"][0] + 400, centres["Kweebec"][1] + 300)
    else:
        centres = {"Kweebec": (0, 0), "Trork": (1300, 500), "Feran": (0, rnd.uniform(3200, 6000)),
                   "Renonce": (0, -rnd.uniform(3200, 6000)), "Slothian": (rnd.uniform(5000, 9000), rnd.uniform(-3000, 3000))}
    for p in PEOPLES:
        cx, cz = centres[p]
        placed = []
        for i in range(VILLAGES[p]):
            for _ in range(200):
                if not placed:
                    x, z = cx + rnd.uniform(-150, 150), cz + rnd.uniform(-150, 150)
                else:
                    o = rnd.choice(placed)
                    a, r = rnd.uniform(0, 2 * math.pi), rnd.uniform(600, 1200)
                    x, z = o.x + math.cos(a) * r, o.z + math.sin(a) * r
                v = Village(f"{p}{i + 1}", p, x, z)
                if all(dist(v, q) >= 600 for q in placed) and all(dist(v, q) >= 300 for q in villages):
                    placed.append(v)
                    villages.append(v)
                    break
    hamlets = []
    for v in list(villages):
        # Lieux-dits : un ou deux par village, un comptoir sur ~4/31 tirages (tools/hamlets.py WEIGHTS).
        for k in range(rnd.choice([1, 2])):
            if rnd.random() < 4 / 31:
                a = rnd.uniform(0, 2 * math.pi)
                h = Village(f"LD-{v.id}-{k}", v.people, v.x + math.cos(a) * 500, v.z + math.sin(a) * 500, hamlet=True, tier=3)
                h.hamlet_lux = set(DATA[v.people]["hamlet_lux"])
                hamlets.append(h)
    return villages, hamlets


# -------------------------------------------------------------------------------------------------------- Simulation

class Sim:
    def __init__(self, rules, geo, seed, days):
        self.rules, self.geo, self.days = rules, geo, days
        self.rnd = random.Random(seed)
        self.villages, self.hamlets = make_world(geo, self.rnd)
        self.routes: list[Route] = []
        self.log = []

    # ---- état ----

    def standing(self, v, bid):
        return v.burnt.get(bid, -1) < self.day

    def lux_count(self, v):
        n = {l for l, until in v.access.items() if until >= self.day}
        if v.tier >= 2:
            n.add(TERROIR[v.people])
        return len(n)

    def need_at(self, tier):
        return C["tier3"] if tier >= 3 else C["tier2"] if tier >= 2 else 0

    def terroir_up(self, v):
        for ws in v.workshops.values():
            if ws.b.terroir and self.standing(v, ws.b.id):
                return True
        return False

    def has(self, v, item):
        return v.access.get(item, -1) >= self.day

    def produces(self, v):
        """Ce que le village produit lui-même (pour les exigences des ateliers) : boutiques de ses spécialités au niveau II+."""
        out = set()
        for ws in v.workshops.values():
            if ws.level >= 2 and ws.spec and self.standing(v, ws.b.id):
                out |= ws.spec.goods.get(ws.level, set())
        for a in v.annexes:
            for s in a.specs:
                out |= s.goods.get(2, set())
        return out

    def catalogue(self, v, except_route=None):
        """Luxes que le village exporte (TradeCatalogue, limité aux luxes : seuls eux font monter de palier)."""
        if v.hamlet:
            return set(v.hamlet_lux)
        out = set()
        if v.tier >= C["terroir_export"] and (not self.rules.terroir_building or self.terroir_up(v)):
            out.add(TERROIR[v.people])
        for ws in v.workshops.values():
            if ws.level >= 2 and ws.spec and self.standing(v, ws.b.id):
                out |= ws.spec.luxuries.get(ws.level, set())
            if self.rules.crafts and ws.b.craft and self.standing(v, ws.b.id):
                inp = [m["ItemId"] for m in ws.b.craft["Inputs"]]
                if all(self.has(v, i) for i in inp):
                    out.add(ws.b.craft["Output"]["ItemId"])
        for a in v.annexes:
            for s in a.specs[:1]:
                out |= s.luxuries.get(2, set())
        for r in self.routes:
            if r is not except_route and (r.a is v or r.b is v):
                out |= r.imports.get(v.id, set())
        return out

    def needs(self, v):
        """Luxe qui manque au chantier du palier suivant (TradeNeeds, raison LUXURY)."""
        if v.hamlet or v.tier >= 3:
            return set()
        if self.lux_count(v) >= self.need_at(v.tier + 1):
            return set()
        own = TERROIR[v.people]
        return {l for l in LUXURIES if l != own and not self.has(v, l)}

    # ---- un jour ----

    def run(self):
        for self.day in range(self.days):
            for v in self.villages:
                self.morning(v)
            self.trade()
            for v in self.villages:
                self.raid(v)
        return self

    def morning(self, v):
        d = self.day
        # Chantier fini : nouveau palier, jauge vidée, raid de palier la nuit suivante.
        if v.chantier_end == d:
            v.tier += 1
            v.tier_day[v.tier] = d
            v.essor = 0
            v.chantier_end = -1
            v.mat_ready = d + (C["days"][min(v.tier, 2)] if v.tier < 3 else 0)
            if v.raid_night < d and v.people != "Trork":
                v.raid_night = d
        if v.tier < 3:
            thr = C["thresholds"][v.tier]
            v.essor = min(thr, v.essor + math.ceil(thr / C["days"][v.tier]))
            if v.chantier_end < 0 and v.essor >= thr and d >= v.mat_ready:
                if self.lux_count(v) >= self.need_at(v.tier + 1):
                    v.chantier_end = d + 1
                else:
                    v.lux_blocked += 1
        # Bâtiments du plan ouverts au palier.
        for b in DATA[v.people]["layout"]:
            if b.tier <= v.tier and b.id not in v.workshops:
                v.workshops[b.id] = WS(b, built_day=d)
        self.council(v)

    def requires_ok(self, v, b):
        if b.requires_lux and self.lux_count(v) < b.requires_lux:
            return False
        if b.requires_routes and sum(1 for r in self.routes if v in (r.a, r.b)) < b.requires_routes:
            return False
        items = list(b.requires)
        if b.category == "Artisanat" and not self.rules.artisan_requires:
            items = [i for i in items if i in LUXURIES]
        if not items:
            return True
        made = self.produces(v)
        return any(self.has(v, i) or i in made for i in items) if b.category == "Artisanat" else \
            all(self.has(v, i) or i in made for i in items)

    def threatened(self, v):
        recent = [(dd, won) for dd, won in v.raids if self.day - dd <= 10]
        return sum(1 for _, won in recent if not won) >= 1 or len(recent) >= 2

    def wanted(self, v):
        w = set(self.needs(v))
        for o in self.partners(v):
            w |= self.needs(o)
        return w

    def council(self, v):
        d = self.day
        defend = self.rules.defense and self.threatened(v)
        for ws in v.workshops.values():
            if not self.standing(v, ws.b.id):
                continue
            cap = min(3, v.tier)
            if ws.level >= cap:
                continue
            thr = 200 if ws.level == 1 else 400
            running = not ws.b.inputs or self.rules.crafts or True  # entrées de base : récoltées (matériaux du peuple)
            if running and ws.knowledge < thr:
                ws.knowledge = min(thr, ws.knowledge + C["knowledge"])
            if ws.knowledge >= thr:
                if ws.master_wait < 0:
                    ws.master_wait = d + C["master"]
                if d >= ws.master_wait:
                    ws.level += 1
                    ws.knowledge = 0
                    ws.master_wait = -1
            if ws.level >= 2 and ws.spec is None and ws.b.specs:
                valid = [s for s in ws.b.specs if not s.requires or any(self.has(v, i) or i in self.produces(v) for i in s.requires)]
                if valid:
                    ws.spec = self.choose_spec(v, ws, valid, defend)
        # Terrains : ouverts au palier, un projet tous les PLOT_EVERY jours après PLAYER_DAYS jours.
        for pid, ptier in DATA[v.people]["plot_tiers"]:
            if v.tier < ptier or pid in v.plot_opened and v.plot_opened[pid] is None:
                continue
            opened = v.plot_opened.setdefault(pid, d)
            if opened is None or d - opened < C["player_days"] or d - v.last_plot < C["plot_every"]:
                continue
            taken = {ws.b.id for ws in v.workshops.values() if ws.b.kind == "plot"}
            valid = [b for b in DATA[v.people]["plots"].values() if b.id not in taken and self.requires_ok(v, b)]
            if not valid:
                continue
            chosen = self.choose_plot(v, valid, defend)
            v.workshops["E:" + chosen.id] = WS(chosen, built_day=d + 1)
            v.plot_opened[pid] = None
            v.last_plot = d
            break
        # Avant-postes : au bourg (ou plus tôt pour une tour si le village est menacé), deux au plus.
        if len(v.annexes) < C["annex_max"]:
            if v.tier >= C["annex_tier"] and (d - getattr(v, "annex_day", -99)) >= 4:
                types = [a for a in DATA[v.people]["annexes"] if a.id not in {x.id for x in v.annexes} and a.tier <= v.tier]
                pick = None
                if pick is None:
                    w = self.wanted(v)
                    pick = next((a for a in types if a.family == "Production" and any(s.luxuries.get(2, set()) & w for s in a.specs)), None)
                if pick is None:
                    prod = [a for a in types if a.family == "Production"]
                    pick = prod[hash(v.id) % len(prod)] if prod else None
                if pick:
                    v.annexes.append(pick)
                    v.annex_day = d

    def choose_spec(self, v, ws, valid, defend):
        if defend:
            best = max(valid, key=lambda s: s.guards + (s.health - 1) * 4)
            if best.guards or best.health > 1:
                return best
        w = self.wanted(v)
        for s in valid:
            if s.luxuries.get(2, set()) & w or s.luxuries.get(3, set()) & w:
                return s
        return valid[hash(v.id + ws.b.id) % len(valid)]

    def choose_plot(self, v, valid, defend):
        if defend:
            mil = [b for b in valid if b.category == "Defense"]
            if mil:
                return mil[0]
        if self.rules.crafts:
            for b in valid:
                if b.craft and all(self.has(v, m["ItemId"]) for m in b.craft["Inputs"]):
                    return b
        w = self.wanted(v)
        for b in valid:
            if any(s.luxuries.get(2, set()) & w for s in b.specs):
                return b
        return valid[hash(v.id + str(self.day)) % len(valid)]

    # ---- routes ----

    def partners(self, v):
        """Partenaires possibles (TradeRoutes.candidates) : liaisons à 2400 blocs hors rivaux, lieux-dits à portée."""
        out = [o for o in self.villages + self.hamlets
               if o is not v and dist(v, o) <= LINK and (v.people, o.people) not in RIVALS]
        if self.rules.far_routes and not v.hamlet:
            own = TERROIR[v.people]
            foreign = [o for o in out if not o.hamlet and o.people != v.people and self.used(o) < self.slots(o)
                       and any(l != own and not self.has(v, l) for l in self.catalogue(o))]
            if not foreign:
                far = [o for o in self.villages if o.people != v.people and (v.people, o.people) not in RIVALS]
                out += sorted(far, key=lambda o: dist(v, o))[:FAR_PARTNERS]
        return out

    def slots(self, v):
        if v.hamlet:
            return 2
        hall = sum(1 for ws in v.workshops.values() if ws.b.id == "Halle" and ws.level >= 1)
        return min(3, v.tier) + hall

    def used(self, v):
        return sum(1 for r in self.routes if v in (r.a, r.b))

    def auto_of(self, v):
        return 0 if v.hamlet else self.used(v)

    def pick(self, sender, receiver, route=None):
        own = TERROIR[receiver.people]
        cat = [l for l in self.catalogue(sender, route) if l != own]
        lacking = [l for l in cat if not self.has(receiver, l)]
        return lacking + [l for l in cat if l not in lacking]

    def cases(self, x, y, route=None):
        fx, fy = self.pick(x, y, route), self.pick(y, x, route)
        if fx and fy:
            return [fx[0]], [fy[0]]
        return [], []

    def trade(self):
        d = self.day
        for r in list(self.routes):
            # Les luxes s'échangent par paires (TradeRoutes.autoCases) ; sans paire de luxes, la route garde ses cases de
            # marchandises communes ou fines (non simulées) : elle reste ouverte.
            r.cases_a, r.cases_b = self.cases(r.a, r.b, r)
            if d >= r.next:
                for item in r.cases_a:
                    self.deliver(r, r.b, item, d + r.days)
                for item in r.cases_b:
                    self.deliver(r, r.a, item, d + r.days)
                r.next = d + 3
        vs = self.villages[:]
        self.rnd.shuffle(vs)
        for v in vs:
            need = self.needs(v)
            if need and self.rules.far_routes and (self.used(v) >= self.slots(v) or self.auto_of(v) >= C["routes_per_village"]):
                self.drop_redundant(v)
            if self.used(v) >= self.slots(v) or self.auto_of(v) >= C["routes_per_village"]:
                continue
            if not need and self.rnd.randrange(10):
                continue
            best, best_n = None, 0
            for o in self.partners(v):
                if any({id(v), id(o)} == {id(r.a), id(r.b)} for r in self.routes):
                    continue
                # Plafond de routes autonomes du partenaire : levé pour un village à qui il manque un luxe (proposition 2) ;
                # ses places de routes (palier) restent la limite.
                first = self.rules.far_routes and bool(need)
                if self.used(o) >= self.slots(o) or (not o.hamlet and not first and self.auto_of(o) >= C["routes_per_village"]):
                    continue
                ca, cb = self.cases(v, o)
                n = len(ca) + len(cb)
                lacking = 1 if ca and cb and not self.has(v, cb[0]) else 0
                if n and (n + lacking, -dist(v, o)) > (best_n, -1e9 if best is None else -dist(v, best)):
                    best, best_n = o, n + lacking
            if best is not None and need and self.rules.far_routes and best_n < 3:
                best = None   # rien de ce qui lui manque : la place reste libre pour une route utile (proposition 2)
            if best is not None:
                far = dist(v, best) > LINK
                travel = max(1, math.ceil(dist(v, best) / WALK_PER_DAY))
                self.routes.append(Route(v, best, far, travel, d + 1))

    def drop_redundant(self, v):
        """Route qui n'apporte au village qu'un luxe qu'une autre de ses routes apporte déjà : le conseil la ferme."""
        mine = [r for r in self.routes if v in (r.a, r.b)]
        for r in mine:
            got = set(r.cases_b if r.a is v else r.cases_a)
            others = set()
            for o in mine:
                if o is not r:
                    others |= set(o.cases_b if o.a is v else o.cases_a)
            if got <= others:
                self.routes.remove(r)
                return

    def deliver(self, r, to, item, day):
        if to.hamlet:
            return
        to.access[item] = max(to.access.get(item, -1), day + C["delivery"])
        r.imports.setdefault(to.id, set()).add(item)

    # ---- raids ----

    def guards(self, v):
        """Gardes en plus du palier et robustesse (Workshops.raidBonus : spécialités de garde, Caserne 1 + niveau)."""
        extra, health = 0, 1.0
        for ws in v.workshops.values():
            if not self.standing(v, ws.b.id):
                continue
            if ws.b.category == "Defense":
                extra += 1 + ws.level
            if ws.spec and ws.level >= 2 and (ws.spec.guards or ws.spec.health > 1):
                extra += ws.spec.guards + (1 if ws.level >= 3 else 0)
                health *= ws.spec.health
        return extra, health

    def attacker(self, v):
        if v.people == "Kweebec":
            camps = [o for o in self.villages if o.people == "Trork" and dist(v, o) <= LINK]
            if camps:
                t = min(camps, key=lambda o: dist(v, o)).tier
                return t
        return v.tier

    def raid(self, v):
        if v.people == "Trork":
            return
        d = self.day
        gap_min = self.rules.min_gap if self.rules.min_gap is not None else C["min_gap"]
        chances = self.rules.chance or C["chance"]
        if v.raid_night < d and d - v.raid_last >= gap_min:
            if self.rnd.random() < chances[min(3, v.tier)]:
                v.raid_night = d
        if v.raid_night != d:
            return
        v.raid_last = d
        extra, health = self.guards(v)
        gap = max(-2, min(2, v.tier - self.attacker(v)))
        chance = C["by_gap"][2 - gap] + extra * C["per_guard"] + max(0.0, health - 1) * C["per_health"]
        chance = max(0.1, min(0.95, chance))
        won = self.rnd.random() < chance
        v.raids.append((d, won))
        if won:
            if v.tier < 3:
                v.essor = min(C["thresholds"][v.tier], v.essor + C["essor_win"])
            return
        # Perte : un grand bâtiment du plus haut palier ; à niveaux, il perd un niveau, sinon il brûle (réparé seul).
        top = max((ws.b.tier for ws in v.workshops.values() if self.standing(v, ws.b.id)), default=None)
        if top is None:
            return
        cands = [ws for ws in v.workshops.values() if ws.b.tier == top and self.standing(v, ws.b.id)]
        ws = self.rnd.choice(cands)
        if ws.level >= 2:
            v.levels_lost += 1
            ws.level -= 1
            ws.master_wait = -1
            ws.knowledge = (200 if ws.level == 1 else 400) if self.rules.keep_knowledge else 0
        else:
            v.burns += 1
            v.burnt[ws.b.id] = d + 2


# ---------------------------------------------------------------------------------------------------------- Rapport

def run_many(rules, geo, worlds, days):
    sims = [Sim(rules, geo, seed, days).run() for seed in range(worlds)]
    out = {}
    for p in PEOPLES:
        vs = [v for s in sims for v in s.villages if v.people == p]
        row = dict(n=len(vs))
        for t in (1, 2, 3):
            reached = [v.tier_day[t] for v in vs if t in v.tier_day]
            row[f"t{t}"] = len(reached) / len(vs)
            row[f"d{t}"] = statistics.median(reached) if reached else None
        raids = [len(v.raids) for v in vs]
        lost = [sum(1 for _, w in v.raids if not w) for v in vs]
        row["raids"] = statistics.mean(raids)
        row["lost"] = statistics.mean(lost)
        row["blocked"] = statistics.mean(v.lux_blocked for v in vs)
        row["levels"] = statistics.mean(v.levels_lost for v in vs)
        row["lux"] = statistics.mean(len({l for l, u in v.access.items() if u >= days - 1}) + 1 for v in vs)
        row["burns"] = statistics.mean(v.burns for v in vs)
        # Niveau moyen des ateliers au dernier jour (ce que les raids font perdre).
        lv = [ws.level for v in vs for ws in v.workshops.values()]
        row["wlevel"] = statistics.mean(lv) if lv else 0
        out[p] = row
    return out, sims


def fmt(rows, title):
    print(f"\n### {title}\n")
    print("| Peuple | Palier 1 | Palier 2 | Palier 3 | Raids | Perdus | Brûlés | Niveaux perdus | Niveau moyen des ateliers | Luxes au dernier jour | Jours bloqués (luxes) |")
    print("|---|---|---|---|---|---|---|---|---|---|---|")
    for p, r in rows.items():
        def cell(t):
            pct = round(100 * r[f"t{t}"])
            return f"{pct} % (j {r[f'd{t}']:.0f})" if r[f"d{t}"] is not None else f"{pct} %"
        print(f"| {p} | {cell(1)} | {cell(2)} | {cell(3)} | {r['raids']:.1f} | {r['lost']:.1f} | {r['burns']:.1f} | {r['levels']:.1f} | {r['wlevel']:.2f} | {r['lux']:.1f} | {r['blocked']:.0f} |")


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--mondes", type=int, default=40)
    ap.add_argument("--jours", type=int, default=120)
    ap.add_argument("--regles", choices=["actuelles", "proposees", "toutes"], default="toutes")
    ap.add_argument("--geo", choices=["proche", "isolee", "toutes"], default="toutes")
    ap.add_argument("--detail", action="store_true", help="routes et luxes du premier monde")
    a = ap.parse_args()
    rules = {"actuelles": [CURRENT], "proposees": [PROPOSED], "toutes": [CURRENT, PROPOSED]}[a.regles]
    geos = ["proche", "isolee"] if a.geo == "toutes" else [a.geo]
    print(f"Simulation : {a.mondes} mondes de {a.jours} jours de jeu, villages sans joueur (part de villages qui atteignent"
          f" le palier, jour médian).")
    for g in geos:
        for r in rules:
            rows, sims = run_many(r, g, a.mondes, a.jours)
            fmt(rows, f"Géographie {g}, règles {r.name}")
            if a.detail:
                s = sims[0]
                for v in s.villages:
                    imp = sorted(SHORT[l] for l, u in v.access.items() if u >= s.day)
                    rts = [(r2.b if r2.a is v else r2.a).id + ("*" if r2.far else "") for r2 in s.routes if v in (r2.a, r2.b)]
                    print(f"  {v.id:10s} palier {v.tier} luxes {imp} routes {rts} raids {len(v.raids)}"
                          f" perdus {sum(1 for _, w in v.raids if not w)}")


if __name__ == "__main__":
    sys.exit(main())
