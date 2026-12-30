"""CPU-first local-learning cognitive substrate (experimental training stage).

The substrate learns associations from experience rather than selecting from a
handwritten predicate catalogue. Learning is local, incremental and reversible.
This is a research system, not a claim of general intelligence.
"""
from __future__ import annotations
from collections import Counter, deque
from dataclasses import asdict, dataclass
import json, math
from pathlib import Path
from typing import Iterable

@dataclass(frozen=True)
class Experience:
    context: tuple[str, ...]
    targets: tuple[str, ...]
    domain: str = "general"
    outcome: float = 1.0

    @classmethod
    def from_dict(cls, row: dict) -> "Experience":
        context = tuple(sorted(set(map(str, row.get("context", [])))))
        targets = tuple(sorted(set(map(str, row.get("targets", [])))))
        if not context or not targets:
            raise ValueError("experience requires non-empty context and targets")
        outcome = float(row.get("outcome", 1.0))
        if not math.isfinite(outcome) or not -1.0 <= outcome <= 1.0:
            raise ValueError("outcome must be finite and within [-1, 1]")
        return cls(context, targets, str(row.get("domain", "general")), outcome)

class CognitiveBrain:
    """Sparse associative field with working, episodic and consolidated memory.

    Each context->target edge is updated locally. Positive evidence strengthens
    an edge; contradictory evidence weakens it. No backpropagation or GPU needed.
    """
    def __init__(self, *, learning_rate: float = 0.18, decay: float = 0.002,
                 max_episodes: int = 20000, edge_cap: int = 500000):
        if not 0 < learning_rate <= 1 or not 0 <= decay < 1:
            raise ValueError("invalid learning parameters")
        self.learning_rate = learning_rate
        self.decay = decay
        self.max_episodes = max_episodes
        self.edge_cap = edge_cap
        self.edges: dict[tuple[str, str], float] = {}
        self.working: deque[Experience] = deque(maxlen=64)
        self.episodic: deque[Experience] = deque(maxlen=max_episodes)
        self.semantic_frequency: Counter[str] = Counter()
        self.procedural_frequency: Counter[tuple[str, str]] = Counter()
        self.learn_steps = 0
        self.contradictions = 0

    def learn(self, experience: Experience) -> dict:
        self.working.append(experience)
        self.episodic.append(experience)
        self.learn_steps += 1
        rate = self.learning_rate * (0.25 + 0.75 * abs(experience.outcome))
        for source in experience.context:
            self.semantic_frequency[source] += 1
            for target in experience.targets:
                key = (source, target)
                old = self.edges.get(key, 0.0)
                # Outcome is signed: negative feedback reconsolidates by weakening.
                delta = rate * experience.outcome
                if old > 0 and delta < 0:
                    self.contradictions += 1
                self.edges[key] = max(-1.0, min(1.0, old + delta * (1.0 - abs(old))))
                self.procedural_frequency[(source, target)] += 1
        if len(self.edges) > self.edge_cap:
            weakest = sorted(self.edges, key=lambda k: abs(self.edges[k]))[:len(self.edges)-self.edge_cap]
            for key in weakest:
                del self.edges[key]
        return {"learn_step": self.learn_steps, "novel_context": sum(x not in self.semantic_frequency or self.semantic_frequency[x] == 1 for x in experience.context)}

    def predict(self, context: Iterable[str], *, limit: int = 5) -> list[dict]:
        sources = tuple(sorted(set(map(str, context))))
        if not sources:
            return []
        scores: dict[str, float] = {}
        for source in sources:
            for (edge_source, target), weight in self.edges.items():
                if edge_source == source:
                    scores[target] = scores.get(target, 0.0) + weight
        denom = math.sqrt(len(sources))
        ranked = sorted(((target, score / denom) for target, score in scores.items()),
                        key=lambda row: (-row[1], row[0]))
        if not ranked:
            return []
        top = ranked[:max(1, limit)]
        peak = max(abs(score) for _, score in ranked) or 1.0
        return [{"target": target, "score": round(score, 6),
                 "confidence": round(max(0.0, min(1.0, score / peak)), 6)}
                for target, score in top]

    def consolidate(self, *, replay_limit: int = 256) -> int:
        """Replay recent episodes with a smaller local update and mild weight decay."""
        replayed = 0
        for episode in list(self.episodic)[-max(0, replay_limit):]:
            for source in episode.context:
                for target in episode.targets:
                    key = (source, target)
                    old = self.edges.get(key, 0.0)
                    self.edges[key] = max(-1.0, min(1.0,
                        old * (1.0 - self.decay) + self.learning_rate * 0.05 * episode.outcome))
            replayed += 1
        return replayed

    def evaluate(self, examples: list[dict], *, top_k: int = 3) -> dict:
        total = correct = 0
        rows = []
        for row in examples:
            expected = set(map(str, row["targets"]))
            predicted = {item["target"] for item in self.predict(row["context"], limit=top_k)}
            hit = expected.issubset(predicted)
            total += len(expected)
            correct += len(expected & predicted)
            rows.append({"domain": row.get("domain", "general"),
                         "expected": sorted(expected), "predicted": sorted(predicted),
                         "exact_hit": hit})
        return {"examples": len(examples), "target_count": total,
                "correct_targets": correct, "accuracy": correct / total if total else 0.0,
                "all_examples_passed": bool(rows) and all(r["exact_hit"] for r in rows),
                "results": rows}

    def save_state(self, path: str | Path) -> None:
        """Persist learned weights and cognitive memories as validated JSON data."""
        target = Path(path)
        target.parent.mkdir(parents=True, exist_ok=True)
        state = {
            "schema_version": "gaifia.cognitive-state.v1",
            "learning_rate": self.learning_rate,
            "decay": self.decay,
            "learn_steps": self.learn_steps,
            "contradictions": self.contradictions,
            "edges": [[a, b, w] for (a, b), w in sorted(self.edges.items())],
            "episodic": [asdict(item) for item in self.episodic],
            "semantic_frequency": dict(self.semantic_frequency),
            "procedural_frequency": [[a, b, n] for (a, b), n in self.procedural_frequency.items()],
        }
        temp = target.with_suffix(target.suffix + ".tmp")
        temp.write_text(json.dumps(state, sort_keys=True) + "\\n", encoding="utf-8")
        temp.replace(target)

    @classmethod
    def load_state(cls, path: str | Path) -> "CognitiveBrain":
        """Restore only recognized JSON state; never import or execute checkpoint content."""
        state = json.loads(Path(path).read_text(encoding="utf-8"))
        if state.get("schema_version") != "gaifia.cognitive-state.v1":
            raise ValueError("unsupported cognitive checkpoint schema")
        brain = cls(learning_rate=float(state["learning_rate"]), decay=float(state["decay"]))
        for source, target, weight in state.get("edges", []):
            weight = float(weight)
            if not isinstance(source, str) or not isinstance(target, str) or not math.isfinite(weight) or abs(weight) > 1:
                raise ValueError("invalid edge in cognitive checkpoint")
            brain.edges[(source, target)] = weight
        for row in state.get("episodic", []):
            brain.episodic.append(Experience.from_dict(row))
        brain.working.extend(list(brain.episodic)[-64:])
        brain.semantic_frequency.update({str(k): int(v) for k, v in state.get("semantic_frequency", {}).items()})
        for source, target, count in state.get("procedural_frequency", []):
            brain.procedural_frequency[(str(source), str(target))] = int(count)
        brain.learn_steps = int(state.get("learn_steps", 0))
        brain.contradictions = int(state.get("contradictions", 0))
        if brain.learn_steps < 0 or brain.contradictions < 0:
            raise ValueError("invalid cognitive checkpoint counters")
        return brain

    def snapshot(self) -> dict:
        return {"learn_steps": self.learn_steps, "edge_count": len(self.edges),
                "episodic_count": len(self.episodic), "working_count": len(self.working),
                "vocabulary_size": len(self.semantic_frequency),
                "contradictions_seen": self.contradictions}
