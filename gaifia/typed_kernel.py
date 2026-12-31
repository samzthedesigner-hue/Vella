"""Gaifia typed symbolic kernel: P0 terms, unification, rules, proofs and budgets.

This is an inspectable deterministic kernel, not a neural model. It deliberately
supports a finite typed term language and restricted positive Horn rules only.
"""
from __future__ import annotations
from dataclasses import dataclass, field
from enum import Enum
from typing import Any, Iterable
import math

class KernelError(ValueError): pass
class BudgetExceeded(RuntimeError): pass

@dataclass(frozen=True, order=True)
class Variable:
    name: str
    type_name: str = "Any"
    def __post_init__(self):
        if not self.name or not self.type_name: raise KernelError("variable name and type are required")

@dataclass(frozen=True, order=True)
class Term:
    functor: str
    args: tuple["TermLike", ...] = ()
    type_name: str = "Any"
    def __post_init__(self):
        if not self.functor or not self.type_name: raise KernelError("term functor and type are required")

TermLike = Variable | Term | str | int | float | bool

@dataclass(frozen=True, order=True)
class Atom:
    predicate: str
    args: tuple[TermLike, ...]
    scope: str = "global"
    def __post_init__(self):
        if not self.predicate: raise KernelError("predicate is required")

@dataclass(frozen=True)
class Rule:
    rule_id: str
    head: Atom
    body: tuple[Atom, ...]
    source: str = "curriculum"
    def __post_init__(self):
        if not self.rule_id or not self.body: raise KernelError("rule id and non-empty body are required")

class BeliefStatus(str, Enum):
    OBSERVED="OBSERVED"; DERIVED="DERIVED"; HYPOTHESIS="HYPOTHESIS"
    DISPUTED="DISPUTED"; UNKNOWN="UNKNOWN"; REJECTED="REJECTED"
    SUPERSEDED="SUPERSEDED"; DEFERRED="DEFERRED"

@dataclass(frozen=True)
class Proof:
    conclusion: Atom
    premises: tuple[Atom, ...]
    rule_id: str
    depth: int

@dataclass
class Budget:
    max_steps: int = 10000
    max_depth: int = 32
    max_candidates: int = 10000
    steps: int = 0
    candidates: int = 0
    def step(self, n: int = 1):
        self.steps += n
        if self.steps > self.max_steps: raise BudgetExceeded("inference step budget exhausted")
    def candidate(self):
        self.candidates += 1
        if self.candidates > self.max_candidates: raise BudgetExceeded("candidate budget exhausted")

def _type_of(value: TermLike) -> str:
    if isinstance(value, Variable): return value.type_name
    if isinstance(value, Term): return value.type_name
    if isinstance(value, bool): return "Bool"
    if isinstance(value, int): return "Int"
    if isinstance(value, float): return "Float"
    if isinstance(value, str): return "String"
    return "Any"

def _compatible(expected: str, actual: str) -> bool:
    return expected == "Any" or actual == "Any" or expected == actual or (expected == "Number" and actual in {"Int","Float"})

def walk(value: TermLike, env: dict[Variable, TermLike]) -> TermLike:
    seen=set()
    while isinstance(value, Variable) and value in env:
        if value in seen: raise KernelError("cyclic substitution")
        seen.add(value); value=env[value]
    if isinstance(value, Term): return Term(value.functor, tuple(walk(x,env) for x in value.args), value.type_name)
    return value

def occurs(var: Variable, value: TermLike, env: dict[Variable, TermLike]) -> bool:
    value=walk(value,env)
    if value == var: return True
    return isinstance(value,Term) and any(occurs(var,x,env) for x in value.args)

def unify(left: TermLike, right: TermLike, env: dict[Variable, TermLike] | None = None) -> dict[Variable, TermLike] | None:
    """Typed first-order unification with recursive terms and occurs check."""
    out=dict(env or {})
    left=walk(left,out); right=walk(right,out)
    if left == right: return out
    if isinstance(left,Variable):
        if not _compatible(left.type_name,_type_of(right)): return None
        if occurs(left,right,out): return None
        out[left]=right; return out
    if isinstance(right,Variable): return unify(right,left,out)
    if isinstance(left,Term) and isinstance(right,Term):
        if left.functor != right.functor or left.type_name != right.type_name or len(left.args)!=len(right.args): return None
        for a,b in zip(left.args,right.args):
            out=unify(a,b,out)
            if out is None: return None
        return out
    if type(left) is not type(right): return None
    return out if left == right else None

def unify_atoms(left: Atom, right: Atom, env: dict[Variable,TermLike] | None=None):
    if left.predicate != right.predicate or len(left.args)!=len(right.args) or left.scope != right.scope: return None
    out=dict(env or {})
    for a,b in zip(left.args,right.args):
        out=unify(a,b,out)
        if out is None: return None
    return out

def substitute_atom(atom: Atom, env: dict[Variable,TermLike]) -> Atom:
    return Atom(atom.predicate, tuple(walk(x,env) for x in atom.args), atom.scope)

def _rename_rule(rule: Rule, suffix: str) -> tuple[Atom, tuple[Atom,...]]:
    mapping={}
    def rename(x):
        if isinstance(x,Variable):
            if x not in mapping: mapping[x]=Variable(x.name+"_"+suffix,x.type_name)
            return mapping[x]
        if isinstance(x,Term): return Term(x.functor,tuple(rename(a) for a in x.args),x.type_name)
        return x
    def atom(a):
        return Atom(a.predicate,tuple(rename(x) for x in a.args),a.scope)
    return atom(rule.head), tuple(atom(x) for x in rule.body)

class SymbolicKernel:
    """Deterministic bounded positive-Horn inference with explicit proof records."""
    def __init__(self):
        self.facts: dict[Atom, tuple[str,...]] = {}
        self.rules: list[Rule] = []
        self.proofs: dict[Atom, list[Proof]] = {}
    def add_fact(self, atom: Atom, source: str="human"):
        self.facts.setdefault(atom,tuple())
        self.facts[atom]=tuple(sorted(set(self.facts[atom]+(source,))))
    def add_rule(self, rule: Rule):
        if any(r.rule_id==rule.rule_id for r in self.rules): raise KernelError("duplicate rule id")
        self.rules.append(rule); self.rules.sort(key=lambda r:r.rule_id)
    def query(self, goal: Atom, budget: Budget | None=None) -> dict:
        budget=budget or Budget(); found=[]; proof_rows=[]
        def solve(target: Atom, depth: int, trail: frozenset[Atom]):
            budget.step()
            if depth>budget.max_depth: raise BudgetExceeded("inference depth budget exhausted")
            if target in trail: return
            for fact in sorted(self.facts,key=repr):
                budget.candidate()
                env=unify_atoms(target,fact)
                if env is not None:
                    result=substitute_atom(target,env)
                    if result not in found: found.append(result)
                    proof_rows.append({"conclusion":repr(result),"source":self.facts[fact],"rule":"OBSERVED"})
            for rule in self.rules:
                budget.candidate()
                renamed_head, renamed_body = _rename_rule(rule,str(budget.candidates))
                env=unify_atoms(target,renamed_head)
                if env is None: continue
                premises=[]
                valid=True
                for body in renamed_body:
                    candidate=substitute_atom(body,env)
                    before=len(found)
                    solve(candidate,depth+1,trail|{target})
                    matches=[x for x in found if unify_atoms(candidate,x) is not None]
                    if not matches:
                        valid=False; break
                    premises.append(matches[0])
                if valid:
                    conclusion=substitute_atom(renamed_head,env)
                    if conclusion not in found: found.append(conclusion)
                    proof=Proof(conclusion,tuple(premises),rule.rule_id,depth)
                    self.proofs.setdefault(conclusion,[]).append(proof)
                    proof_rows.append({"conclusion":repr(conclusion),"premises":[repr(x) for x in premises],"rule":rule.rule_id})
        try:
            solve(goal,0,frozenset())
            status="COMPLETE" if found else "UNKNOWN"
        except BudgetExceeded as exc:
            status="BUDGET_EXHAUSTED"; error=str(exc)
        result={"status":status,"answers":[repr(x) for x in found],
                "proofs":proof_rows,"steps":budget.steps,"candidates":budget.candidates}
        if status=="BUDGET_EXHAUSTED": result["reason"]=error
        return result

class Arithmetic:
    """Whitelist-only exact arithmetic; expressions are data, never Python code."""
    OPS={"+":lambda a,b:a+b,"-":lambda a,b:a-b,"*":lambda a,b:a*b,
         "//":lambda a,b:a//b,"%":lambda a,b:a%b,"^":lambda a,b:a**b}
    @classmethod
    def compute(cls, operation: str, operands: Iterable[int|float], *, max_abs: float=10**12):
        values=tuple(operands)
        if operation not in cls.OPS: raise KernelError("arithmetic operation not allowed")
        if len(values)!=2 or any(isinstance(x,bool) or not isinstance(x,(int,float)) or not math.isfinite(x) for x in values):
            raise KernelError("two finite numeric operands required")
        if operation in {"//","%"} and (not all(isinstance(x,int) for x in values) or values[1]==0):
            raise KernelError("integer division requires integer operands and non-zero divisor")
        if operation=="^" and abs(values[1])>12: raise KernelError("exponent bound exceeded")
        result=cls.OPS[operation](*values)
        if not math.isfinite(result) or abs(result)>max_abs: raise KernelError("result outside numeric safety bound")
        return result
