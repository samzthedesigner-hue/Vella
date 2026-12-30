import json
from pathlib import Path
from gaifia.learning import induce, run_learning

MANIFEST = json.loads(Path("curriculum/first_training_pilot.json").read_text())

def test_each_concept_learns_and_passes_heldout():
    for concept in MANIFEST["concepts"]:
        candidate, _, _ = induce(concept)
        assert candidate.promoted
        assert candidate.train_correct == candidate.train_total
        assert candidate.heldout_correct == candidate.heldout_total

def test_full_pilot_reports_transfer_and_provenance():
    report = run_learning(MANIFEST, {"episodes":3,"steps":500000,"candidates":10000,"records":10000,"wall_seconds":240})
    assert report["episodes_completed"] == 3
    assert report["all_heldout_passed"]
    assert report["heldout_accuracy"] == 1.0
    assert report["promoted_concepts"] == 3
    assert all(row["provenance"].startswith("curriculum:") for row in report["observations"])

def test_no_training_record_is_mislabeled_as_heldout():
    report = run_learning(MANIFEST, {"episodes":3,"steps":500000,"candidates":10000,"records":10000,"wall_seconds":240})
    assert {row["split"] for row in report["observations"]} == {"train","heldout"}
