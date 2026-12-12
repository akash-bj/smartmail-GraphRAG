const byId = id => document.getElementById(id);
const base = document.body.dataset.base;
const emailId = document.body.dataset.emailId;
const emailApi = 'api/emails/' + emailId + '/';

async function request(path, method = 'GET', payload) {
    const headers = {Accept: 'application/json'};
    if (method === 'POST') {
        headers[document.querySelector('meta[name="_csrf_header"]').content] =
            document.querySelector('meta[name="_csrf"]').content;
    }
    if (payload) headers['Content-Type'] = 'application/json';
    const res = await fetch(base + path, {method, headers, body: JSON.stringify(payload)});
    if (res.redirected) throw new Error('Your session expired. Sign in again.');
    if (!res.ok) {
        const messages = {409: 'Availability changed.', 422: 'No dated meeting proposal in this email.',
            503: 'The knowledge graph is offline.'};
        const error = new Error(messages[res.status] || 'Request failed. Please try again.');
        error.status = res.status;
        throw error;
    }
    return res.json();
}

function element(tag, content) {
    const node = document.createElement(tag);
    node.textContent = content;
    return node;
}

async function generate() {
    byId('generate').disabled = true;
    const status = byId('reply-status');
    status.textContent = ' Generating reply…';
    status.classList.add('loading');
    try {
        const reply = await request(emailApi + 'generate-reply', 'POST');
        byId('reply-result').hidden = false;
        byId('muted').hidden = !reply.muted;
        byId('muted').textContent = 'Muted · ' + (reply.muteReason || '');
        byId('draft').hidden = reply.muted;
        byId('final-reply').value = reply.finalReply;
        byId('draft-v1').textContent = reply.draftV1;
        byId('critique').textContent = reply.critiqueNotes;
        byId('citations').replaceChildren(...Object.entries(reply.citations).map(([label, ids]) =>
            element('li', label + ' · ' + (ids.join(', ') || 'None'))));
        byId('trace').replaceChildren(...(reply.agentTrace.length ? reply.agentTrace : ['No agent steps returned.'])
            .map(step => element('li', step)));
        status.textContent = '';
    } catch (err) { status.textContent = err.message; }
    finally { status.classList.remove('loading'); byId('generate').disabled = false; }
}

let expectedStart;
function showMeeting(event) {
    expectedStart = event.start;
    byId('meeting').hidden = false;
    const confirmed = event.status === 'CONFIRMED';
    byId('book').hidden = confirmed;
    byId('meeting-status').textContent = confirmed ? 'Confirmed' :
        event.conflict ? 'Conflict detected. Next available 30-minute slot shown.' : 'Available · No conflict';
    byId('meeting-details').textContent = [event.title,
        new Date(event.start).toLocaleString() + ' – ' + new Date(event.end).toLocaleString(),
        event.location, event.participants.join(', ')].filter(Boolean).join('\n');
    byId('google').href = event.googleCalendarUrl;
}

async function loadMeeting() {
    try { showMeeting(await request(emailApi + 'meeting-proposal')); }
    catch (err) { byId('meeting').hidden = true; byId('meeting-status').textContent = err.message; }
}

if (emailId) {
    byId('generate').onclick = generate;
    byId('copy').onclick = async () => {
        try {
            await navigator.clipboard.writeText(byId('final-reply').value);
            byId('reply-status').textContent = 'Reply copied.';
        } catch {
            byId('final-reply').select();
            byId('reply-status').textContent = 'Reply selected. Use your device’s copy command.';
        }
    };
    byId('book').onclick = async () => {
        byId('book').disabled = true;
        try { showMeeting(await request(emailApi + 'schedule?expectedStart=' + encodeURIComponent(expectedStart), 'POST')); }
        catch (err) {
            if (err.status === 409) await loadMeeting();
            else byId('meeting-status').textContent = err.message;
        } finally { byId('book').disabled = false; }
    };
    const checkMeeting = byId('check-meeting');
    if (checkMeeting) {
        checkMeeting.onclick = async () => {
            checkMeeting.disabled = true;
            byId('meeting-status').textContent = 'Checking availability…';
            await loadMeeting();
            checkMeeting.disabled = false;
            checkMeeting.hidden = !byId('meeting').hidden;
        };
    } else {
        byId('meeting-status').textContent = 'Checking availability…';
        loadMeeting();
    }
}

byId('starters').addEventListener('click', event => {
    if (event.target.tagName === 'BUTTON') {
        byId('question').value = event.target.textContent;
        byId('question').focus();
    }
});
byId('chat').onsubmit = async event => {
    event.preventDefault();
    const button = event.target.querySelector('button');
    const question = byId('question').value.trim();
    if (!question || button.disabled) return;
    button.disabled = true;
    byId('chat-status').textContent = ' Searching email evidence…';
    try {
        const result = await request('api/chat', 'POST', {question, emailId: emailId ? Number(emailId) : null});
        const turn = element('article', '');
        turn.append(element('h4', question), element('p', result.answer));
        const evidence = element('div', '');
        evidence.id = 'evidence-' + byId('conversation').childElementCount;
        result.citations.forEach(source => {
            const link = element('a', source.messageId);
            link.href = source.emailId ? base + 'mail/' + encodeURIComponent(source.emailId) : '#' + evidence.id;
            turn.append(link, ' ');
        });
        result.evidenceSnippets.forEach(snippet => evidence.append(element('blockquote', snippet)));
        turn.append(evidence);
        byId('conversation').append(turn);
        byId('question').value = '';
        byId('chat-status').textContent = '';
    } catch (err) { byId('chat-status').textContent = err.message; }
    finally { button.disabled = false; }
};
