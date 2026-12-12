import json
from unittest.mock import MagicMock

import pytest
from fastapi.testclient import TestClient

import agents
import main
import tasks
from crewai import BaseLLM
from pydantic import Field
from tools import CHAT_QUERIES, HISTORY, OPEN_TASKS, SHARED_TOPICS, VECTOR, GraphStore, guard_read_only


class ScriptedLLM(BaseLLM):
    """Exercise real Agent/Task/Crew orchestration, replacing only the provider call."""
    responses: list[str] = Field(default_factory=list)
    requests: list[str] = Field(default_factory=list)

    def call(self, messages, **kwargs):
        self.requests.append(str(messages))
        return "Final Answer: " + self.responses.pop(0)


@pytest.fixture
def api(monkeypatch, tmp_path):
    graph = MagicMock(spec=GraphStore)
    graph.connected.return_value = True
    graph.read.return_value = []
    monkeypatch.setenv("CREWAI_STORAGE_DIR", str(tmp_path))
    monkeypatch.setattr(GraphStore, "from_env", lambda: graph)
    llm = ScriptedLLM(model="scripted")
    monkeypatch.setattr(tasks, "configured_llm", lambda: llm)
    with TestClient(main.app) as client:
        yield client, graph, llm


def reply_input(mode="graphrag", **fields):
    return {"email": {"messageId": "m1", "subject": "Project", "body": "Can you review?",
                      "sentiment": -1, **fields}, "mode": mode,
            "context": {"contextText": "[m0] Initial draft", "citations": {"emailIds": ["m0", "m1"]}}}


def scripted_reply(ids, task_ids=(), final="I will review the draft."):
    return [
        json.dumps({"intent": "reply", "sentiment": -1, "entities": ["Project"]}),
        "The incoming mail requests a review.",
        "I'll look at the draft.",
        json.dumps({"critiqueNotes": "Acknowledged the concern and checked the task.",
                    "finalReply": final, "muteReason": None,
                    "citations": {"emailIds": ids, "taskIds": list(task_ids)}}),
    ]


def test_reply_runs_four_agents_and_returns_verified_graph_citations(api):
    client, graph, llm = api
    graph.read.side_effect = lambda cypher, params: (
        [{"emailId": "m2", "tasks": [{"taskId": "m2#0", "description": "Review draft"}]}]
        if cypher == OPEN_TASKS else [])
    llm.responses.extend(scripted_reply(["m1", "m2"], ["m2#0"]))
    response = client.post("/agents/reply", json={**reply_input(), "benchmark": True})
    assert response.status_code == 200, response.text
    payload = response.json()
    assert payload["agentTrace"] == [agents.TRIAGE, agents.RESEARCH, agents.DRAFT, agents.CRITIC]
    diagnostics = payload["diagnostics"]
    assert diagnostics["intent"] == "reply"
    assert set(diagnostics["stepMs"]) == set(payload["agentTrace"])
    assert all(ms >= 0 for ms in diagnostics["stepMs"].values())
    assert diagnostics["retrieved"]["openTasks"][0]["emailId"] == "m2"
    assert payload["draftV1"] == "I'll look at the draft."
    assert payload["finalReply"] == "I will review the draft."
    assert payload["citations"]["taskIds"] == ["m2#0"]
    assert payload["muted"] is False and payload["muteReason"] is None
    assert {call.args[0] for call in graph.read.call_args_list} == {HISTORY, SHARED_TOPICS, OPEN_TASKS}
    assert all(call.args[1] == {"emailId": "m1"} for call in graph.read.call_args_list)
    assert "empathetic and formal" in llm.requests[-1]
    assert "m2#0" in llm.requests[-1]


def test_flat_mode_uses_only_vector_evidence(api):
    client, graph, llm = api
    llm.responses.extend(scripted_reply(["m1", "m0"]))
    assert client.post("/agents/reply", json=reply_input("flatrag")).status_code == 200
    graph.read.assert_not_called()
    llm.responses.extend(scripted_reply(["m1", "v1"]))
    graph.read.return_value = [{"emailId": "v1", "subject": "Similar"}]
    payload = reply_input("flatrag")
    del payload["context"]
    assert client.post("/agents/reply", json=payload).status_code == 200
    graph.read.assert_called_once_with(VECTOR, {"emailId": "m1"})


@pytest.mark.parametrize("fields, reason", [({"category": "SPAM"}, "SPAM"),
                                            ({"subject": "FYI", "body": "All clear."}, "FYI_ONLY"),
                                            ({"body": "No action is required."}, "FYI_ONLY")])
def test_explicit_mute_skips_graph_and_model(api, fields, reason):
    client, graph, llm = api
    payload = client.post("/agents/reply", json=reply_input(**fields)).json()
    assert payload["muted"] and payload["muteReason"] == reason
    assert payload["draftV1"] == payload["finalReply"] == ""
    graph.read.assert_not_called()
    assert not llm.requests


def test_triage_implicit_fyi_skips_drafting(api):
    client, graph, llm = api
    llm.responses.append(json.dumps({"intent": "fyi_only", "sentiment": 0, "entities": []}))
    payload = client.post("/agents/reply", json=reply_input(body="The report was published.")).json()
    assert payload["muted"] and payload["agentTrace"] == [agents.TRIAGE]
    graph.read.assert_not_called()


def test_fyi_with_request_and_unknown_citations(api):
    client, graph, llm = api
    llm.responses.extend(scripted_reply(["fabricated"]))
    response = client.post("/agents/reply", json=reply_input("flatrag", subject="FYI", body="Please review."))
    assert response.status_code == 503
    assert llm.responses == []


def test_chat_generates_bound_query_and_cites_tool_rows(api):
    client, graph, llm = api
    name = "Ada O'Neill"
    llm.responses.extend([json.dumps({"intent": "task_details", "person": name}),
                          json.dumps({"answer": "The review is pending.", "citations":
                                    {"emailIds": ["m2"], "taskIds": ["m2#0"]}})])
    graph.read.return_value = [{"emailId": "m2", "tasks": [{"taskId": "m2#0", "status": "PENDING"}]}]
    response = client.post("/agents/chat", json={"question": f"Which task is pending for {name}?"})
    assert response.status_code == 200, response.text
    payload = response.json()
    assert name not in payload["cypher"] and payload["parameters"]["person"] == name
    assert payload["cypher"] == CHAT_QUERIES["task_details"]
    assert payload["citations"]["taskIds"] == ["m2#0"]
    graph.read.assert_called_once_with(payload["cypher"], payload["parameters"])


def test_empty_or_unsupported_chat_cannot_invent_an_answer(api):
    client, graph, llm = api
    llm.responses.append('{"intent":"thread_activity","thread":"absent"}')
    payload = client.post("/agents/chat", json={"question": "What happened in thread absent?"}).json()
    assert payload["citations"]["emailIds"] == [] and "No matching" in payload["answer"]
    llm.responses.append('{"intent":"unsupported"}')
    graph.reset_mock()
    assert client.post("/agents/chat", json={"question": "Remove all topics."}).json()["cypher"] is None
    graph.read.assert_not_called()


@pytest.mark.parametrize("statement", ["CREATE (e)", "MERGE (t)", "MATCH (e) SET e.i=0",
    "MATCH (m) DELETE m", "MATCH (m) DETACH DELETE m", "DROP INDEX i", VECTOR + "; CREATE (x)",
    "CALL apoc.cypher.doIt($q,{})", "MATCH (p) REMOVE p.secret RETURN p", "cReAtE (x)", "LOAD CSV FROM $url"])
def test_cypher_guard_rejects_unapproved_input_before_driver(statement):
    driver = MagicMock()
    with pytest.raises(ValueError):
        GraphStore(driver, "neo4j").read(statement, {})
    driver.session.assert_not_called()


def test_graph_uses_read_access_bound_values_and_selected_database():
    from neo4j import READ_ACCESS
    driver = MagicMock()
    store = GraphStore(driver, "mail")
    session = driver.session.return_value.__enter__.return_value
    session.run.return_value.data.return_value = [{"emailId": "m2"}]
    params = {"emailId": "quote' and comment"}
    assert store.read(HISTORY, params) == [{"emailId": "m2"}]
    driver.session.assert_called_once_with(database="mail", default_access_mode=READ_ACCESS)
    query, bound = session.run.call_args.args
    assert str(query) == HISTORY and bound == params and params["emailId"] not in str(query)
    for query in [VECTOR, HISTORY, SHARED_TOPICS, OPEN_TASKS, *CHAT_QUERIES.values()]:
        guard_read_only(query)


def test_health_validation_and_provider_unavailable(api, monkeypatch):
    client, graph, llm = api
    assert client.get("/health").json() == {"status": "ok", "neo4j": True}
    graph.connected.return_value = False
    assert client.get("/health").json() == {"status": "degraded", "neo4j": False}
    assert client.post("/agents/chat", json={"question": "  "}).status_code == 422
    assert client.post("/agents/reply", json=reply_input("bogus")).status_code == 422
    assert client.post("/agents/reply", json=reply_input(sentiment=3)).status_code == 422
    monkeypatch.setattr(tasks, "configured_llm", MagicMock(side_effect=RuntimeError("private detail")))
    response = client.post("/agents/reply", json=reply_input())
    assert response.status_code == 503 and "private detail" not in response.text


def test_provider_uses_exact_model_and_compatible_endpoint(monkeypatch):
    for name in ["OPENAI_API_KEY", "CHAT_API_KEY", "LLM_API_KEY"]:
        monkeypatch.delenv(name, raising=False)
    monkeypatch.setenv("NVIDIA_API_KEY", "unit-test")
    monkeypatch.setenv("LLM_MODEL", "vendor/model")
    monkeypatch.setenv("LLM_BASE_URL", "http://127.0.0.1:10001/v1")
    provider = agents.configured_llm()
    assert provider.model == "vendor/model"
    assert str(provider._get_sync_client().base_url).rstrip("/") == "http://127.0.0.1:10001/v1"
