from contextlib import asynccontextmanager
import logging

from fastapi import FastAPI, HTTPException, Request

from tasks import ChatRequest, ChatResponse, ReplyRequest, ReplyResponse, answer_question, generate_reply
from tools import GraphStore


@asynccontextmanager
async def lifespan(app):
    store = GraphStore.from_env()
    app.state.graph = store
    try:
        yield
    finally:
        store.close()


app = FastAPI(title="GraphSCRIBE agent service", lifespan=lifespan)
log = logging.getLogger(__name__)


@app.get("/health")
def health(request: Request):
    connected = request.app.state.graph.connected()
    return {"status": "ok" if connected else "degraded", "neo4j": connected}


def pipeline(function, payload, store):
    try:
        return function(payload, store)
    except Exception as exc:
        # Provider errors can contain message bodies or connection details.
        log.warning("%s failed (%s)", function.__name__, type(exc).__name__)
        raise HTTPException(503, "Mailbox graph or language model unavailable, or invalid model output.") from None


@app.post("/agents/reply", response_model=ReplyResponse)
def reply(payload: ReplyRequest, request: Request):
    return pipeline(generate_reply, payload, request.app.state.graph)


@app.post("/agents/chat", response_model=ChatResponse)
def chat(payload: ChatRequest, request: Request):
    return pipeline(answer_question, payload, request.app.state.graph)
