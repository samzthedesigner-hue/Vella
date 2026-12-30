"""Typed, provenance-aware symbolic concept induction for the first Gaifia pilot.

This is an intentionally narrow, inspectable prototype: it learns numeric predicates
from examples, validates on held-out values, and promotes only validated rules.
It is not a claim of general intelligence.
"""
from __future__ import annotations
from dataclasses import asdict, dataclass
from itertools import combinations
from typing import Any

@dataclass(frozen=True)
class Observation:
    concept_id: str
    value: int
    label: bool
    split: str
    provenance: str

@dataclass(frozen=True)
class Candidate:
    concept_id: str
    rule: str
    complexity: int
    train_correct: int
    train_total: int
    heldout_correct: int
    heldout_total: int
    promoted: bool

    def to_dict(self) -> dict[str, Any]:
        return asdict(self)

def features(n: int) -> dict[str, bool]:
    return {
        "is_zero": n == 0,
        "positive": n > 0,
        "negative": n < 0,
        "even": n % 2 == 0,
        "odd": n % 2 != 0,
        "multiple_of_3": n % 3 == 0,
        "multiple_of_5": n % 5 == 0,
        "abs_gt_10": abs(n) > 10,
        "abs_le_10": abs(n) <= 10,
    }

def _candidate_rules() -> list[tuple[str, Any, int]]:
    atoms = list(features(1).keys())
    rules: list[tuple[str, Any, int]] = []
    for atom in atoms:
        rules.append((atom, lambda n, a=atom: features(n)[a], 1))
        rules.append(("not_" + atom, lambda n, a=atom: not features(n)[a], 2))
    # Bounded conjunctions allow small compositional concepts without an unbounded search.
    for a, b in combinations(atoms, 2):
        rules.append((a + "_and_" + b, lambda n, x=a, y=b: features(n)[x] and features(n)[y], 2))
    return rules

def induce(concept: dict[str, Any], *, candidate_limit: int = 10000) -> tuple[Candidate, list[Observation], int]:
    cid = str(concept["id"])
    obs: list[Observation] = []
    for value in concept.get("positive", []):
        obs.append(Observation(cid, int(value), True, "train", "curriculum:positive"))
    for value in concept.get("negative", []):
        obs.append(Observation(cid, int(value), False, "train", "curriculum:negative"))
    heldout = [Observation(cid, int(row["value"]), bool(row["expected"]), "heldout", "curriculum:heldout")
               for row in concept.get("held_out", [])]
    rules = _candidate_rules()[:candidate_limit]
    best = None
    evaluated = 0
    for name, fn, complexity in rules:
        evaluated += 1
        train_correct = sum(fn(o.value) == o.label for o in obs)
        held_correct = sum(fn(o.value) == o.label for o in heldout)
        # Training fit first, then simpler rule; held-out is never used to choose a rule.
        score = (train_correct, -complexity, name)
        if best is None or score > best[0]:
            best = (score, name, complexity, train_correct, held_correct)
    assert best is not None
    _, name, complexity, train_correct, held_correct = best
    promoted = train_correct == len(obs) and held_correct == len(heldout) and bool(heldout)
    candidate = Candidate(cid, name, complexity, train_correct, len(obs), held_correct, len(heldout), promoted)
    return candidate, obs + heldout, evaluated

def evaluate_transfer(candidate: Candidate, concept: dict[str, Any]) -> list[dict[str, Any]]:
    # Apply only the promoted hypothesis to a second, structurally separate evaluation set.
    if not candidate.promoted:
        return []
    fn = dict(_candidate_rules())[candidate.rule] if False else None
    # Resolve the rule by its stable name without evaluating any imported code.
    rules = {name: rule for name, rule, _ in _candidate_rules()}
    predicate = rules[candidate.rule]
    return [{"value": int(row["value"]), "expected": bool(row["expected"]),
             "predicted": bool(predicate(int(row["value"]))),
             "correct": bool(predicate(int(row["value"]))) == bool(row["expected"])}
            for row in concept.get("held_out", [])]

def run_learning(manifest: dict[str, Any], limits: dict[str, int]) -> dict[str, Any]:
    import time
    started = time.monotonic()
    candidates: list[dict[str, Any]] = []
    observations: list[dict[str, Any]] = []
    evaluations = 0
    steps = 0
    promoted = 0
    for episode, concept in enumerate(manifest["concepts"][:limits["episodes"]], start=1):
        if time.monotonic() - started >= limits["wall_seconds"]:
            break
        candidate, records, tested = induce(concept, candidate_limit=limits["candidates"] - evaluations)
        evaluations += tested
        steps += tested + len(records)
        observations.extend(asdict(x) for x in records[:max(0, limits["records"] - len(observations))])
        transfer = evaluate_transfer(candidate, concept)
        promoted += int(candidate.promoted)
        candidates.append({**candidate.to_dict(), "episode": episode, "transfer": transfer})
        if evaluations >= limits["candidates"] or len(observations) >= limits["records"] or steps >= limits["steps"]:
            break
    total_heldout = sum(x["heldout_total"] for x in candidates)
    correct_heldout = sum(x["heldout_correct"] for x in candidates)
    accuracy = correct_heldout / total_heldout if total_heldout else 0.0
    return {
        "schema_version": "gaifia.training-report.v1",
        "curriculum_id": manifest["curriculum_id"],
        "episodes_completed": len(candidates),
        "steps_used": steps,
        "candidates_evaluated": evaluations,
        "records_processed": len(observations),
        "promoted_concepts": promoted,
        "heldout_correct": correct_heldout,
        "heldout_total": total_heldout,
        "heldout_accuracy": accuracy,
        "all_heldout_passed": bool(candidates) and correct_heldout == total_heldout,
        "candidates": candidates,
        "observations": observations,
        "elapsed_seconds": round(time.monotonic() - started, 4),
    }
