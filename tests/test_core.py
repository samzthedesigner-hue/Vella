from gaifia.core import Atom, InferenceEngine, Rule, Term, unify

def test_unification_is_typed_and_consistent():
    x=Term("x","person",True)
    y=Term("y","person",True)
    a=Atom("parent",(x,y))
    b=Atom("parent",(Term("Ada","person"),Term("Bo","person")))
    bindings=unify(a,b)
    assert bindings[x] == Term("Ada","person")
    assert bindings[y] == Term("Bo","person")
    assert unify(a,Atom("parent",(Term("Ada","city"),Term("Bo","person")))) is None

def test_goal_directed_rule_produces_justification():
    x=Term("x","person",True); y=Term("y","person",True); z=Term("z","person",True)
    facts={Atom("parent",(Term("Ada","person"),Term("Bo","person"))),
           Atom("parent",(Term("Bo","person"),Term("Cy","person")))}
    rule=Rule("grandparent-v1",(Atom("parent",(x,y)),Atom("parent",(y,z))),
              Atom("grandparent",(x,z)))
    engine=InferenceEngine(facts,[rule])
    result=engine.query(Atom("grandparent",(Term("Ada","person"),Term("Cy","person"))))
    assert result["status"] == "COMPLETE"
    assert "grandparent-v1" in result["proof"]

def test_inference_budget_is_explicit():
    x=Term("x","entity",True)
    engine=InferenceEngine((),[Rule("r",(Atom("missing",(x,)),),Atom("goal",(x,)))],max_firings=0)
    result=engine.query(Atom("goal",(Term("a"),)))
    assert result["status"] == "BUDGET_EXHAUSTED"
