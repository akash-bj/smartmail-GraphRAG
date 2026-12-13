"""Regenerate GraphSCRIBE's synthetic inbox and its reference QA from shared case facts.

Run with Python 3.10+. Each expected_answer is a list of the rows returned by
expected_cypher using parameters. Evidence IDs refer to rows in the CSV.
"""
import csv
import json
from dataclasses import dataclass
from datetime import datetime, timedelta, timezone
from pathlib import Path
from textwrap import dedent

OUT = Path(__file__).resolve().parent
FIELDS = ("message_id", "thread_id", "sender_name", "sender_email", "recipient_emails",
          "subject", "body", "timestamp")
PROJECTS = ("Q2 Report", "API Migration", "Client Renewal", "Pilot Handoff")
CODES = ("q2", "api", "renewal", "pilot")
LEADS = ("Maya Chen", "Theo Bell", "Nora Iqbal", "Tomas Varga")
SPECIALISTS = (
    ("Ruth Okafor", "Ada Ruiz", "Leo Singh"),
    ("Eli Park", "Devika Rao", "Yuki Sato"),
    ("Inez Costa", "Owen Shaw", "Sofia Marin"),
    ("Alice Mensah", "Jonas Berg", "Priya Das"),
)

# Each case has four linked workstreams. The observation and agreed action
# supply actual case-specific evidence, independent of the prose templates.
CASES = (
    ("Northline Rail", "Amara Cole", (
        ("East Yard", "Seven late scans shifted freight revenue into July", "reconcile the East Yard waybills"),
        ("manifest replay", "The duplicate manifest contains the same wagon twice", "publish a deduplicated replay"),
        ("depot rider", "The draft rider excludes the East Yard depot", "initial the revised depot rider"),
        ("night dispatch", "Night dispatch still uses the paper fallback log", "deliver the night-shift handover sheet"))),
    ("Juniper Health", "Walter Kim", (
        ("clinic denominator", "Two satellite clinics share one billing code", "sign the clinic count reconciliation"),
        ("consent feed", "Withdrawn consent is reaching the test feed a day late", "attach the consent replay receipt"),
        ("privacy schedule", "Legal requested a separate retention schedule", "return the signed retention schedule"),
        ("clinic training", "The weekend nurse group missed the walk-through", "circulate the weekend training roster"))),
    ("Harbor Foods", "Lucia Moreno", (
        ("cold storage", "The June ledger mixes pallet days and freezer hours", "approve the freezer-hour conversion"),
        ("lot tracing", "The lot endpoint drops leading zeroes on box labels", "send three padded sample labels"),
        ("seasonal band", "Harvest volume moved the account into a new price band", "confirm the seasonal rate band"),
        ("recall drill", "The afternoon recall drill reached nine of twelve depots", "publish the depot call tree"))),
    ("Flint Energy", "Anders Lund", (
        ("meter reset", "A meter reset understates the Riverside export total", "certify the corrected meter reading"),
        ("gateway clock", "One Riverside gateway stamps samples in local time", "export a UTC gateway trace"),
        ("tariff appendix", "The new tariff starts midway through the renewal term", "approve the split-rate appendix"),
        ("control room", "The on-call binder still lists the retired duty phone", "replace the duty call sheet"))),
    ("Oriole Press", "Tessa Grant", (
        ("print returns", "Returns from the western distributor arrived after close", "post the distributor credit memo"),
        ("edition codes", "Weekend editions reuse the weekday product identifier", "supply the edition alias table"),
        ("rights window", "Audio rights expire before the print agreement", "countersign the audio rights addendum"),
        ("desk handover", "The Sunday desk routes corrections to the old queue", "move the Sunday correction queue"))),
    ("Lumen Water", "Kofi Boateng", (
        ("valve stock", "The warehouse counted repaired valves as new inventory", "verify the repaired valve count"),
        ("pressure stream", "Site twelve reports kilopascals instead of bar", "upload the pressure unit mapping"),
        ("service zones", "Three annexed sites sit outside the current service map", "stamp the revised zone map"),
        ("field rotations", "Only one technician has tested the offline worksheet", "file the offline worksheet trial"))),
    ("Cedar Transit", "Sana Mir", (
        ("fare clearing", "Two holiday batches are absent from the fare journal", "match the holiday batches to deposits"),
        ("tap retry", "An offline reader replays taps out of sequence", "provide the reader replay trace"),
        ("fleet option", "The new fleet option requires a second approval", "record the fleet option approval"),
        ("route cutover", "The route desk uses the old escalation number", "replace the route escalation card"))),
    ("Morrow Glass", "Felix Hart", (
        ("kiln yield", "One kiln run was counted in both shifts", "verify the counter on kiln three"),
        ("batch genealogy", "The test feed omits the parent batch reference", "supply a parent-child batch sample"),
        ("energy clause", "The energy surcharge needs a quarterly ceiling", "ratify the quarterly surcharge cap"),
        ("shift release", "The swing shift has no release checklist at its station", "place the checklist at the swing station"))),
)


def address(name, domain="kinfield.example"):
    return name.lower().replace(" ", ".") + "@" + domain


def iso(value):
    return value.isoformat(timespec="seconds").replace("+00:00", "Z")


@dataclass(frozen=True)
class Task:
    assignee: str
    due: str
    status: str
    description: str


@dataclass(frozen=True)
class Meeting:
    start: datetime
    end: datetime
    location: str
    participants: tuple


@dataclass(frozen=True)
class Mail:
    mid: str
    tid: str
    name: str
    sender: str
    to: tuple
    subject: str
    body: str
    sent: datetime
    sentiment: int = 0
    topics: tuple = ()
    task: Task | None = None
    meeting: Meeting | None = None

    def row(self):
        return (self.mid, self.tid, self.name, self.sender, ", ".join(self.to),
                self.subject, self.body, iso(self.sent))


def thread(account, project):
    company, customer, cases = CASES[account]
    topic = PROJECTS[project]
    detail, observation, next_step = cases[project]
    slug = company.split()[0].lower()
    client = address(customer, slug + ".client.example")
    lead = LEADS[account % len(LEADS)]
    specialist = SPECIALISTS[project][account % 3]
    assignee = customer if (account + project) % 2 == 0 else specialist
    task = Task(client if assignee == customer else address(specialist),
                f"2026-07-{14 + account + (0, 2, 3, 5 + account % 3)[project]:02d}",
                "COMPLETED" if (account + project) % 5 == 4 else "PENDING", next_step)
    related = PROJECTS[(project + (1 if account % 2 == 0 else 3)) % 4]
    tid = f"{slug}-{CODES[project]}"
    subject = f"{company} / {topic} / {detail}"
    start = datetime(2026, 7, 1 + account, 8 + project, 7 * project, tzinfo=timezone.utc)
    mails = []

    def send(name, recipients, body, *, sentiment=0, topics=(topic,), task=None, meeting=None,
             subject_line=None):
        n = len(mails)
        sender = client if name == customer else address(name)
        to = tuple(dict.fromkeys(client if p == customer else address(p) for p in recipients))
        mail = Mail(f"{tid}-{n + 1:02d}", tid, name, sender, to, subject_line or
                    (("Re: " if n else "") + subject), body, start + timedelta(hours=13 * n),
                    sentiment, topics, task, meeting)
        mails.append(mail)
        return mail

    openings = (
        f"{customer.split()[0]},\n\nThe June close file is ready for your review. {observation}. "
        f"The reconciliation note is on the last tab, under {detail}.",
        f"Morning {customer.split()[0]},\n\nHere is what the staging replay shows. {observation}. "
        f"We isolated the case in the {detail} fixture so engineering can reproduce it.",
        f"{customer.split()[0]},\n\nOur contract desk compared the redline with the order form. "
        f"{observation}. The margin note headed “{detail}” gives the exact change.",
        f"Hi team,\n\nI sat with the operators during the changeover. {observation}. "
        f"I recorded the handoff under {detail} in the shift book.",
    )
    send(lead, (customer, specialist), openings[project] + "\n\n" + lead.split()[0])
    tone = (-1, 1, 0)[(account + 2 * project) % 3]
    feedback = {
        -1: ("I'm disappointed we found this so late.",
             "This is blocking our internal sign-off.", "The present version is unacceptable."),
        0: ("I've logged the finding for our review.", "The note matches our working copy.",
            "That is the version we have on file."),
        1: ("Thanks for catching this early.", "I'm pleased with the care the team took here.",
            "This is helpful and gives us confidence in the review."),
    }[tone][(account + project) % 3]
    send(customer, (lead, specialist),
         f"{lead.split()[0]},\n\n{feedback} Our copy of the {detail} entry reads "
         f"“{observation}.” I'll keep this thread with our {topic} records.\n\n{customer}",
         sentiment=tone)
    owner_line = f"{assignee} ({task.assignee})"
    task_note = (f"Please {next_step} by {task.due}. This item is still pending."
                 if task.status == "PENDING" else
                 f"The assigned item was to {next_step}, due {task.due}. I've checked the receipt "
                 "and marked the item completed.")
    send(lead, (assignee, specialist if assignee == customer else customer),
         f"Following up on the {detail} discussion.\n\nOwner: {owner_line}. {task_note}\n\n{lead}",
         task=task)
    send(specialist, (lead, customer),
         f"One dependency for {topic} is {related}. I referenced this {detail} thread in the "
         f"{related} handover so both teams are working from the same finding. "
         f"The source note still reads “{observation}.”\n\n{specialist}", topics=(topic, related))
    if project < 2:
        # Even-numbered account offsets get an overlapping report and migration meeting.
        base = datetime(2026, 7, 20 + account, 13, tzinfo=timezone.utc)
        offset = 0 if project == 0 else ((20 + 2 * account) if account % 2 == 0 else (60 + 3 * account))
        organizer = lead if project == 0 else specialist
        guests = (customer, specialist if project == 0 else lead)
        guest_emails = (client, address(guests[1]))
        begins = base + timedelta(minutes=offset)
        meeting = Meeting(begins, begins + timedelta(minutes=45 if project == 0 else 30),
                          f"{slug.title()} room {2 + project}", (address(organizer), *guest_emails))
        def stamp(value):
            return value.strftime("%Y%m%dT%H%M%SZ")
        calendar = "\n".join((
            "BEGIN:VCALENDAR", "VERSION:2.0", "PRODID:-//Kinfield//Scheduling//EN",
            "METHOD:REQUEST", "BEGIN:VEVENT", f"UID:{tid}@kinfield.example",
            f"DTSTAMP:{stamp(start + timedelta(hours=52))}", f"DTSTART:{stamp(meeting.start)}",
            f"DTEND:{stamp(meeting.end)}", f"ORGANIZER:mailto:{address(organizer)}",
            *(f"ATTENDEE:mailto:{email}" for email in guest_emails),
            f"SUMMARY:{topic}", f"LOCATION:{meeting.location}", "END:VEVENT", "END:VCALENDAR"))
        send(organizer, guests, calendar, meeting=meeting, subject_line=f"Invitation: {subject}")
    else:
        send(customer, (lead, specialist),
             f"Thank you, {specialist.split()[0]}. I'm pleased both teams have the same evidence "
             f"for {detail}. The explanation will help our director understand the {topic} decision."
             f"\n\n{customer.split()[0]}", sentiment=1)
    return mails


def bulk_mail(i, notifications):
    company, customer, _ = CASES[i % len(CASES)]
    lead = LEADS[i % len(LEADS)]
    stamp = datetime(2026, 7, 1, 6, tzinfo=timezone.utc) + timedelta(hours=17 * i)
    if notifications:
        system, topic = (("Archive Monitor", "snapshot verified"), ("Build Desk", "staging replay finished"),
                         ("Ledger Robot", "statement export ready"), ("Status Desk", "uptime digest"))[i % 4]
        sender, tid = address("no-reply", system.split()[0].lower() + ".systems.example"), f"digest-{i % 4}"
        subject = f"Automated notification | {topic} | {company}"
        body = (f"This is an automated notification for {lead}. Job KF-{723 + i} finished at "
                f"{iso(stamp)} for {company}. Result: {topic}. No action is required.")
        return Mail(f"notice-{i + 1:02d}", tid, system, sender, (address(lead),), subject, body, stamp)
    brand, offer = (("Prize Desk", "Claim your prize"), ("Reward Vault", "You have won a gift card"),
                    ("Coupon Club", "Claim your prize today"), ("Spin Rewards", "You have won our jackpot"))[i % 4]
    sender = address("offers", brand.split()[0].lower() + ".promo.example")
    return Mail(f"promo-{i + 1:02d}", f"offer-{i + 1:02d}", brand, sender,
                (address(lead),), f"{offer}! Voucher KF{i + 800}",
                f"Congratulations! {offer}! Redeem your exclusive bonus with code WIN{i + 800} "
                "before midnight. No purchase necessary. Unsubscribe from promotional mail at any time.", stamp)


def benchmark(portfolios):
    qa = []

    def add(question, cypher, params, answers, evidence):
        assert answers and evidence, question
        qa.append({"id": f"Q{len(qa) + 1:02d}", "question": question,
                   "expected_answer": answers, "expected_cypher": dedent(cypher).strip(),
                   "parameters": params, "evidence_message_ids": sorted({m.mid for m in evidence})})

    pairs = []
    for report, *_ in portfolios:
        feedback, assigned = report[1], report[2]
        if feedback.sentiment < 0 and assigned.task.status == "PENDING" and assigned.task.assignee == feedback.sender:
            pairs.append((feedback, assigned))
    add("Which client contacts sent negative feedback on a Q2 Report thread and still own a pending task later assigned on that thread?",
        """
        MATCH (p:Person)-[:SENT]->(f:Email)-[:IN_THREAD]->(t:Thread)<-[:IN_THREAD]-(a:Email)-[:HAS_TASK]->(x:ActionItem)
        MATCH (f)-[:MENTIONS]->(topic:Topic)
        WHERE p.email ENDS WITH '.client.example' AND f.subject CONTAINS '/ Q2 Report /'
          AND toLower(topic.name) = 'q2 report' AND f.sentiment = -1 AND a.receivedAt > f.receivedAt
          AND toUpper(x.status) = 'PENDING' AND toLower(x.assignee) = p.email
        RETURN DISTINCT p.email AS client ORDER BY client
        """, {}, sorted(({"client": f.sender} for f, _ in pairs), key=lambda row: row["client"]),
        [m for pair in pairs for m in pair])

    pairs = [(report[4], api[4]) for report, api, *_ in portfolios
             if api[4].meeting.start < report[4].meeting.end]
    add("Which client contacts received overlapping Q2 Report and API Migration invites they were expected to attend?",
        """
        MATCH (a:Meeting)<-[:REQUESTS]-(r:Email)-[:SENT_TO]->(p:Person)<-[:SENT_TO]-(e:Email)-[:REQUESTS]->(b:Meeting)
        WHERE r.subject CONTAINS '/ Q2 Report /' AND e.subject CONTAINS '/ API Migration /'
          AND p.email ENDS WITH '.client.example' AND p.email IN a.participants AND p.email IN b.participants
          AND datetime(a.proposedStart) < datetime(b.proposedEnd) AND datetime(b.proposedStart) < datetime(a.proposedEnd)
        RETURN DISTINCT p.email AS client ORDER BY client
        """, {}, sorted(({"client": a.to[0]} for a, _ in pairs), key=lambda row: row["client"]),
        [m for pair in pairs for m in pair])

    pairs = [(r[1], r[4]) for _, _, r, _ in portfolios if r[1].sentiment < 0 < r[4].sentiment]
    add("Which clients went from a negative to a positive email in the same Client Renewal conversation?",
        """
        MATCH (p:Person)-[:SENT]->(f:Email)-[:IN_THREAD]->(t:Thread)<-[:IN_THREAD]-(g:Email)<-[:SENT]-(p)
        WHERE p.email ENDS WITH '.client.example' AND f.subject CONTAINS '/ Client Renewal /'
          AND f.sentiment = -1 AND g.sentiment = 1 AND f.receivedAt < g.receivedAt
        RETURN DISTINCT p.email AS client ORDER BY client
        """, {}, sorted(({"client": f.sender} for f, _ in pairs), key=lambda row: row["client"]),
        [m for pair in pairs for m in pair])

    for i, (report, api, renewal, pilot) in enumerate(portfolios):
        company, name, _ = CASES[i]
        customer, lead = report[1].sender, report[0].sender
        if i in (0, 3, 6):
            add(f"Who owned the API Migration action after {name}'s feedback, and what was its due date?",
                """
                MATCH (:Person {email:$client})-[:SENT]->(f:Email)-[:IN_THREAD]->(:Thread)<-[:IN_THREAD]-(e:Email)-[:HAS_TASK]->(a:ActionItem)
                WHERE f.subject CONTAINS '/ API Migration /' AND e.receivedAt > f.receivedAt
                RETURN DISTINCT a.assignee AS owner, a.dueDate AS dueDate
                """, {"client": customer}, [{"owner": api[2].task.assignee, "dueDate": api[2].task.due}], [api[1], api[2]])
        if i in (1, 4, 7):
            specialist = report[3].sender
            add(f"Besides {report[0].name}, which recipient of {name}'s Q2 Report feedback subsequently wrote back in that thread?",
                """
                MATCH (:Person {email:$client})-[:SENT]->(f:Email)-[:SENT_TO]->(p:Person)-[:SENT]->(r:Email)
                MATCH (f)-[:IN_THREAD]->(:Thread)<-[:IN_THREAD]-(r)
                WHERE f.subject CONTAINS '/ Q2 Report /' AND r.receivedAt > f.receivedAt AND p.email <> $lead
                RETURN DISTINCT p.email AS correspondent
                """, {"client": customer, "lead": lead}, [{"correspondent": specialist}], [report[1], report[3]])
        if i in (2, 5, 7):
            add(f"Of Q2 Report, API Migration and Pilot Handoff, which project did {renewal[3].name} link to {company}'s Client Renewal in their reply to {name}?",
                """
                MATCH (:Person {email:$author})-[:SENT]->(e:Email)-[:SENT_TO]->(:Person {email:$client})
                MATCH (e)-[:MENTIONS]->(p:Topic)
                WHERE e.subject CONTAINS '/ Client Renewal /' AND toLower(p.name) IN ['q2 report','api migration','pilot handoff']
                RETURN DISTINCT toLower(p.name) AS dependency
                """, {"author": renewal[3].sender, "client": customer},
                [{"dependency": renewal[3].topics[1].lower()}], [renewal[0], renewal[3]])
        if i in (0, 2, 5):
            invite = report[4]
            add(f"Who proposed {name}'s Q2 Report review, in which room, and at what UTC start time?",
                """
                MATCH (p:Person)-[:SENT]->(e:Email)-[:REQUESTS]->(m:Meeting)
                MATCH (e)-[:SENT_TO]->(:Person {email:$client})
                WHERE e.subject CONTAINS '/ Q2 Report /' AND $client IN m.participants
                RETURN p.name AS organizer, m.locationOrTopic AS room, m.proposedStart AS startsAt
                """, {"client": customer},
                [{"organizer": invite.name, "room": invite.meeting.location, "startsAt": iso(invite.meeting.start)}],
                [report[0], invite])
        if i in (0, 3, 7):
            first, second = report[4], api[4]
            gap = int((second.meeting.start - first.meeting.end).total_seconds() // 60)
            add(f"For {name}, how many minutes separate the end of the Q2 Report review from the start of the API Migration review? Use a negative value for overlap.",
                """
                MATCH (a:Meeting)<-[:REQUESTS]-(f:Email)-[:SENT_TO]->(:Person {email:$client})<-[:SENT_TO]-(g:Email)-[:REQUESTS]->(b:Meeting)
                WHERE f.subject CONTAINS '/ Q2 Report /' AND g.subject CONTAINS '/ API Migration /'
                RETURN duration.inSeconds(datetime(a.proposedEnd),datetime(b.proposedStart)).seconds / 60 AS gapMinutes
                """, {"client": customer}, [{"gapMinutes": gap}], [first, second])
        if i in (1, 3, 6):
            add(f"Who assigned the action on the Client Renewal thread that {name} replied to, and what status was recorded for it?",
                """
                MATCH (:Person {email:$client})-[:SENT]->(f:Email)-[:IN_THREAD]->(:Thread)<-[:IN_THREAD]-(e:Email)-[:HAS_TASK]->(a:ActionItem)
                MATCH (p:Person)-[:SENT]->(e)
                WHERE f.subject CONTAINS '/ Client Renewal /'
                RETURN DISTINCT p.name AS assignedBy, toUpper(a.status) AS status
                """, {"client": customer}, [{"assignedBy": renewal[2].name, "status": renewal[2].task.status}],
                [renewal[1], renewal[2]])
        if i in (0, 2, 5):
            tasks = [t for t in portfolios[i] if t[2].task.status == "PENDING" and t[2].task.assignee == customer]
            add(f"Which project threads in which {name} sent feedback also assigned them an outstanding action? Return each thread's ID.",
                """
                MATCH (p:Person {email:$client})-[:SENT]->(:Email)-[:IN_THREAD]->(t:Thread)<-[:IN_THREAD]-(e:Email)-[:HAS_TASK]->(a:ActionItem)
                WHERE toLower(a.assignee) = p.email AND toUpper(a.status) = 'PENDING'
                RETURN DISTINCT t.threadId AS threadId ORDER BY threadId
                """, {"client": customer}, [{"threadId": tid} for tid in sorted(t[0].tid for t in tasks)],
                [m for t in tasks for m in (t[1], t[2])])
        if i in (1, 4, 6):
            overlap = set(renewal[1].to) & {m.sender for m in pilot}
            add(f"Which Kinfield correspondents received {name}'s Client Renewal feedback and also wrote to {name} in the Pilot Handoff thread?",
                """
                MATCH (c:Person {email:$client})-[:SENT]->(f:Email)-[:SENT_TO]->(p:Person)-[:SENT]->(g:Email)-[:SENT_TO]->(c)
                WHERE f.subject CONTAINS '/ Client Renewal /' AND g.subject CONTAINS '/ Pilot Handoff /'
                RETURN DISTINCT p.email AS colleague ORDER BY colleague
                """, {"client": customer}, [{"colleague": email} for email in sorted(overlap)],
                [renewal[1], *(m for m in pilot if m.sender in overlap and customer in m.to)])
        if i in (2, 4, 5):
            first, second = renewal[2], pilot[2]
            delta = (datetime.fromisoformat(second.task.due) - datetime.fromisoformat(first.task.due)).days
            add(f"Compare the Client Renewal and Pilot Handoff tasks on threads {name} participated in. When is the pilot task due, and how many days after the renewal task is that?",
                """
                MATCH (p:Person {email:$client})-[:SENT]->(u:Email)-[:IN_THREAD]->(:Thread)<-[:IN_THREAD]-(e:Email)-[:HAS_TASK]->(a:ActionItem)
                MATCH (p)-[:SENT]->(v:Email)-[:IN_THREAD]->(:Thread)<-[:IN_THREAD]-(f:Email)-[:HAS_TASK]->(b:ActionItem)
                WHERE u.subject CONTAINS '/ Client Renewal /' AND v.subject CONTAINS '/ Pilot Handoff /'
                RETURN DISTINCT b.dueDate AS pilotDue, duration.inDays(date(a.dueDate),date(b.dueDate)).days AS daysLater
                """, {"client": customer}, [{"pilotDue": second.task.due, "daysLater": delta}],
                [renewal[1], first, pilot[1], second])
    return qa


def build():
    portfolios = [[thread(i, p) for p in range(len(PROJECTS))] for i in range(len(CASES))]
    emails = [m for portfolio in portfolios for conversation in portfolio for m in conversation]
    emails.extend(bulk_mail(i, notifications) for i in range(20) for notifications in (True, False))
    emails.sort(key=lambda m: (m.sent, m.mid))
    qa = benchmark(portfolios)
    ids = {m.mid for m in emails}
    assert len(emails) == len(ids) == 200 and len(qa) == 30
    assert len({q["question"] for q in qa}) == len(qa)
    assert all(set(q["evidence_message_ids"]) <= ids for q in qa)
    return emails, qa


if __name__ == "__main__":
    emails, qa = build()
    with (OUT / "corporate_emails_200.csv").open("w", encoding="utf-8", newline="") as stream:
        writer = csv.writer(stream, lineterminator="\n")
        writer.writerow(FIELDS)
        writer.writerows(m.row() for m in emails)
    (OUT / "benchmark_multihop_qa.json").write_text(
        json.dumps(qa, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    print(f"Wrote {len(emails)} emails and {len(qa)} benchmark questions.")
