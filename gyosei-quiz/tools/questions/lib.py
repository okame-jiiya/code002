import json, os
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "app", "src", "main", "assets", "questions")

def Q(id, subject, topic, stem, choices, answer, explanation, sources, revision=None):
    assert len(choices) == 5, id
    assert 1 <= answer <= 5, id
    q = {
        "id": id, "subject": subject, "topic": topic, "stem": stem,
        "choices": [c[0] for c in choices],
        "answer": answer,
        "explanation": explanation,
        "choiceNotes": [c[1] for c in choices],
        "sources": sources,
    }
    if revision:
        q["revision"] = revision
    return q

def R(kind, law, effective, summary, before=None):
    r = {"kind": kind, "law": law, "effective": effective, "summary": summary}
    if before is not None:
        r["beforeAnswer"] = before
    return r

def shuffle(q):
    """正答が 1・2 番に偏らないよう、id ごとに決まった順で肢を並べ替える（本文中の「肢N」も付け替える）"""
    import random, re
    order = list(range(5))
    random.Random(q["id"]).shuffle(order)
    newpos = {old: new for new, old in enumerate(order)}
    fix = lambda t: re.sub(r"肢([1-5])", lambda m: "肢" + str(newpos[int(m.group(1)) - 1] + 1), t)
    q["choices"] = [q["choices"][i] for i in order]
    q["choiceNotes"] = [fix(q["choiceNotes"][i]) for i in order]
    q["answer"] = newpos[q["answer"] - 1] + 1
    q["explanation"] = fix(q["explanation"])
    if "revision" in q:
        r = q["revision"]
        r["summary"] = fix(r["summary"])
        if "beforeAnswer" in r:
            r["beforeAnswer"] = newpos[r["beforeAnswer"] - 1] + 1
    return q

def write(name, qs):
    qs = [shuffle(q) for q in qs]
    ids = [q["id"] for q in qs]
    assert len(ids) == len(set(ids))
    with open(os.path.join(OUT, name), "w") as f:
        json.dump({"source": "条文・判例をもとに作成（本試験の頻出論点）", "questions": qs}, f, ensure_ascii=False, indent=1)
        f.write("\n")
    print(name, len(qs))
