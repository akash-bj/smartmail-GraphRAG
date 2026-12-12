"""Read-only Aura queries. The model supplies values and selects an intent, never a statement."""

from functools import lru_cache
import json
import os

from crewai.tools import tool
from neo4j import GraphDatabase, Query, READ_ACCESS


VECTOR = """
MATCH (seed:Email {messageId: $emailId})
WHERE seed.embedding IS NOT NULL
CALL db.index.vector.queryNodes('email_embedding_index', 6, seed.embedding)
YIELD node, score
WHERE node.messageId <> $emailId
RETURN node.messageId AS emailId, node.subject AS subject, left(node.body, 1200) AS excerpt, score
ORDER BY score DESC, emailId LIMIT 5
"""
HISTORY = """
MATCH (seed:Email {messageId: $emailId})<-[:SENT]-(sender:Person)-[:SENT]->(e:Email)
WHERE e <> seed AND (seed.receivedAt IS NULL OR e.receivedAt <= seed.receivedAt)
RETURN e.messageId AS emailId, e.subject AS subject, left(e.body, 1000) AS excerpt,
       sender.email AS sender, e.sentiment AS sentiment, toString(e.receivedAt) AS receivedAt
ORDER BY receivedAt IS NULL, receivedAt DESC, emailId LIMIT 5
"""
SHARED_TOPICS = """
MATCH (:Email {messageId: $emailId})-[:MENTIONS]->(t:Topic)<-[:MENTIONS]-(e:Email)
WHERE e.messageId <> $emailId
RETURN e.messageId AS emailId, e.subject AS subject, left(e.body, 1000) AS excerpt,
       collect(DISTINCT t.name) AS topics, toString(e.receivedAt) AS receivedAt
ORDER BY receivedAt IS NULL, receivedAt DESC, emailId LIMIT 12
"""
OPEN_TASKS = """
MATCH (seed:Email {messageId: $emailId}), (e:Email)-[:HAS_TASK]->(a:ActionItem)
WHERE toUpper(a.status) IN ['PENDING','IN_PROGRESS','OPEN']
  AND (e = seed OR EXISTS { MATCH (e)-[:MENTIONS]->(:Topic)<-[:MENTIONS]-(seed) }
       OR EXISTS { MATCH (seed)<-[:SENT]-(p:Person)-[:SENT]->(e) }
       OR EXISTS { MATCH (seed)<-[:SENT]-(p:Person)
                   WHERE toLower(a.assignee) IN [toLower(p.name), toLower(p.email)] })
RETURN e.messageId AS emailId, e.subject AS subject,
       collect(a {.taskId,.description,.assignee,.status,.dueDate}) AS tasks
ORDER BY emailId LIMIT 20
"""

# Every clause and projection below is application-owned. Keeping the selection separate
# from the projection makes all chat answers carry the same evidence identifiers.
THREAD_ANCHOR = """
MATCH (thread:Thread)<-[:IN_THREAD]-(e:Email)
WHERE ($thread IS NULL OR thread.threadId = $thread)
  AND ($emailId IS NULL OR EXISTS { MATCH (:Email {messageId: $emailId})-[:IN_THREAD]->(thread) })
  AND ($person IS NULL OR EXISTS {
       MATCH (thread)<-[:IN_THREAD]-(:Email)-[:SENT|SENT_TO]-(p:Person)
       WHERE toLower($person) IN [toLower(p.name), toLower(p.email)] })
  AND ($topic IS NULL OR EXISTS {
       MATCH (thread)<-[:IN_THREAD]-(:Email)-[:MENTIONS]->(t:Topic)
       WHERE t.key = toLower($topic) })
"""
EVIDENCE = """
RETURN e.messageId AS emailId, thread.threadId AS threadId, e.subject AS subject,
       left(e.body, 900) AS excerpt, toString(e.receivedAt) AS receivedAt, e.sentiment AS sentiment,
       [(e)<-[:SENT]-(p:Person) | p {.email,.name}] AS senders,
       [(e)-[:SENT_TO]->(p:Person) | p.email] AS recipients,
       [(e)-[:MENTIONS]->(t:Topic) | t.name] AS topics,
       [(e)-[:HAS_TASK]->(a:ActionItem) | a {.taskId,.description,.assignee,.status,.dueDate}] AS tasks,
       [(e)-[:REQUESTS]->(m:Meeting) | m {.proposedStart,.proposedEnd,.locationOrTopic,.participants}] AS meetings
ORDER BY e.receivedAt IS NULL, e.receivedAt DESC, emailId LIMIT $limit
"""
CHAT_QUERIES = {
    "thread_activity": THREAD_ANCHOR + EVIDENCE,
    "sender_history": THREAD_ANCHOR + """
      AND EXISTS { MATCH (e)<-[:SENT]-(p:Person)
                   WHERE $person IS NULL OR toLower($person) IN [toLower(p.name), toLower(p.email)] }
    """ + EVIDENCE,
    "task_details": THREAD_ANCHOR + " AND EXISTS { MATCH (e)-[:HAS_TASK]->(:ActionItem) }\n" + EVIDENCE,
    "meeting_details": THREAD_ANCHOR + " AND EXISTS { MATCH (e)-[:REQUESTS]->(:Meeting) }\n" + EVIDENCE,
}
APPROVED_READS = frozenset([VECTOR, HISTORY, SHARED_TOPICS, OPEN_TASKS, *CHAT_QUERIES.values()])


def guard_read_only(cypher: str) -> None:
    # Exact membership also excludes compound statements, comments, procedures,
    # and future write clauses that a list of forbidden keywords could miss.
    if cypher not in APPROVED_READS:
        raise ValueError("Only approved read-only Cypher statements are accepted.")


class GraphStore:
    def __init__(self, driver, database: str | None):
        self.driver = driver
        self.database = database

    @classmethod
    def from_env(cls):
        uri = os.getenv("NEO4J_URI")
        username = os.getenv("NEO4J_USERNAME")
        password = os.getenv("NEO4J_PASSWORD")
        driver = None
        if uri and username and password:
            driver = GraphDatabase.driver(uri, auth=(username, password), connection_timeout=3,
                                          connection_acquisition_timeout=5, max_transaction_retry_time=3)
        return cls(driver, os.getenv("NEO4J_DATABASE") or None)

    def connected(self) -> bool:
        if self.driver is None:
            return False
        try:
            with self.driver.session(database=self.database, default_access_mode=READ_ACCESS) as session:
                session.run(Query("RETURN 1", timeout=3)).consume()
            return True
        except Exception:
            return False

    def close(self):
        if self.driver is not None:
            self.driver.close()

    def read(self, cypher: str, parameters: dict) -> list[dict]:
        guard_read_only(cypher)
        if self.driver is None:
            raise ConnectionError("Neo4j is not configured.")
        with self.driver.session(database=self.database, default_access_mode=READ_ACCESS) as session:
            return session.run(Query(cypher, timeout=8), parameters).data()


def email_context_tool(store: GraphStore, email_id: str, include_vector: bool, include_graph: bool):
    """The researcher can only inspect the current request's message and retrieval mode."""
    @lru_cache(maxsize=1)
    def lookup() -> dict:
        queries = {"similar": VECTOR} if include_vector else {}
        if include_graph:
            queries.update(senderHistory=HISTORY, sharedTopics=SHARED_TOPICS, openTasks=OPEN_TASKS)
        return {section: store.read(query, {"emailId": email_id}) for section, query in queries.items()}

    @tool("read_email_context")
    def read_email_context() -> str:
        """Return the stored evidence for the incoming email, grouped by source, with exact IDs."""
        return json.dumps(lookup(), ensure_ascii=False)

    return read_email_context, lookup
