#!/usr/bin/env python3
"""Simulation de l'équilibre des villages (GDD « Plafonds, concurrence et rôle du joueur », 7 décembre 2026).

Modèle volontairement simple, calé sur tools/simulate_economy.py (PR #40) : même placement des villages (5 peuples,
12 villages), même rythme d'essor seul (20/55/100 jours par palier), mêmes raids (chance 8/15/20/25 %, ~84 % gagnés).
On y ajoute les règles proposées :
  * Potentiel du site (0-100) : eau, relief, ressources, carrefours, tiré à la fondation ;
  * Prospérité P (0-100) : bilan du jour = production − entretien du palier, + commerce, + lieux-dits tenus ;
  * Part des ressources : les villages proches se partagent les gisements (concurrence) ;
  * Crises : disette, épidémie, succession ratée, schisme ; déclin d'un palier après 10 jours sous 15 de P ;
  * Conseil prudent : sans joueur, il ne lance pas un chantier dont le bilan prévu au palier suivant est négatif ;
  * Ambition : un joueur engagé l'emplit ; elle paie les choix risqués (palier au-dessus du plafond, projet
    d'exception qui relève le Potentiel, merveille).

    python3 tools/simulate_equilibre.py                       # trois scénarios, 60 mondes, 365 jours
    python3 tools/simulate_equilibre.py --scenario sans --mondes 100 --jours 500

Les constantes du jeu (entretien, usure, épidémie...) sont relues dans equilibre/Prosperity.java quand il est là :
changer le Java, c'est changer la simulation.
"""
from __future__ import annotations

import argparse
import re
from pathlib import Path
import math
import random
import statistics
from dataclasses import dataclass, field

PEOPLES = ["Kweebec", "Trork", "Feran", "Renonce", "Slothian"]
VILLAGES = {"Kweebec": 3, "Feran": 3, "Trork": 2, "Renonce": 2, "Slothian": 2}
RIVALS = {("Kweebec", "Trork"), ("Trork", "Kweebec")}
THRESHOLDS = [100, 250, 500]
DAYS = [20, 55, 100]                       # Autonomy.DAYS
RAID_CHANCE = [0.08, 0.15, 0.20, 0.25]     # Raids.CHANCE
RAID_WIN = [0.92, 0.88, 0.84, 0.80]        # ordre de grandeur de simulate_economy (6 perdus sur 37)
MIN_GAP = 3

# ---- Règles proposées (toutes les constantes du GDD) ----
UPKEEP = [0.6, 0.9, 2.1, 3.7]              # entretien par jour et par palier (même unité que la production)
TIER_YIELD = 0.35                          # +35 % de production par palier (plus de métiers)
POT_BASE, POT_SPAN = 0.8, 1.2              # facteur du Potentiel : 0,8 (site pauvre) à 2,0 (site idéal)
SHARE_RANGE = 1200                         # gisements partagés avec les villages à moins de 1200 blocs
SHARE_WEIGHT = 0.25                        # poids d'un voisin du même palier à 0 bloc (décroît avec la distance)
ROUTE_GAIN, ROUTE_MAX = 0.25, 0.75         # commerce : par route active, plafonné
HAMLET_GAIN = 0.3                          # lieu-dit tenu
P_RELAX, P_SLOPE = 0.08, 40                # P tend vers 50 + 40 × bilan (8 % de l'écart par jour)
GROW_FULL, GROW_HALF = 50, 30              # essor plein au-dessus de 50, moitié entre 30 et 50, arrêté dessous
DECLINE_P, DECLINE_DAYS, DECLINE_RESET = 25, 10, 45
FAMINE_P, FAMINE_CHANCE, FAMINE_HIT = 35, 0.06, 8
EPIDEMIC_CHANCE, EPIDEMIC_HIT = 1 / 150, 10  # Kevin, 7 décembre 2026 : 1 chance sur 150  # palier 2+, ×1,5 si plus de 2 routes (les caravanes portent le mal)
SUCCESSION_EVERY, SUCCESSION_FAIL, SUCCESSION_DAYS = 112, 0.35, 6   # chef ancien tous les ~4 ans (28 j/an)
SCHISM_P, SCHISM_CHANCE = 30, 0.004  # × 5 au tirage : 0,02 par jour (Prosperity.SCHISM_CHANCE)       # palier 2+, P basse : une lignée part fonder un lieu-dit
RAID_LOST, RAID_WON = 8, 2
CONTEST_RANGE, CONTEST_CHANCE = 900, 1 / 21  # lieu-dit disputé : une épreuve de force toutes les ~3 semaines
FRICTION = 0.05                            # rival ou voisin à l'étroit : perte de P par jour de chevauchement
# Joueur
AMBITION_ALONE = 1 / 8                     # ambition par jour sans joueur (un projet d'exception ~tous les 640 jours)
AMBITION_PLAYER = 2.5                      # par jour de présence d'un joueur engagé (demandes, livraisons)
PLAYER_P = 1.2                             # P par jour de présence (demandes remplies, livraisons)
AMBITION_COST = {"palier": 60, "projet": 80, "merveille": 150}
PROJECT_POT = 15                           # un projet d'exception (canal, mine profonde, route pavée) : +15 Potentiel
DRIFT = [1 / 20, 1 / 20, -1 / 60, -1 / 12] # gisements : Potentiel gagné (repousse, jusqu'à l'origine) ou perdu (usure) par jour
WONDER_P = 0.6                             # merveille : +0,6 P/jour à son village, +0,2 aux villages amis à portée


JAVA = Path(__file__).resolve().parent.parent / "src/main/java/dev/nakasar/hytale/peuples/equilibre/Prosperity.java"


def _java_constants():
    """Relit UPKEEP, DRIFT et les chances des crises dans Prosperity.java (le jeu fait foi)."""
    global UPKEEP, DRIFT, EPIDEMIC_CHANCE, FAMINE_CHANCE, TIER_YIELD
    if not JAVA.exists():
        return
    src = JAVA.read_text(encoding="utf-8")

    def arr(name):
        m = re.search(name + r"\s*=\s*\{([^}]*)\}", src)
        return [eval(x.replace("1.0", "1")) for x in m.group(1).split(",")] if m else None

    def num(name):
        m = re.search(r"\b" + name + r"\s*=\s*([0-9./ ]+)[,;]", src)
        return eval(m.group(1)) if m else None

    UPKEEP = arr("UPKEEP") or UPKEEP
    DRIFT = arr("DRIFT") or DRIFT
    EPIDEMIC_CHANCE = num("EPIDEMIC_CHANCE") or EPIDEMIC_CHANCE
    FAMINE_CHANCE = num("FAMINE_CHANCE") or FAMINE_CHANCE
    TIER_YIELD = num("TIER_YIELD") or TIER_YIELD


_java_constants()


@dataclass(eq=False)
class V:
    id: str
    people: str
    x: float
    z: float
    pot: float
    pot0: float = 0
    tier: int = 0
    essor: float = 0
    P: float = 60
    low: int = 0
    paralysed: int = -1
    raid_last: int = -99
    ambition: float = 0
    projects: int = 0
    wonder: bool = False
    hamlets: int = 0
    routes: int = 0
    player: float = 0.0     # part des jours où un joueur est là
    hist: list = field(default_factory=list)
    declines: int = 0
    crises: dict = field(default_factory=lambda: {"disette": 0, "épidémie": 0, "succession": 0, "schisme": 0})
    max_tier: int = 0
    over: int = 0           # paliers pris au-dessus du plafond (choix ambitieux)


def dist(a, b):
    return math.hypot(a.x - b.x, a.z - b.z)


def potential(rnd):
    """Potentiel du site : eau 0-30, relief 0-25, ressources 0-30, carrefour 0-15 (tirages du jeu à la fondation)."""
    water = rnd.choice([0, 5, 10, 15, 20, 25, 30, 30])
    relief = rnd.uniform(5, 25)
    res = rnd.triangular(5, 30, 18)
    cross = rnd.uniform(0, 15)
    return max(0, min(100, water + relief + res + cross))


def make_world(rnd, geo):
    vs = []
    if geo == "proche":
        centres = {p: (math.cos(i * 2 * math.pi / 5) * 900, math.sin(i * 2 * math.pi / 5) * 900) for i, p in enumerate(PEOPLES)}
        centres["Trork"] = (centres["Kweebec"][0] + 400, centres["Kweebec"][1] + 300)
    else:
        centres = {"Kweebec": (0, 0), "Trork": (1300, 500), "Feran": (0, 4500), "Renonce": (0, -4500), "Slothian": (7000, 0)}
    for p in PEOPLES:
        cx, cz = centres[p]
        placed = []
        for i in range(VILLAGES[p]):
            for _ in range(300):
                if not placed:
                    x, z = cx + rnd.uniform(-150, 150), cz + rnd.uniform(-150, 150)
                else:
                    o = rnd.choice(placed)
                    a, r = rnd.uniform(0, 2 * math.pi), rnd.uniform(600, 1200)
                    x, z = o.x + math.cos(a) * r, o.z + math.sin(a) * r
                pt = potential(rnd)
                v = V(f"{p}{i + 1}", p, x, z, pt, pt)
                if all(dist(v, q) >= 600 for q in placed) and all(dist(v, q) >= 300 for q in vs):
                    placed.append(v)
                    vs.append(v)
                    break
    # Lieux-dits : un ou deux par village, disputés par les villages à moins de 900 blocs.
    hamlets = []
    for v in vs:
        for _ in range(rnd.choice([1, 2])):
            a = rnd.uniform(0, 2 * math.pi)
            hamlets.append([v.x + math.cos(a) * 450, v.z + math.sin(a) * 450, v])
    return vs, hamlets


class Sim:
    def __init__(self, seed, days, scenario, geo, rules=True):
        self.rnd = random.Random(seed)
        self.days, self.scenario, self.rules = days, scenario, rules
        self.vs, self.hamlets = make_world(self.rnd, geo)
        if scenario == "joueur":
            # Un joueur engagé dans un village moyen de son peuple de départ (Kweebec), présent un jour sur trois.
            k = sorted((v for v in self.vs if v.people == "Kweebec"), key=lambda v: v.pot)
            k[len(k) // 2].player = 1 / 3
        elif scenario == "joueurs":
            # Trois joueurs, chacun dans un village différent, présents un jour sur deux.
            for v in self.rnd.sample(self.vs, 3):
                v.player = 1 / 2

    # ---- bilan ----

    def share(self, v, t=None):
        t = v.tier if t is None else t
        w = 0.0
        for o in self.vs:
            if o is v:
                continue
            d = dist(v, o)
            if d < SHARE_RANGE:
                w += SHARE_WEIGHT * (1 - d / SHARE_RANGE) * (1 + o.tier) / (1 + t)
        return 1 / (1 + w)

    def balance(self, v, tier=None):
        t = v.tier if tier is None else tier
        pf = POT_BASE + POT_SPAN * min(100, v.pot) / 100
        prod = pf * self.share(v, t) * (1 + TIER_YIELD * t)
        trade = min(ROUTE_MAX, ROUTE_GAIN * v.routes)
        b = prod - UPKEEP[t] + trade + HAMLET_GAIN * v.hamlets
        if v.wonder:
            b += WONDER_P
        b += sum(0.2 for o in self.vs if o.wonder and o is not v and o.people == v.people and dist(v, o) < 2400)
        # Friction : un rival à moins de 1200 blocs ronge la prospérité.
        b -= sum(FRICTION for o in self.vs if (v.people, o.people) in RIVALS and dist(v, o) < SHARE_RANGE)
        return b

    def ceiling(self, v):
        """Plafond naturel : le plus haut palier dont le bilan prévu reste positif (affiché au conseil)."""
        c = 1                    # le hameau est toujours permis
        for t in range(2, 4):
            if self.balance(v, t) >= 0:
                c = t
            else:
                break
        return c

    # ---- jour ----

    def run(self):
        for self.day in range(self.days):
            for v in self.vs:
                self.morning(v)
            self.contest()
            for v in self.vs:
                self.raid(v)
                v.hist.append(v.tier)
                v.max_tier = max(v.max_tier, v.tier)
        return self

    def morning(self, v):
        d, rnd = self.day, self.rnd
        present = rnd.random() < v.player
        v.routes = min(v.tier, 2 + (1 if v.tier >= 3 else 0))
        if not self.rules:
            v.P = 100
        else:
            # Usure des gisements (bois, gibier, filons) et repousse quand le village redevient petit.
            v.pot = max(0, min(v.pot0, v.pot + DRIFT[v.tier]))
        if not self.rules:
            pass
        else:
            target = 50 + P_SLOPE * self.balance(v)
            v.P += P_RELAX * (target - v.P) + (PLAYER_P if present else 0)
            # Crises
            if v.P < FAMINE_P and rnd.random() < FAMINE_CHANCE:
                v.P -= FAMINE_HIT
                v.essor = max(0, v.essor - 20)
                v.crises["disette"] += 1
            if v.tier >= 2 and rnd.random() < EPIDEMIC_CHANCE * (1.5 if v.routes > 2 else 1):
                v.P -= EPIDEMIC_HIT
                v.crises["épidémie"] += 1
            if rnd.random() < 1 / SUCCESSION_EVERY and rnd.random() < SUCCESSION_FAIL * (1.5 if v.P < 50 else 0.7):
                v.paralysed = d + SUCCESSION_DAYS
                v.P -= 5
                v.crises["succession"] += 1
            if v.tier >= 2 and v.P < SCHISM_P and rnd.random() < SCHISM_CHANCE * 5:
                v.P += 10            # moins de bouches à nourrir
                v.essor = 0
                v.crises["schisme"] += 1
                if v.hamlets > 0:
                    v.hamlets -= 1   # la lignée part avec un lieu-dit
            v.P = max(0, min(100, v.P))
            # Déclin
            v.low = v.low + 1 if v.P < DECLINE_P else 0
            if v.low >= DECLINE_DAYS and v.tier > 0:
                v.tier -= 1
                v.declines += 1
                v.low = 0
                v.P = DECLINE_RESET
                v.essor = 0
        # Ambition
        v.ambition += AMBITION_ALONE + (AMBITION_PLAYER if present else 0)
        if self.rules and v.ambition >= AMBITION_COST["projet"] and v.projects < 2 and self.ceiling(v) <= v.tier and (present or v.player == 0):
            if True:
                v.ambition -= AMBITION_COST["projet"]
                v.pot += PROJECT_POT
                v.pot0 += PROJECT_POT
                v.projects += 1
        if self.rules and v.player and v.tier >= 3 and not v.wonder and v.ambition >= AMBITION_COST["merveille"]:
            v.ambition -= AMBITION_COST["merveille"]
            v.wonder = True
        # Essor et chantier
        if v.tier >= 3 or d < v.paralysed:
            return
        rate = 1.0 if v.P >= GROW_FULL else 0.5 if v.P >= GROW_HALF else 0.0
        thr = THRESHOLDS[v.tier]
        v.essor = min(thr, v.essor + rate * thr / DAYS[v.tier] + (thr / DAYS[v.tier] * 3 if present else 0))
        if v.essor >= thr:
            nxt = v.tier + 1
            safe = not self.rules or nxt <= 1 or self.balance(v, nxt) >= 0
            bold = self.rules and v.player > 0 and v.ambition >= AMBITION_COST["palier"]
            if safe or bold:
                if not safe:
                    v.ambition -= AMBITION_COST["palier"]
                    v.over += 1
                v.tier = nxt
                v.essor = 0

    def contest(self):
        """Lieux-dits disputés : le plus fort village à portée (palier, P) le prend, avec une épreuve aléatoire."""
        for h in self.hamlets:
            if self.rnd.random() > CONTEST_CHANCE:
                continue
            cands = [v for v in self.vs if math.hypot(v.x - h[0], v.z - h[1]) < CONTEST_RANGE and v.tier >= 2]
            if not cands:
                continue
            score = lambda v: (v.tier + v.P / 50) * self.rnd.uniform(0.7, 1.3)
            best = max(cands, key=score)
            if best is not h[2]:
                if h[2].hamlets > 0:
                    h[2].hamlets -= 1
                    h[2].P -= 4
                best.hamlets += 1
                h[2] = best
            elif best.hamlets == 0:
                best.hamlets = 1
        for v in self.vs:
            v.hamlets = min(v.hamlets, 3)

    def raid(self, v):
        if v.people == "Trork":
            return
        d = self.day
        if d - v.raid_last < MIN_GAP or self.rnd.random() >= RAID_CHANCE[v.tier]:
            return
        v.raid_last = d
        if self.rnd.random() < RAID_WIN[v.tier]:
            v.P += RAID_WON
        else:
            v.P -= RAID_LOST
        v.P = max(0, min(100, v.P))


def report(scenario, geo, worlds, days, rules=True):
    sims = [Sim(s, days, scenario, geo, rules).run() for s in range(worlds)]
    vs = [v for s in sims for v in s.vs]
    checks = [d for d in (30, 60, 120, 175, 250, 365, 500, 730) if d <= days]
    print(f"\n### Scénario {scenario}, géographie {geo}{'' if rules else ' (règles actuelles)'} — {len(vs)} villages\n")
    print("| Jour | Palier 0 | Palier 1 | Palier 2 | Palier 3 | Palier moyen |")
    print("|---|---|---|---|---|---|")
    for d in checks:
        c = [v.hist[d - 1] for v in vs]
        n = len(c)
        print(f"| {d} | " + " | ".join(f"{100 * c.count(t) / n:.0f} %" for t in range(4)) + f" | {statistics.mean(c):.2f} |")
    if not rules:
        return sims
    last = [v.hist[-1] for v in vs]
    ceil = [s.ceiling(v) for s in sims for v in s.vs]
    pots = [v.pot for v in vs]
    yrs = days / 100
    print()
    print(f"- Potentiel moyen {statistics.mean(pots):.0f} (écart-type {statistics.pstdev(pots):.0f}) ; plafond naturel au dernier jour :"
          + ", ".join(f" {t} → {100 * ceil.count(t) / len(ceil):.0f} %" for t in range(4)))
    print(f"- Déclins (palier perdu) : {statistics.mean(v.declines for v in vs) / yrs:.2f} par village et par 100 jours ;"
          f" villages qui ont décliné au moins une fois : {100 * sum(1 for v in vs if v.declines) / len(vs):.0f} %")
    late = statistics.mean(sum(1 for a, b in zip(v.hist[250:], v.hist[251:]) if a != b) for v in vs) * 100 / max(1, days - 250)
    print(f"- Après le jour 250 : {late:.2f} changement de palier par village et par 100 jours"
          f" (un village change de palier tous les {100 / late if late else 0:.0f} jours en moyenne)")
    changes = statistics.mean(sum(1 for a, b in zip(v.hist, v.hist[1:]) if a != b) for v in vs)
    print(f"- Changements de palier par village : {changes:.1f} sur {days} jours")
    for k in ["disette", "épidémie", "succession", "schisme"]:
        print(f"- Crises « {k} » : {statistics.mean(v.crises[k] for v in vs) / yrs:.2f} par village et par 100 jours")
    print(f"- Prospérité moyenne au dernier jour : {statistics.mean(v.P for v in vs):.0f}")
    print(f"- Paliers pris au-dessus du plafond (choix ambitieux) : {statistics.mean(v.over for v in vs):.2f} par village ;"
          f" projets d'exception : {statistics.mean(v.projects for v in vs):.2f}")
    per = {p: [v.hist[-1] for v in vs if v.people == p] for p in PEOPLES}
    print("- Palier moyen final par peuple : " + ", ".join(f"{p} {statistics.mean(x):.2f}" for p, x in per.items()))
    helped = [v for v in vs if v.player]
    if helped:
        alone = [v for v in vs if not v.player]
        print(f"- Villages aidés : palier final {statistics.mean(v.hist[-1] for v in helped):.2f} (bourg {100 * sum(1 for v in helped if v.hist[-1] == 3) / len(helped):.0f} %),"
              f" merveille {100 * sum(1 for v in helped if v.wonder) / len(helped):.0f} %, P {statistics.mean(v.P for v in helped):.0f}, "
              f"jour du bourg médian {statistics.median([v.hist.index(3) for v in helped if 3 in v.hist] or [0]):.0f} ;"
              f" villages seuls : palier {statistics.mean(v.hist[-1] for v in alone):.2f},"
              f" bourg {100 * sum(1 for v in alone if v.hist[-1] == 3) / len(alone):.0f} %")
        # voisins d'un village aidé : effet de la concurrence
        near = [o for s in sims for v in s.vs if v.player for o in s.vs if o is not v and not o.player and dist(v, o) < SHARE_RANGE]
        if near:
            print(f"- Voisins à moins de {SHARE_RANGE} blocs d'un village aidé : palier final {statistics.mean(o.hist[-1] for o in near):.2f}, P {statistics.mean(o.P for o in near):.0f}")
    return sims


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--mondes", type=int, default=60)
    ap.add_argument("--jours", type=int, default=365)
    ap.add_argument("--scenario", choices=["sans", "joueur", "joueurs", "tous"], default="tous")
    ap.add_argument("--geo", choices=["proche", "isolee"], default="proche")
    a = ap.parse_args()
    print(f"Simulation de l'équilibre : {a.mondes} mondes de {a.jours} jours de jeu (part des villages à chaque palier).")
    report("sans", a.geo, a.mondes, a.jours, rules=False)
    for s in (["sans", "joueur", "joueurs"] if a.scenario == "tous" else [a.scenario]):
        report(s, a.geo, a.mondes, a.jours)


if __name__ == "__main__":
    main()
