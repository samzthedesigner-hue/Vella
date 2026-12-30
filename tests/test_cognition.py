import json
from pathlib import Path
from tempfile import TemporaryDirectory
from gaifia.cognition import CognitiveBrain, Experience
from gaifia.cognitive_training import run

def test_brain_learns_associations_without_candidate_predicate_catalogue():
    brain=CognitiveBrain()
    brain.learn(Experience.from_dict({"context":["new:signal"],"targets":["new:meaning"]}))
    assert brain.predict(["new:signal"])[0]["target"] == "new:meaning"

def test_local_learning_supports_composed_context():
    brain=CognitiveBrain()
    brain.learn(Experience(("factor:a",),("result:a",)))
    brain.learn(Experience(("factor:b",),("result:b",)))
    predicted={x["target"] for x in brain.predict(["factor:a","factor:b"],limit=3)}
    assert {"result:a","result:b"}.issubset(predicted)

def test_negative_feedback_reconsolidates_contradictory_association():
    brain=CognitiveBrain()
    brain.learn(Experience(("cue",),("old",),outcome=1))
    brain.learn(Experience(("cue",),("old",),outcome=-1))
    assert brain.contradictions == 1
    assert brain.edges[("cue","old")] < 0.18

def test_training_curriculum_is_separated_and_auditable():
    manifest=json.loads(Path("curriculum/cognitive_training_v1.json").read_text())
    report=run(manifest)
    assert report["training_examples"] == len(manifest["train"])
    assert report["heldout_examples"] == len(manifest["heldout"])
    assert report["memory"]["learn_steps"] == len(manifest["train"])
    assert all(row["domain"] for row in report["heldout"]["results"])

def test_full_cognitive_curriculum_passes_compositional_holdout():
    manifest=json.loads(Path("curriculum/cognitive_training_v1.json").read_text())
    report=run(manifest)
    assert report["heldout"]["all_examples_passed"]
    assert report["heldout"]["accuracy"] == 1.0
    assert report["memory"]["learn_steps"] == len(manifest["train"])

def test_checkpoint_restores_learned_weights_and_memory():
    brain=CognitiveBrain()
    brain.learn(Experience(("persistent-cue",),("persistent-meaning",)))
    with TemporaryDirectory() as folder:
        checkpoint=Path(folder)/"brain-state.json"
        brain.save_state(checkpoint)
        restored=CognitiveBrain.load_state(checkpoint)
    assert restored.learn_steps == 1
    assert restored.predict(["persistent-cue"])[0]["target"] == "persistent-meaning"

def test_invalid_checkpoint_is_rejected_without_executing_content():
    with TemporaryDirectory() as folder:
        checkpoint=Path(folder)/"brain-state.json"
        checkpoint.write_text('{"schema_version":"not-supported"}',encoding="utf-8")
        try:
            CognitiveBrain.load_state(checkpoint)
        except ValueError as exc:
            assert "unsupported cognitive checkpoint schema" in str(exc)
        else:
            raise AssertionError("invalid checkpoint was accepted")
