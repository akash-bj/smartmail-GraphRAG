import { request, readPage } from './apiClient'
import type { Mail, Detail, GraphData } from './types'
const value = (el: Element | null | undefined) => el?.textContent?.trim() || ''
export async function loadMailbox(signal: AbortSignal) {
  const all = new Map<number, Mail>(),
    visited = new Set<string>()
  let path = '/mailbox'
  while (path && !visited.has(path)) {
    visited.add(path)
    const doc = readPage(await (await request(path, { signal })).text())
    if (!doc.querySelector('.mail-list'))
      throw new Error('Spring Boot did not return the mailbox page.')
    for (const link of doc.querySelectorAll('.mail-link')) {
      const id = Number(link.getAttribute('href')?.match(/\/mail\/(\d+)/)?.[1])
      const small = link.querySelectorAll('small')
      if (id)
        all.set(id, {
          id,
          subject: value(link.querySelector('h4')),
          sender: value(link.querySelector('p')),
          time: value(small[0]),
          preview: value(small[1]),
          tone:
            link
              .querySelector('article')
              ?.className.match(/tone-([\w-]+)/)?.[1] || '',
        })
    }
    path =
      Array.from(doc.querySelectorAll('.pagination a'))
        .find((a) => value(a) === 'Next')
        ?.getAttribute('href') || ''
  }
  return Array.from(all.values())
}
export async function detail(
  id: number,
  signal?: AbortSignal,
): Promise<Detail> {
  const doc = readPage(await (await request('/mail/' + id, { signal })).text())
  const body = doc.querySelector('.mail-body')
  if (!body) throw new Error('Message body unavailable.')
  const card = Array.from(doc.querySelectorAll('.mail-card')).find(
    (c) => value(c.querySelector('h3')) === 'Triage',
  )
  const ps = Array.from(card?.querySelectorAll(':scope > p') || []).map(value)
  const hasMeeting = ps.some((p) => p.includes(' – '))
  const topic = ps[2]
  return {
    body: value(body),
    category: value(card?.querySelector('strong')),
    sentiment: card ? Number(ps[1]?.split(':')[1]) : null,
    topics: topic && !topic.includes(' – ') ? topic.split(', ') : [],
    tasks: Array.from(card?.querySelectorAll('li') || []).map(value),
    saved: Number(
      value(card?.querySelector('small')).match(/Skipped (\d+)/)?.[1] || 0,
    ),
    hasMeeting,
  }
}
// Graph element IDs and SQL row IDs are unrelated. Match only unambiguous envelopes.
export function matchMail(mail: Mail, graph: GraphData | null) {
  if (!graph) return undefined
  const senders = new Set(
    graph.nodes
      .filter(
        (n) =>
          n.type === 'Person' &&
          String(n.properties.email).toLowerCase() ===
            mail.sender.toLowerCase(),
      )
      .map((n) => n.id),
  )
  const sent = new Set(
    graph.edges
      .filter((e) => e.label === 'SENT' && senders.has(e.from))
      .map((e) => e.to),
  )
  const candidates = graph.nodes.filter(
    (n) =>
      sent.has(n.id) &&
      n.type === 'Email' &&
      n.label === mail.subject &&
      String(n.properties.receivedAt).replace('T', ' ').slice(0, 16) ===
        mail.time,
  )
  return candidates.length === 1 ? candidates[0] : undefined
}
