const colors = {Email: '#35838b', Person: '#7362b2', Topic: '#a26322', ActionItem: '#b04d68', Meeting: '#386bac'};
const el = id => document.getElementById(id);
function node(tag, text) {
    const result = document.createElement(tag);
    result.textContent = text;
    return result;
}
async function data(path) {
    const res = await fetch(document.body.dataset.base + path);
    if (res.redirected) throw new Error('Your session expired. Sign in again.');
    if (!res.ok) throw new Error('Could not load mailbox data. Check the graph connection and reload.');
    return res.json();
}

async function graph() {
    const {nodes, edges} = await data('api/graph/overview');
    if (!window.vis) throw new Error('The graph library could not load. Reload to try again.');
    const enabled = new Set(Object.keys(colors));
    const lookup = new Map(nodes.map(n => [n.id, n]));
    const network = new vis.Network(el('network'), {}, {
        nodes: {shape: 'dot', size: 10, font: {size: 12}},
        edges: {arrows: 'to', color: '#a6b4be', smooth: false, font: {size: 8}},
        physics: {stabilization: {iterations: 100}}
    });

    function inspect(id) {
        const item = lookup.get(id);
        if (!item) return;
        const panel = el('inspect');
        panel.replaceChildren(node('h3', item.label), node('strong', item.type));
        const properties = node('dl', '');
        Object.entries(item.properties).filter(([, value]) => value != null).forEach(([key, value]) =>
            properties.append(node('dt', key), node('dd', String(value))));
        panel.append(properties, node('h4', 'Connected items'));
        edges.filter(e => e.from === id || e.to === id).forEach(e => {
            const other = lookup.get(e.from === id ? e.to : e.from);
            if (other && enabled.has(other.type)) panel.append(selectButton(other, e.label + ' · ' + other.label));
        });
    }

    function selectButton(item, label) {
        const button = node('button', label);
        button.onclick = () => {
            network.selectNodes([item.id]);
            network.focus(item.id, {scale: 1.1});
            inspect(item.id);
        };
        return button;
    }

    function search() {
        const query = el('node-search').value.trim().toLowerCase();
        el('matches').replaceChildren();
        if (!query) return;
        const matches = nodes.filter(n => enabled.has(n.type) &&
            [n.label, ...Object.values(n.properties)].join(' ').toLowerCase().includes(query));
        matches.slice(0, 25).forEach(n => {
            const li = node('li', '');
            li.append(selectButton(n, n.type + ' · ' + n.label));
            el('matches').append(li);
        });
        if (!matches.length) el('matches').append(node('li', 'No matching nodes.'));
    }

    function draw() {
        const visible = nodes.filter(n => enabled.has(n.type));
        const ids = new Set(visible.map(n => n.id));
        network.setData({nodes: visible.map(n => ({id: n.id, label: n.label, color: colors[n.type]})),
            edges: edges.filter(e => ids.has(e.from) && ids.has(e.to))});
        el('inspect').replaceChildren(node('h3', 'Node details'), node('p', 'Select a node to inspect its connections.'));
        el('graph-status').textContent = visible.length + ' of ' + nodes.length + ' nodes visible';
        search();
    }
    Object.entries(colors).forEach(([type, color]) => {
        const label = node('label', '');
        const input = document.createElement('input');
        input.type = 'checkbox';
        input.checked = true;
        input.style.accentColor = color;
        input.onchange = () => {
            if (input.checked) enabled.add(type);
            else enabled.delete(type);
            draw();
        };
        label.append(input, type);
        el('filters').append(label);
    });
    el('node-search').oninput = search;
    network.on('selectNode', event => inspect(event.nodes[0]));
    draw();
}

async function analytics() {
    const summary = await data('api/analytics/summary');
    for (const [id, counts] of Object.entries(summary)) {
        const canvas = el(id);
        const values = Object.entries(counts);
        const caption = values.map(([label, count]) => label + ' · ' + count).join(', ') || 'No data yet.';
        canvas.after(node('p', caption));
        if (values.length && window.Chart) new Chart(canvas, {
            type: 'doughnut', data: {labels: Object.keys(counts), datasets: [{
                data: Object.values(counts), backgroundColor: [...Object.values(colors), '#70898e', '#4a5662']
            }]}, options: {plugins: {legend: {display: false}}}
        });
        else canvas.hidden = true;
    }
}
graph().catch(error => { el('graph-status').textContent = error.message; });
analytics().catch(error => { el('analytics-status').textContent = error.message; });
