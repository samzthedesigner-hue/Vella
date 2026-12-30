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
    """Finite positive-rule engine. No unrestricted negation or durable side effects."""
    def __init__(self, facts=(), rules=(), *, max_firings=1000, max_depth=12):
        self.facts = frozenset(facts)
        self.rules = tuple(rules)
        self.max_firings = max_firings
        self.max_depth = max_depth
        self.justifications: dict[Atom, tuple[str, ...]] = {}

    def query(self, goal: Atom):
        firings = 0
        def prove(atom: Atom, depth: int, trail: frozenset[Atom]):
            nonlocal firings
            if atom in self.facts:
                return ()
            if depth >= self.max_depth or atom in trail:
                return None
            for rule in self.rules:
                if rule.conclusion.predicate != atom.predicate:
                    continue
                firings += 1
                if firings > self.max_firings:
                    raise InferenceBudgetExceeded
                bindings = unify(rule.conclusion, atom)
                if bindings is None:
                    continue
                proof: list[str] = [rule.rule_id]
                for premise in rule.premises:
                    result = prove(substitute(premise, bindings), depth + 1, trail | {atom})
                    if result is None:
                        break
                    proof.extend(result)
                else:
                    self.justifications[atom] = tuple(proof)
                    return tuple(proof)
            return None
        try:
            proof = prove(goal, 0, frozenset())
        except InferenceBudgetExceeded:
            return {"status":"BUDGET_EXHAUSTED","proof":[],"firings":firings}
        if proof is None:
            return {"status":"UNKNOWN","proof":[],"firings":firings}
        return {"status":"COMPLETE","proof":list(proof),"firings":firings}
