"""P0 typed relational substrate: terms, unification, and bounded goal-directed inference."""
from __future__ import annotations
from dataclasses import dataclass
from typing import Mapping

@dataclass(frozen=True)
class Term:
    name: str
    type_name: str = "entity"
    variable: bool = False
    def __post_init__(self):
        if not self.name or not self.type_name:
            raise ValueError("term name and type are required")

@dataclass(frozen=True)
class Atom:
    predicate: str
    args: tuple[Term, ...]
    def __post_init__(self):
        if not self.predicate or not self.args:
            raise ValueError("atom requires a predicate and arguments")

@dataclass(frozen=True)
class Rule:
    rule_id: str
    premises: tuple[Atom, ...]
    conclusion: Atom

class InferenceBudgetExceeded(RuntimeError):
    pass

def _resolve(term: Term, bindings: Mapping[Term, Term]) -> Term:
    seen: set[Term] = set()
    while term in bindings and term not in seen:
        seen.add(term)
        term = bindings[term]
    return term

def _occurs(variable: Term, term: Term, bindings: Mapping[Term, Term]) -> bool:
    return _resolve(term, bindings) == variable

def unify(left: Atom, right: Atom, initial: Mapping[Term, Term] | None = None):
    """Type-safe first-order unification with an occurs check."""
    if left.predicate != right.predicate or len(left.args) != len(right.args):
        return None
    bindings = dict(initial or {})
    for left_term, right_term in zip(left.args, right.args):
        a, b = _resolve(left_term, bindings), _resolve(right_term, bindings)
        if a == b:
            continue
        if a.type_name != b.type_name and "any" not in (a.type_name, b.type_name):
            return None
        if a.variable:
            if _occurs(a, b, bindings):
                return None
            bindings[a] = b
        elif b.variable:
            if _occurs(b, a, bindings):
                return None
            bindings[b] = a
        else:
            return None
    return bindings

def substitute(atom: Atom, bindings: Mapping[Term, Term]) -> Atom:
    return Atom(atom.predicate, tuple(_resolve(t, bindings) for t in atom.args))

class InferenceEngine:
    """Finite positive-rule engine with bounded, backtracking proof search."""
    def __init__(self, facts=(), rules=(), *, max_firings=1000, max_depth=12):
        self.facts = frozenset(facts)
        self.rules = tuple(rules)
        self.max_firings = max_firings
        self.max_depth = max_depth
        self.justifications: dict[Atom, tuple[str, ...]] = {}

    def query(self, goal: Atom):
        firings = 0

        def prove(atom: Atom, bindings: Mapping[Term, Term], depth: int,
                  trail: frozenset[Atom]):
            nonlocal firings
            resolved = substitute(atom, bindings)
            if resolved in trail or depth >= self.max_depth:
                return None

            # Facts must be unified, not compared literally: rule variables can
            # remain unbound until a premise is matched against a fact.
            for fact in self.facts:
                fact_bindings = unify(resolved, fact, bindings)
                if fact_bindings is not None:
                    return (fact_bindings, ())

            for rule in self.rules:
                if rule.conclusion.predicate != resolved.predicate:
                    continue
                firings += 1
                if firings > self.max_firings:
                    raise InferenceBudgetExceeded
                rule_bindings = unify(rule.conclusion, resolved, bindings)
                if rule_bindings is None:
                    continue

                def prove_premises(index: int, current: Mapping[Term, Term],
                                   proof: tuple[str, ...]):
                    if index == len(rule.premises):
                        return current, proof
                    premise = substitute(rule.premises[index], current)
                    result = prove(premise, current, depth + 1, trail | {resolved})
                    if result is None:
                        return None
                    next_bindings, premise_proof = result
                    return prove_premises(index + 1, next_bindings,
                                          proof + premise_proof)

                result = prove_premises(0, rule_bindings, (rule.rule_id,))
                if result is not None:
                    return result
            return None

        try:
            result = prove(goal, {}, 0, frozenset())
        except InferenceBudgetExceeded:
            return {"status": "BUDGET_EXHAUSTED", "proof": [], "firings": firings}
        if result is None:
            return {"status": "UNKNOWN", "proof": [], "firings": firings}
        _, proof = result
        self.justifications[goal] = proof
        return {"status": "COMPLETE", "proof": list(proof), "firings": firings}
